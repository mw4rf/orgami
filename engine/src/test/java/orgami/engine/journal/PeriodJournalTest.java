package orgami.engine.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.journal.DayJournal.DayName;
import orgami.engine.journal.DayJournal.EarlierTask;
import orgami.engine.journal.DayJournal.Summary;
import orgami.engine.journal.DayProperties.Sum;
import orgami.engine.journal.PeriodJournal.DayCell;
import orgami.engine.journal.PeriodJournal.Part;
import orgami.engine.journal.PeriodJournal.Totals;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.DayNoteAgenda;
import orgami.engine.notes.DayNotes;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.Preferences;
import orgami.engine.properties.TypedValue;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.WorkspaceAgenda;

/** Today is Wednesday 30 December 2026, at 11:26, in a week of two months and two years. */
class PeriodJournalTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 30);
  private static final int NOW = 11 * 60 + 26;
  private static final Totals NOTHING = new Totals(new Summary(0, 0, 0), 0);

  private static final String KEYWORDS =
      """
      [[todo.sequence]]
      active = ["TODO", "STARTED", "WAITING"]
      done = ["DONE", "CANCELLED"]
      """;

  private static final String EVERYTHING =
      """
      * TODO Planned :yard:
      SCHEDULED: <2026-12-30 Wed 09:00>
      <2026-12-30 Wed> <2027-01-02 Sat 10:00>
      * TODO Late twice
      DEADLINE: <2026-12-29 Tue> SCHEDULED: <2026-12-27 Sun>
      * TODO Statement
      DEADLINE: <2027-01-03 Sun>
      * TODO Report
      SCHEDULED: <2026-12-26 Sat> DEADLINE: <2027-01-12 Tue>
      <2026-12-28 Mon>--<2027-01-02 Sat>
      * STARTED Shed :yard:
      <2026-12-31 Thu>
      CLOCK: [2026-12-30 Wed 10:26]
      * TODO Water :yard:
      SCHEDULED: <2026-12-28 Mon +2d>
      * WAITING Answer
      <2027-01-01 Fri +1w>
      * TODO Walk
      SCHEDULED: <2026-12-30 Wed .+1d>
      :PROPERTIES:
      :STYLE: habit
      :END:
      * DONE Review
      CLOSED: [2027-01-01 Fri 09:40] SCHEDULED: <2026-12-29 Tue>
      :LOGBOOK:
      - State "DONE"       from "TODO"       [2027-01-01 Fri 09:40]
      - Note taken on [2026-12-31 Thu 08:30] \\\\
        Half of it.
      CLOCK: [2026-12-31 Thu 22:10]--[2027-01-01 Fri 01:35] =>  3:25
      CLOCK: [2026-12-26 Sat 23:00]--[2026-12-28 Mon 01:00] => 26:00
      CLOCK: [2027-01-03 Sun 23:30]--[2027-01-04 Mon 00:45] =>  1:15
      CLOCK: =>  2:00
      :END:
      ** CANCELLED Child :yard:
      CLOSED: [2026-12-28 Mon]
      CLOCK: [2026-12-29 Tue 09:00]--[2026-12-29 Tue 09:35] =>  0:35
      ** TODO Hidden :ARCHIVE:
      SCHEDULED: <2026-12-29 Tue>
      CLOCK: [2026-12-29 Tue 09:00]--[2026-12-29 Tue 10:00] =>  1:00
      * DONE Repeated
      <2026-12-01 Tue +3d>
      * Diary
      %%(diary-anniversary 1 1 1990) New year
      %%(diary-date 12 29 2026) 14:00 Class
      * TODO Unread, and with a time that another part may leave out
      <%%(my-days)> <2026-12-29 Tue 15:00>
      """;

  private static final String FILE = "[notes.daily]\ntasks = \"show\"\n";
  private static final String HOLIDAYS =
      """
      [[agenda.holiday]]
      name = "First day"
      date = "01-01"
      [[agenda.holiday]]
      name = "Last Thursday"
      float = { month = 12, weekday = "thursday", rank = -1 }
      """;
  private static final String SECTIONS =
      """
      [[ui.journal.section]]
      name = "Waiting"
      query = "todo:WAITING"
      [[ui.journal.section]]
      name = "Yard"
      query = "tag:yard"
      on = "every-day"
      """;

  // --- The figures are those of the days ------------------------------------------

  /** The figures of each day, and the totals, in whatever order the parts take the entries. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "[agenda]\nweek_start = \"sunday\"\n",
        "[ui.journal]\nunder_way = \"todo:STARTED\"\n" + SECTIONS,
        "[ui.journal]\nparts = [\"Yard\", \"under-way\", \"Waiting\", \"late\", \"schedule\","
            + " \"to-do\"]\nunder_way = \"tag:yard\"\n"
            + SECTIONS,
        "[ui.journal]\nparts = [\"to-do\", \"schedule\"]\n"
            + "[agenda]\nlog_mode = [\"closed\", \"clock\", \"state\"]\n",
        "[ui.journal]\nparts = [\"earlier-notes\", \"done\", \"under-way\", \"to-do\"]\n",
        "[agenda]\nfuture_repeats = \"next\"\nskip_scheduled_if_done = true\n",
        "[agenda]\ninactive_timestamps = true\n" + SECTIONS,
      })
  void theFiguresAreThoseOfTheDays(String more) {
    Workspace workspace =
        new Workspace(
            KEYWORDS + HOLIDAYS + more + FILE,
            Map.of(
                "a.org",
                EVERYTHING,
                "journal/2026-12-29.org",
                "* TODO Left :yard:\n",
                "journal/2027-01-01.org",
                "* TODO Resolve\n"));
    workspace.earlierTitle = "Left";
    int counted = 0;
    for (Predicate<EntryInfo> filter :
        List.<Predicate<EntryInfo>>of(_ -> true, entry -> entry.tags().contains("yard"))) {
      workspace.filter = filter;
      for (NotePeriod kind : NotePeriod.values()) {
        JournalPeriod period = workspace.period(kind, TODAY);
        for (JournalPeriod one : List.of(period.previous(), period, period.next())) {
          PeriodJournal journal = workspace.of(one);
          assertFiguresOfTheDays(workspace, journal);
          counted += journal.totals().summary().tasks();
        }
      }
    }
    assertTrue(counted > 50);
  }

  private static void assertFiguresOfTheDays(Workspace workspace, PeriodJournal journal) {
    JournalPeriod period = journal.period();
    assertEquals(
        period.firstShown().datesUntil(period.lastShown().plusDays(1)).toList(),
        journal.days().stream().map(DayCell::date).toList());
    int done = 0;
    int tasks = 0;
    long minutes = 0;
    int notes = 0;
    for (DayCell cell : journal.days()) {
      DayJournal day = workspace.on(cell.date());
      assertEquals(day.summary(), cell.summary(), cell.date().toString());
      assertEquals(day.dates(), cell.names());
      assertEquals(period.contains(cell.date()), cell.inPeriod());
      if (cell.inPeriod()) {
        done += day.summary().done();
        tasks += day.summary().tasks();
        minutes += day.summary().clockedMinutes();
        notes += cell.hasNote() ? 1 : 0;
      }
    }
    assertEquals(new Totals(new Summary(done, tasks, minutes), notes), journal.totals());
    if (!journal.parts().isEmpty()) {
      assertEquals(done, journal.parts().stream().mapToInt(p -> p.totals().summary().done()).sum());
      assertEquals(
          tasks, journal.parts().stream().mapToInt(p -> p.totals().summary().tasks()).sum());
      assertEquals(
          minutes,
          journal.parts().stream().mapToLong(p -> p.totals().summary().clockedMinutes()).sum());
      assertEquals(notes, journal.parts().stream().mapToInt(p -> p.totals().notes()).sum());
    }
  }

  /** The numbers themselves, counted by hand. */
  @Test
  void aWeekOfTwoYears() {
    String text =
        """
        * DONE A
        CLOSED: [2026-12-31 Thu 09:40]
        CLOCK: [2026-12-31 Thu 23:00]--[2027-01-01 Fri 01:30] =>  2:30
        * TODO B
        SCHEDULED: <2027-01-01 Fri>
        * TODO C
        SCHEDULED: <2027-01-03 Sun>
        """;
    Workspace monday =
        new Workspace(KEYWORDS, Map.of("a.org", text, "journal/2027-01-02.org", "x\n"));

    PeriodJournal week = monday.of(NotePeriod.WEEK, TODAY);

    assertEquals(new Totals(new Summary(1, 3, 150), 1), week.totals());
    assertEquals(new Summary(1, 1, 60), week.days().get(3).summary());
    assertEquals(new Summary(0, 1, 90), week.days().get(4).summary());
    assertEquals(
        List.of(false, false, false, false, false, true, false),
        week.days().stream().map(DayCell::hasNote).toList());
    // Each month, and each year, has its own days of that week.
    PeriodJournal december = monday.of(NotePeriod.MONTH, TODAY);
    PeriodJournal january = monday.of(NotePeriod.MONTH, LocalDate.of(2027, 1, 9));
    assertEquals(new Totals(new Summary(1, 1, 60), 0), december.totals());
    assertEquals(new Totals(new Summary(1, 1, 60), 0), december.parts().getLast().totals());
    assertEquals(new Totals(new Summary(0, 2, 90), 1), january.totals());
    assertEquals(new Totals(new Summary(0, 2, 90), 1), january.parts().getFirst().totals());
    assertEquals(week.period(), december.parts().getLast().period());
    assertEquals(week.period(), january.parts().getFirst().period());
    // The days of the other month are shown with their figures.
    assertEquals(week.days().get(4).summary(), december.days().get(32).summary());
    assertFalse(december.days().get(32).inPeriod());
    assertEquals(december.totals(), monday.of(NotePeriod.YEAR, TODAY).totals());
    assertEquals(
        january.totals(), monday.of(NotePeriod.YEAR, TODAY.plusYears(1)).parts().get(0).totals());

    Workspace sunday =
        new Workspace(
            KEYWORDS + "[agenda]\nweek_start = \"sunday\"\n",
            Map.of("a.org", text, "journal/2027-01-02.org", "x\n"));
    // C is on the Sunday after.
    assertEquals(new Totals(new Summary(1, 2, 150), 1), sunday.of(NotePeriod.WEEK, TODAY).totals());
  }

  @Test
  void theNamesOfTheDays() {
    Workspace workspace = new Workspace(KEYWORDS + HOLIDAYS, Map.of("a.org", EVERYTHING));

    List<DayCell> days = workspace.of(NotePeriod.WEEK, TODAY).days();

    assertEquals(
        List.of("Last Thursday"), days.get(3).names().stream().map(DayName::text).toList());
    assertEquals(
        List.of("First day", "New year"), days.get(4).names().stream().map(DayName::text).toList());
    // A diary line with a time is a line of its day.
    assertEquals(List.of(), days.get(1).names());
  }

  // --- The properties -----------------------------------------------------------------

  private static final String PROPERTIES =
      """
      [notes.daily]
      properties = ["Mood", "Sleep", "Sky"]
      [[property]]
      key = "Mood"
      type = "integer"
      [[property]]
      key = "Sleep"
      type = "duration"
      [[property]]
      key = "Sky"
      type = "text"
      """;

  private static final Map<String, String> NOTES =
      Map.of(
          "journal/2027-01-02.org", ":PROPERTIES:\n:Mood: 2\n:Sleep: 7:00\n:Sky: grey\n:END:\n",
          "journal/2027-01-20.org", ":PROPERTIES:\n:Mood: 3\n:Sleep: 8:30\n:END:\n",
          "journal/2027-01-21.org", ":PROPERTIES:\n:Mood: good\n:END:\n",
          "journal/2027-01-22.org", "Nothing.\n",
          "journal/2027-03-05.org", ":PROPERTIES:\n:Mood: 5\n:END:\n");

  @Test
  void thePropertiesOfAYearByMonth() {
    PeriodJournal year =
        new Workspace(PROPERTIES, NOTES).of(NotePeriod.YEAR, LocalDate.of(2027, 5, 1));

    assertEquals(365, year.properties().days().size());
    assertEquals(3, year.properties().columns().size());
    Sum mood = year.properties().sums().get(0).orElseThrow();
    assertEquals(BigDecimal.TEN, mood.total().sum());
    assertEquals(365, mood.total().entries());
    assertEquals(1, mood.invalid());
    // Over the three days that have a value, not over the two months.
    assertEquals(Optional.of(new TypedValue.Decimal(new BigDecimal("3.33"))), mood.total().mean());
    Part january = year.parts().get(0);
    assertEquals("5", january.sums().get(0).orElseThrow().total().format());
    assertEquals(
        Optional.of(new TypedValue.Decimal(new BigDecimal("2.50"))),
        january.sums().get(0).get().total().mean());
    assertEquals("15:30", january.sums().get(1).orElseThrow().total().format());
    assertEquals(Optional.empty(), january.sums().get(2));
    assertEquals(4, january.totals().notes());
    assertEquals(Optional.empty(), year.parts().get(1).sums().get(0).orElseThrow().total().mean());
    assertEquals(5, year.totals().notes());
  }

  /** What is joined is what one table of the whole period says. */
  @ParameterizedTest
  @CsvSource({"WEEK, 2027-01-02", "MONTH, 2027-01-02", "MONTH, 2026-12-30", "YEAR, 2027-01-02"})
  void theTableHasTheDaysOfThePeriodOnly(NotePeriod kind, LocalDate day) {
    Workspace workspace = new Workspace(PROPERTIES, NOTES);

    PeriodJournal journal = workspace.of(kind, day);

    assertEquals(
        new DayProperties(
                workspace.preferences,
                () -> "none",
                TODAY.atStartOfDay(),
                DateNames.ENGLISH,
                workspace.index,
                List.of(ROOT))
            .table(
                journal.period().first(), journal.period().last(), List.of("Mood", "Sleep", "Sky")),
        journal.properties());
  }

  // --- The note of the period -----------------------------------------------------------

  @Test
  void aNoteThatIsOffIsNone() {
    Workspace workspace =
        new Workspace("", Map.of("journal/2026-W53.org", "x\n", "journal/2026.org", "x\n"));
    for (NotePeriod kind : NotePeriod.values()) {
      PeriodJournal journal = workspace.of(kind, TODAY);
      assertEquals(Optional.empty(), journal.note());
      assertTrue(journal.parts().stream().noneMatch(Part::hasNote));
    }
  }

  private static final String ON =
      "[notes.weekly]\nmode = \"file\"\n[notes.monthly]\nmode = \"file\"\n"
          + "[notes.yearly]\nmode = \"file\"\n";

  /** The note is that of the ISO week that has most of the days, wherever the weeks start. */
  @ParameterizedTest
  @CsvSource({
    "monday, 2026-12-30, 2026-W53",
    "sunday, 2026-12-30, 2026-W53",
    "sunday, 2027-01-03, 2027-W01",
    "monday, 2027-01-03, 2026-W53",
    "tuesday, 2027-01-04, 2026-W53"
  })
  void theNoteOfAWeek(String start, LocalDate day, String name) {
    String preferences = ON + "[agenda]\nweek_start = \"" + start + "\"\n";
    Path file = ROOT.resolve("journal").resolve(name + ".org");

    DailyNote missing =
        new Workspace(preferences, Map.of()).of(NotePeriod.WEEK, day).note().orElseThrow();
    DailyNote there =
        new Workspace(preferences, Map.of("journal/" + name + ".org", "x\n"))
            .of(NotePeriod.WEEK, day)
            .note()
            .orElseThrow();

    assertEquals(file, assertInstanceOf(DailyNote.Missing.class, missing).file());
    assertEquals(new DailyNote.InFile(file), there);
  }

  @Test
  void theNotesOneLevelDown() {
    Workspace workspace =
        new Workspace(
            ON,
            Map.of(
                "journal/2026-W53.org", "x\n",
                "journal/2026-12.org", "x\n",
                "journal/2026.org", "x\n"));

    PeriodJournal month = workspace.of(NotePeriod.MONTH, TODAY);
    PeriodJournal year = workspace.of(NotePeriod.YEAR, TODAY);

    assertInstanceOf(DailyNote.InFile.class, month.note().orElseThrow());
    assertInstanceOf(DailyNote.InFile.class, year.note().orElseThrow());
    assertEquals(
        List.of(false, false, false, false, true),
        month.parts().stream().map(Part::hasNote).toList());
    assertEquals(1, year.parts().stream().filter(Part::hasNote).count());
    assertTrue(year.parts().getLast().hasNote());
    // Such a note is that of no day.
    assertEquals(0, year.totals().notes());
  }

  @Test
  void notesInADateTree() {
    Workspace workspace =
        new Workspace(
            PROPERTIES.replace("[notes.daily]\n", "[notes.daily]\nmode = \"datetree\"\n")
                + "[notes.monthly]\nmode = \"datetree\"\n",
            Map.of(
                "journal.org",
                "* 2026\n** 2026-12 December\n*** 2026-12-30 Wednesday\n"
                    + ":PROPERTIES:\n:Mood: 4\n:END:\n"));

    PeriodJournal month = workspace.of(NotePeriod.MONTH, TODAY);

    assertInstanceOf(DailyNote.AtHeading.class, month.note().orElseThrow());
    assertEquals(1, month.totals().notes());
    assertEquals("4", month.properties().sums().get(0).orElseThrow().total().format());
    assertTrue(workspace.of(NotePeriod.YEAR, TODAY).parts().getLast().hasNote());
  }

  // --- The edges ----------------------------------------------------------------------------

  @Test
  void withoutDailyNotesNoDayHasOne() {
    Workspace workspace =
        new Workspace(
            PROPERTIES.replace("[notes.daily]\n", "[notes.daily]\nmode = \"off\"\n"), NOTES);
    for (NotePeriod kind : NotePeriod.values()) {
      PeriodJournal journal = workspace.of(kind, LocalDate.of(2027, 1, 2));
      assertTrue(journal.days().stream().noneMatch(DayCell::hasNote));
      assertEquals(0, journal.totals().notes());
      assertEquals(new DayProperties.Table(List.of(), List.of(), List.of()), journal.properties());
      assertTrue(journal.parts().stream().allMatch(part -> part.sums().isEmpty()));
    }
  }

  @Test
  void aWorkspaceWithoutAnyFile() {
    Workspace workspace = new Workspace("", Map.of());

    assertEquals(NOTHING, workspace.of(NotePeriod.WEEK, TODAY).totals());
    assertEquals(NOTHING, workspace.of(NotePeriod.MONTH, TODAY).totals());
    PeriodJournal year = workspace.of(NotePeriod.YEAR, TODAY);
    assertEquals(NOTHING, year.totals());
    assertEquals(365, year.days().size());
    assertEquals(12, year.parts().size());
    assertEquals(
        29,
        workspace.of(NotePeriod.YEAR, LocalDate.of(2024, 5, 1)).days().stream()
            .filter(day -> day.date().getMonthValue() == 2)
            .count());
  }

  @Test
  void aWorkspaceHasAFolder() {
    PeriodJournal.Request request =
        new Workspace("", Map.of())
            .request(JournalPeriod.of(NotePeriod.WEEK, TODAY, TODAY.getDayOfWeek()));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new PeriodJournal.Request(
                request.period(),
                request.files(),
                request.agenda(),
                request.preferences(),
                request.index(),
                List.of(),
                request.notes(),
                request.today(),
                request.now(),
                request.filter(),
                request.earlier()));
  }

  /** Wherever it is asked, it goes on no more, and gives nothing. */
  @ParameterizedTest
  @ValueSource(ints = {0, 1, 2, 3, 5, 20, 200, 370})
  void itIsDropped(int after) {
    Workspace workspace = new Workspace(KEYWORDS, Map.of("a.org", EVERYTHING));
    JournalPeriod year = workspace.period(NotePeriod.YEAR, TODAY);
    int[] asked = {0};

    Optional<PeriodJournal> journal =
        PeriodJournal.of(workspace.request(year), () -> asked[0]++ >= after);

    assertEquals(Optional.empty(), journal);
    assertEquals(after + 1, asked[0]);
  }

  /** Nothing of the content reaches a log. */
  @Test
  void itsTextSaysNothingOfTheContent() {
    PeriodJournal journal =
        new Workspace(KEYWORDS + HOLIDAYS + ON, Map.of("a.org", EVERYTHING))
            .of(NotePeriod.WEEK, TODAY);

    String text = journal + " " + journal.days() + journal.note();

    for (String word : List.of("First day", "New year", "anna", "Review")) {
      assertFalse(text.contains(word), word);
    }
  }

  /** Files with what the window has for them. */
  private static final class Workspace {
    private final Preferences preferences;
    private final List<FileOutline> files;
    private final WorkspaceIndex index;
    private Predicate<EntryInfo> filter = _ -> true;
    private String earlierTitle = "";

    private Workspace(String preferences, Map<String, String> texts) {
      this.preferences = Files.preferences(preferences);
      List<FileIndex> indexed =
          new TreeMap<>(texts)
              .entrySet().stream()
                  .map(file ->
                      FileIndex.of(
                          Files.file(
                              ROOT.resolve(file.getKey()).toString(),
                              preferences,
                              file.getValue())))
                  .toList();
      this.index = WorkspaceIndex.of(indexed);
      this.files = indexed.stream().map(FileIndex::outline).toList();
    }

    private AgendaSource agenda() {
      return DayNoteAgenda.of(
          WorkspaceAgenda.of(files, preferences.agenda()),
          DayNotes.of(preferences.notes(), List.of(ROOT)),
          preferences.agenda().untimedLast(),
          files);
    }

    private List<EarlierTask> earlier() {
      return files.stream()
          .flatMap(file -> file.entries().stream())
          .filter(entry -> entry.title().equals(earlierTitle))
          .map(entry -> new EarlierTask(entry, TODAY.minusDays(1)))
          .toList();
    }

    private DayJournal on(LocalDate day) {
      return DayJournal.of(
          new DayJournal.Request(
              files, agenda(), preferences, day, TODAY, NOW, filter, this::earlier));
    }

    private JournalPeriod period(NotePeriod kind, LocalDate day) {
      return JournalPeriod.of(kind, day, preferences.agenda().weekStart());
    }

    private PeriodJournal.Request request(JournalPeriod period) {
      return new PeriodJournal.Request(
          period,
          files,
          agenda(),
          preferences,
          index,
          List.of(ROOT),
          new NoteWriter(preferences, () -> "11111111-1111-4111-8111-000000000001"),
          TODAY,
          NOW,
          filter,
          this::earlier);
    }

    private PeriodJournal of(JournalPeriod period) {
      return PeriodJournal.of(request(period), () -> false).orElseThrow();
    }

    private PeriodJournal of(NotePeriod kind, LocalDate day) {
      return of(period(kind, day));
    }
  }
}
