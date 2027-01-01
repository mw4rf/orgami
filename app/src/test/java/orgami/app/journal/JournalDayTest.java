package orgami.app.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalDay.EntryLine;
import orgami.app.journal.JournalDay.EventLine;
import orgami.app.journal.JournalDay.Group;
import orgami.app.journal.JournalDay.ReminderLine;
import orgami.app.model.Filter;
import orgami.app.model.LineSign;
import orgami.app.model.SignWords;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.TestWorkspace;
import orgami.engine.journal.DayJournal.Summary;
import orgami.engine.preferences.JournalPreferences.NamedPart;

/** A day of the Journal in words: its parts, and why each line is there. */
@ExtendWith(HeadlessFx.class)
class JournalDayTest {
  private static final LocalDate TODAY = JournalDays.TODAY;

  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Filter filter = Filter.NONE;
  private List<SystemEvent> events = List.of();
  private List<SystemReminder> reminders = List.of();

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.today = TODAY;
    JournalDays.write(files);
  }

  @AfterEach
  void close() {
    files.close();
  }

  private JournalDay day(LocalDate day, String preferences) {
    files.preferences(preferences);
    SessionState state = files.open().stateProperty().get();
    JournalDay.Request request =
        new JournalDay.Request(
            day,
            filter,
            state,
            LocalDateTime.parse(JournalDays.NOW),
            () -> JournalDays.earlier(day, state),
            events,
            reminders);
    return CompletableFuture.supplyAsync(() -> JournalDay.of(request, messages)).join();
  }

  private JournalDay today() {
    return day(TODAY, JournalDays.preferences(files, ""));
  }

  private static List<String> names(JournalDay day) {
    return day.groups().stream().map(Group::name).toList();
  }

  private static List<String> titles(Group group) {
    return group.entries().stream().map(line -> line.row().plainTitle()).toList();
  }

  // --- Parts -----------------------------------------------------------------

  @Test
  void aDayHasThePartsThatThePreferencesHaveAtFirstThenThoseOfTheUser() {
    JournalDay day = today();
    assertEquals(
        List.of(
            "Schedule",
            "To do",
            "Late",
            "Deadlines ahead",
            "Under way",
            "Earlier notes",
            "Habits",
            "Done",
            "Bench"),
        names(day));
    assertTrue(day.groups().stream().noneMatch(group -> group.lines().isEmpty()));
    assertEquals(List.of("Sand the bench", "Oil for the bench"), titles(day.groups().getLast()));
    assertEquals(
        List.of("Water the plants of the hall"), titles(day.part(NamedPart.HABITS).orElseThrow()));
    assertTrue(
        day.part(NamedPart.HABITS).orElseThrow().entries().getFirst().row().habit().isPresent());
    assertEquals(
        List.of("Candlemas", "Birthday of Zelda (34)"),
        day.journal().dates().stream().map(name -> name.text()).toList());
  }

  @Test
  void thePartsFollowThePreferences() {
    String all = JournalDays.preferences(files, "");
    // Those of the version before give the lines of the others back.
    JournalDay two =
        day(
            TODAY,
            all.replace("[ui.journal]\n", "[ui.journal]\nparts = [\"to-do\", \"schedule\"]\n"));
    assertEquals(List.of("To do", "Schedule", "Bench"), names(two));
    assertTrue(titles(two.groups().getFirst()).contains("Remind the notary"));

    // One of the user is where the user puts it, and one that is left out is not there.
    JournalDay own =
        day(
            TODAY,
            all.replace(
                "[ui.journal]\n",
                "[ui.journal]\nparts = [\"Bench\", \"late\", \"schedule\", \"done\"]\n"));
    assertEquals(List.of("Bench", "Late", "Schedule", "Done"), names(own));
  }

  @Test
  void aDayWithNothingHasNoPart() {
    JournalDay empty = day(LocalDate.of(2031, 7, 4), JournalDays.preferences(files, ""));
    assertEquals(List.of(), empty.groups());
    assertEquals(new Summary(0, 0, 0), empty.journal().summary());
  }

  @Test
  void theFilterOfTheWindowIsThatOfTheDay() {
    filter = Filter.NONE.toggleCategory("nowhere");
    assertEquals(List.of(), names(today()));
    filter = Filter.NONE.toggleCategory("house");
    assertEquals(8, names(today()).size());
  }

  @Test
  void theEventsAreAmongTheLinesOfSchedule() {
    events =
        List.of(
            SystemEvent.timed(
                "Train",
                TODAY.atTime(14, 0),
                TODAY.atTime(15, 0),
                "Travel",
                Optional.empty(),
                Optional.empty()));
    assertEquals(
        List.of("E", "E", "Train", "E", "E"),
        lines(today().part(NamedPart.SCHEDULE).orElseThrow()));
    // Alone they make the part.
    events =
        List.of(
            SystemEvent.timed(
                "Boat",
                LocalDateTime.parse("2031-07-04T08:00"),
                LocalDateTime.parse("2031-07-04T09:00"),
                "Travel",
                Optional.empty(),
                Optional.empty()));
    JournalDay other = day(LocalDate.of(2031, 7, 4), JournalDays.preferences(files, ""));
    assertEquals(List.of("Schedule"), names(other));
    assertEquals(List.of("Boat"), lines(other.groups().getFirst()));
  }

  private static List<String> lines(Group group) {
    return group.lines().stream()
        .map(line -> line instanceof EventLine event ? event.row().title() : "E")
        .toList();
  }

  // --- The reminders of the system ---------------------------------------------

  private static final List<SystemReminder> REMINDERS =
      List.of(
          SystemReminder.at("Call", TODAY.atTime(14, 0), "House"),
          SystemReminder.onDay("Seeds", TODAY, "Errands"),
          SystemReminder.at("Book", TODAY.minusDays(2).atTime(8, 0), "Errands"));

  @Test
  void theRemindersOfTheSystemHaveAPartAfterToDo() {
    List<String> before = names(today());
    reminders = REMINDERS;
    JournalDay day = today();
    List<String> wanted = new ArrayList<>(before);
    wanted.add(wanted.indexOf("To do") + 1, "Reminders of the system");
    assertEquals(wanted, names(day));
    Group part = day.part(NamedPart.SYSTEM_REMINDERS).orElseThrow();
    assertEquals(List.of(), part.entries(), "they are no entries");
    assertEquals(
        List.of(
            "14:00|Call||OptionalInt[840]",
            "|Seeds||" + OptionalInt.empty(),
            "|Book|2 days ago|" + OptionalInt.empty()),
        part.lines().stream()
            .map(line -> (ReminderLine) line)
            .map(line ->
                String.join(
                    "|",
                    line.row().time(),
                    line.row().title(),
                    line.row().lateness(),
                    line.start().toString()))
            .toList());
  }

  @Test
  void thePartOfTheRemindersIsWhereThePreferencesPutIt() {
    reminders = REMINDERS;
    String all = JournalDays.preferences(files, "");
    String section = "[ui.journal]\n";
    assertEquals(
        List.of("Reminders of the system", "To do", "Schedule", "Bench"),
        names(
            day(
                TODAY,
                all.replace(
                    section,
                    section + "parts = [\"system_reminders\", \"to-do\", \"schedule\"]\n"))));
    // Without To do it is the last.
    assertEquals(
        List.of("Schedule", "Late", "Bench", "Reminders of the system"),
        names(day(TODAY, all.replace(section, section + "parts = [\"schedule\", \"late\"]\n"))));
    // The lists have no reminder, and the day is one of them.
    assertEquals(
        Optional.empty(),
        day(TODAY, JournalDays.preferences(files, "[calendar]\nevents_in_lists = false\n"))
            .part(NamedPart.SYSTEM_REMINDERS));
  }

  /** As the other parts, it is there only with a line, which is enough for it. */
  @Test
  void aDayWithRemindersOnlyHasTheirPartAlone() {
    LocalDate other = LocalDate.of(2031, 7, 4);
    reminders = List.of(SystemReminder.onDay("Boat", other, "House"));
    JournalDay day = day(other, JournalDays.preferences(files, ""));
    assertEquals(List.of("Reminders of the system"), names(day));
    assertEquals(
        List.of("Schedule", "Reminders of the system"),
        day.groupsWith(NamedPart.SCHEDULE, messages).stream().map(Group::name).toList());
  }

  @Test
  void aQueryThatCannotBeEvaluatedIsToldWithItsPart() {
    JournalDay day =
        day(
            TODAY,
            JournalDays.preferences(files, "[projects]\nnext_keywords = []\n")
                .replace("tag:bench", "stuck"));
    assertEquals(1, day.problems().size());
    assertTrue(day.problems().getFirst().startsWith("Bench: The preferences"), "" + day.problems());
    assertFalse(names(day).contains("Bench"));
  }

  // --- Signs -----------------------------------------------------------------

  private EntryLine line(JournalDay day, NamedPart part, String title) {
    return day.part(part).orElseThrow().entries().stream()
        .filter(line -> line.row().plainTitle().startsWith(title))
        .findFirst()
        .orElseThrow();
  }

  private String sign(JournalDay day, NamedPart part, String title) {
    LineSign sign = line(day, part, title).sign().orElseThrow();
    return Stream.of(
            sign.text(),
            sign.description(),
            sign.tone().name(),
            sign.glyph().name(),
            sign.under() ? "under" : "")
        .collect(Collectors.joining(" | "))
        .replace('\u00a0', '~');
  }

  @ParameterizedTest
  @EnumSource
  void aLineSaysWhyItIsThere(Language language) {
    messages = Messages.load(language);
    boolean english = language == Language.ENGLISH;
    JournalDay day = today();
    assertEquals(
        english
            ? "3 d late | Scheduled 3 days ago | LATE | NONE | "
            : "3~j de retard | Planifié il y a 3 jours | LATE | NONE | ",
        sign(day, NamedPart.LATE, "Remind"));
    assertEquals(
        english
            ? "2 d ago | Deadline 2 days ago | OVERDUE | FLAG | "
            : "il y a 2~j | Échéance il y a 2 jours | OVERDUE | FLAG | ",
        sign(day, NamedPart.LATE, "Pay the insurance"));
    assertEquals(
        english
            ? "in 2 d | Deadline in 2 days | SOON | FLAG | "
            : "dans 2~j | Échéance dans 2 jours | SOON | FLAG | ",
        sign(day, NamedPart.DEADLINES, "Send"));
    assertEquals(
        english
            ? "in 17 d | Deadline in 17 days | NORMAL | FLAG | "
            : "dans 17~j | Échéance dans 17 jours | NORMAL | FLAG | ",
        sign(day, NamedPart.DEADLINES, "Order"));
    assertEquals(
        english ? "2/5 | Day 2 of 5 | NORMAL | NONE | " : "2/5 | Jour 2 sur 5 | NORMAL | NONE | ",
        sign(day, NamedPart.UNDER_WAY, "Fair"));
    assertEquals(
        english
            ? "1 Feb | Left in the note of Monday 1 February 2027 | NORMAL | NONE | "
            : "1 févr. | Laissé dans la note du lundi 1er février 2027 | NORMAL | NONE | ",
        sign(day, NamedPart.EARLIER_NOTES, "Ask"));
    assertEquals(
        english ? "closed | closed | NORMAL | NONE | " : "terminé | terminé | NORMAL | NONE | ",
        sign(day, NamedPart.DONE, "Review"));
    assertEquals(
        english
            ? "50 min | Clocked for 50 minutes | NORMAL | CLOCK | "
            : "50~min | Temps pointé~: 50 minutes | NORMAL | CLOCK | ",
        sign(day, NamedPart.DONE, "Reading"));
    assertEquals(
        english
            ? "TODO → ONGOING | State changed from TODO to ONGOING | NORMAL | NONE | under"
            : "TODO → ONGOING | État changé de TODO à ONGOING | NORMAL | NONE | under",
        sign(day, NamedPart.DONE, "Plan"));
    String note = "Chapter four is the longest one of the book, and the best of them.";
    LineSign taken =
        day.part(NamedPart.DONE).orElseThrow().entries().stream()
            .flatMap(line -> line.sign().stream())
            .filter(sign -> sign.text().contains("Chapter"))
            .findFirst()
            .orElseThrow();
    assertEquals((english ? "Note: " : "Note\u00a0: ") + note, taken.text());
    assertTrue(taken.under());
  }

  /** A deadline on its day has the flag alone; what is scheduled has nothing. */
  @Test
  void aDeadlineOnItsDayIsToldFromWhatIsScheduled() {
    JournalDay day = today();
    assertEquals(" | Deadline | NORMAL | FLAG | ", sign(day, NamedPart.TO_DO, "Pay the glazier"));
    assertEquals(" | Deadline | NORMAL | FLAG | ", sign(day, NamedPart.SCHEDULE, "Hand in"));
    assertEquals(Optional.empty(), line(day, NamedPart.TO_DO, "Compare").sign());
    assertEquals(Optional.empty(), line(day, NamedPart.SCHEDULE, "Call").sign());
  }

  @Test
  void aClockThatRunsHasTheMinutesOfTheTimeItIsAsked() {
    EntryLine line = line(today(), NamedPart.UNDER_WAY, "Write the report");
    assertEquals(Optional.empty(), line.sign());
    assertEquals("", line.time());
    SignWords words =
        new SignWords(
            messages, files.open().stateProperty().get().preferences(), JournalDays.TODAY);
    LocalDateTime since = line.running().orElseThrow().since();
    LineSign now = words.running(since, LocalDateTime.parse(JournalDays.NOW));
    assertEquals("1 h 21", now.text());
    assertEquals("Clock running for 1 hour 21 minutes", now.description());
    assertEquals("0 min", words.running(since, since.minusHours(1)).text());
    assertEquals("2 h", words.duration(120));
  }

  @Test
  void theSummaryCountsTheTasksOfTheDayAndItsTime() {
    Summary summary = today().journal().summary();
    assertEquals(1, summary.done());
    assertEquals(8, summary.tasks());
    // The clock that runs is not counted.
    assertEquals(50, summary.clockedMinutes());
  }

  /** The bundle of a line never says its content. */
  @Test
  void aDayDescribesItsSizeOnly() {
    String said = today().toString();
    assertFalse(said.contains("notary") || said.contains("Bench"), said);
  }

  @Test
  void aDayIsNotMadeOnTheThreadOfTheInterface() {
    files.preferences(JournalDays.preferences(files, ""));
    SessionState state = files.open().stateProperty().get();
    JournalDay.Request request =
        new JournalDay.Request(
            TODAY, filter, state, LocalDateTime.parse(JournalDays.NOW), List::of, events);
    HeadlessFx.run(
        () -> assertThrows(IllegalStateException.class, () -> JournalDay.of(request, messages)));
  }
}
