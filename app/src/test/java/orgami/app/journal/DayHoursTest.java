package orgami.app.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.calendar.TimeGridModel;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalDay.EntryLine;
import orgami.app.journal.JournalDay.EventLine;
import orgami.app.journal.JournalDay.Group;
import orgami.app.journal.JournalDay.Line;
import orgami.app.model.Filter;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.JournalPreferences.NamedPart;

/** The hours of a day of the Journal have what its part Schedule lists, and nothing else. */
@ExtendWith(HeadlessFx.class)
class DayHoursTest {
  private static final LocalDate TODAY = JournalDays.TODAY;

  /** Invented. */
  private static final String BLOCKS =
      """
      * TODO Lunch by the river
      <2027-02-03 Wed 11:30-13:15>
      * TODO Ring the bell
      SCHEDULED: <2027-02-03 Wed 16:00>
      * TODO Watch the stars
      SCHEDULED: <2027-02-02 Tue 22:00>--<2027-02-03 Wed 02:00>
      * TODO Feed the hens
      SCHEDULED: <2027-01-20 Wed 07:30 +1w>
      * TODO Twice in the day
      <2027-02-03 Wed 08:00-08:20> <2027-02-03 Wed 18:00-18:20>
      """;

  private static final String NO_DONE = "parts = [\"schedule\", \"to-do\"]\n";

  private static final List<String> CLOCKS =
      List.of("Reading group", "Write the report of the survey");

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.today = TODAY;
    JournalDays.write(files);
    files.write("blocks.org", BLOCKS);
  }

  @AfterEach
  void close() {
    files.close();
  }

  private static Stream<EntryLine> entries(List<Line> lines) {
    return lines.stream()
        .flatMap(line -> line instanceof EntryLine entry ? Stream.of(entry) : Stream.empty());
  }

  private static String words(EntryLine line) {
    return line.row().plainTitle()
        + " "
        + line.line().item().map(item -> item.span().toString()).orElse("");
  }

  private static List<String> sorted(Stream<EntryLine> lines) {
    return lines.map(DayHoursTest::words).sorted().toList();
  }

  /**
   * The hours and the lines under them are the list.
   *
   * @param left the titles of the lines that are to be under the hours
   */
  private void compare(
      String settings, String inJournal, LocalDate date, int least, List<String> left) {
    files.preferences(
        JournalDays.preferences(files, settings)
            .replace("[ui.journal]\n", "[ui.journal]\n" + inJournal));
    SessionState state = files.open().stateProperty().get();
    List<SystemEvent> events =
        List.of(
            SystemEvent.timed(
                "Train",
                date.atTime(14, 0),
                date.atTime(15, 0),
                "Travel",
                Optional.empty(),
                Optional.empty()));
    JournalDay day =
        CompletableFuture.supplyAsync(() ->
                JournalDay.of(
                    new JournalDay.Request(
                        date,
                        Filter.NONE,
                        state,
                        LocalDateTime.parse(JournalDays.NOW),
                        List::of,
                        events),
                    messages))
            .join();
    TimeGridModel hours =
        CompletableFuture.supplyAsync(() -> DayHours.model(day, state, events, List.of(), messages))
            .join();

    Group schedule = day.part(NamedPart.SCHEDULE).orElseThrow();
    List<Line> under = DayHours.left(day, hours);
    assertTrue(schedule.entries().size() >= least, "entries: " + schedule.entries().size());
    assertEquals(
        sorted(schedule.entries().stream()),
        Stream.concat(
                hours.reasons().stream().map(item -> item.entry().title() + " " + item.span()),
                entries(under).map(DayHoursTest::words))
            .sorted()
            .toList());
    assertEquals(
        schedule.lines().stream().filter(under::contains).toList(), under, "in their order");
    assertEquals(left, entries(under).map(line -> line.row().plainTitle()).toList());
    assertEquals(
        schedule.lines().stream()
            .flatMap(line -> line instanceof EventLine event ? Stream.of(event) : Stream.empty())
            .map(line -> line.row().event())
            .toList(),
        hours.events());
    assertFalse(hours.events().isEmpty());
  }

  @Test
  void theHoursHaveTheEntriesOfTheList() {
    compare("", "", TODAY, 9, List.of());
  }

  /** The closed entries are in Schedule if no part has them. */
  @Test
  void theHoursHaveWhatWasClosedIfTheListHas() {
    compare(log("\"closed\""), NO_DONE, TODAY, 9, List.of());
  }

  /** The calendar draws none of these, and nothing of the list is to be missed. */
  @Test
  void whatTheHoursDoNotDrawIsLeftInLines() {
    compare(log("\"state\""), NO_DONE, TODAY, 10, List.of("Plan of the vegetable garden"));
    compare(log("\"clock\""), NO_DONE, TODAY, 10, CLOCKS);
    compare(
        log("\"closed\", \"clock\", \"state\""),
        NO_DONE,
        TODAY,
        11,
        List.of("Reading group", "Write the report of the survey", "Plan of the vegetable garden"));
    compare(log("\"closed\", \"clock\", \"state\""), "", TODAY, 9, List.of());
  }

  private static String log(String modes) {
    return "[agenda]\nlog_mode = [" + modes + "]\n";
  }

  /** One without a time, or that is late, has no place among the hours: its part has it. */
  @Test
  void aReminderWithATimeIsInTheHoursAtItsTime() {
    files.preferences(JournalDays.preferences(files, ""));
    SessionState state = files.open().stateProperty().get();
    SystemReminder call = SystemReminder.at("Call", TODAY.atTime(14, 0), "House");
    SystemReminder done =
        SystemReminder.at("Water", TODAY.atTime(9, 0), "House").withDone(Optional.of(TODAY));
    List<SystemReminder> reminders =
        List.of(
            done,
            call,
            SystemReminder.onDay("Seeds", TODAY, "House"),
            SystemReminder.at("Book", TODAY.minusDays(1).atTime(8, 0), "House"));
    JournalDay day =
        CompletableFuture.supplyAsync(() ->
                JournalDay.of(
                    new JournalDay.Request(
                        TODAY,
                        Filter.NONE,
                        state,
                        LocalDateTime.parse(JournalDays.NOW),
                        List::of,
                        List.of(),
                        reminders),
                    messages))
            .join();
    TimeGridModel without =
        CompletableFuture.supplyAsync(
                () -> DayHours.model(day, state, List.of(), List.of(), messages))
            .join();
    TimeGridModel hours =
        CompletableFuture.supplyAsync(
                () -> DayHours.model(day, state, List.of(), reminders, messages))
            .join();
    assertEquals(
        List.of(done, call),
        hours.days().getFirst().timed().stream()
            .flatMap(shown -> shown.key().reminder().stream())
            .toList());
    assertEquals(without.days().getFirst().allDay(), hours.days().getFirst().allDay());
    assertEquals(without.reasons(), hours.reasons());
    assertEquals(DayHours.left(day, without), DayHours.left(day, hours));
    assertEquals(
        List.of(TODAY.atTime(9, 0), TODAY.atTime(14, 0)),
        hours.days().getFirst().timed().stream()
            .filter(shown -> shown.key().reminder().isPresent())
            .map(shown -> shown.start())
            .toList());
  }

  @Test
  void anotherDayHasItsOwn() {
    compare("", "", TODAY.minusDays(1), 1, List.of());
  }
}
