package orgami.engine.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.clock.ClockedTime;
import orgami.engine.clock.ClockedTime.Period;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.journal.DayJournal.EarlierTask;
import orgami.engine.journal.DayJournal.Request;
import orgami.engine.journal.DayJournal.Summary;
import orgami.engine.notes.DayNoteAgenda;
import orgami.engine.notes.DayNotes;
import orgami.engine.preferences.JournalPreferences;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.preferences.JournalPreferences.Part;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.ViewProblem;
import orgami.engine.view.WorkspaceAgenda;

/** Today is Wednesday 3 February 2027, at 11:26. */
class DayJournalTest {
  private static final LocalDate TODAY = LocalDate.of(2027, 2, 3);
  private static final int NOW = 11 * 60 + 26;
  private static final String KEYWORDS =
      """
      [[todo.sequence]]
      active = ["TODO", "STARTED", "WAITING"]
      done = ["DONE", "CANCELLED"]
      """;

  // --- The part of each kind --------------------------------------------------

  /** The parts of an entry named E on the day before today, on today and on the day after. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      nullValues = "-",
      value = {
        // Scheduled, late, with a time.
        "* TODO E/SCHEDULED: <2027-02-03 Wed> | - | to-do None | -",
        "* TODO E/SCHEDULED: <2027-02-03 Wed 09:00-10:00> | - | schedule None 540-600 | -",
        "* TODO E/SCHEDULED: <2027-02-02 Tue> | to-do None | late DaysLate[days=1] | -",
        "* TODO E/SCHEDULED: <2027-02-02 Tue 08:00> | schedule None 480- | late DaysLate[days=1] |"
            + " -",
        "* TODO E/SCHEDULED: <2027-02-04 Thu> | - | - | to-do None",
        "* DONE E/SCHEDULED: <2027-02-03 Wed> | - | to-do None | -",
        "* DONE E/SCHEDULED: <2027-02-02 Tue> | to-do None | - | -",
        // Due.
        "* TODO E/DEADLINE: <2027-02-03 Wed> | - | to-do None | -",
        "* TODO E/DEADLINE: <2027-02-03 Wed 12:00> | - | schedule None 720- | -",
        "* TODO E/DEADLINE: <2027-02-02 Tue> | to-do None | late DaysPast[days=1] | -",
        "* TODO E/DEADLINE: <2027-02-04 Thu> | - | deadlines DaysLeft[days=1] | to-do None",
        // A plain date, a range of one day, of several.
        "* E/<2027-02-03 Wed> | - | to-do None | -",
        "* E/<2027-02-03 Wed 24:30> | - | schedule None 30- | -",
        "* E/<2027-02-03 Wed>--<2027-02-03 Wed> | - | to-do None | -",
        "* E/<2027-02-02 Tue>--<2027-02-04 Thu> | under-way 1/3 | under-way 2/3 | under-way 3/3",
        "* E/<2027-02-02 Tue 21:00>--<2027-02-03 Wed 06:00> | schedule 1/2 1260- | schedule 2/2"
            + " 360- | -",
        // Between its dates.
        "* TODO E/SCHEDULED: <2027-02-01 Mon> DEADLINE: <2027-02-06 Sat> | - | under-way"
            + " DaysLeft[days=3] | -",
        "* TODO E/SCHEDULED: <2027-02-01 Mon> DEADLINE: <2027-09-01 Wed> | - | under-way"
            + " DaysLeft[days=210] | -",
        "* TODO E/SCHEDULED: <2027-02-01 Mon> DEADLINE: <2027-02-03 Wed> | - | to-do None | -",
        "* TODO E/SCHEDULED: <2027-02-03 Wed> DEADLINE: <2027-02-04 Thu> | - | to-do None | to-do"
            + " None",
        // The records of a day.
        "* DONE E/CLOSED: [2027-02-03 Wed 09:40] | - | done Closed 580- | -",
        "* DONE E/CLOSED: [2027-02-02 Tue 09:40] | done Closed 580- | - | -",
        "* DONE E/CLOSED: [2027-02-03 Wed] | - | done Closed | -",
        "* E/CLOCK: [2027-02-03 Wed 09:00]--[2027-02-03 Wed 09:45] =>  0:45 | - | done"
            + " Clocked[start=2027-02-03T09:00, minutes=45] 540-585 | -",
        "* E/CLOCK: [2027-02-03 Wed 10:26] | - | under-way Running[since=2027-02-03T10:26,"
            + " minutes=60] | -",
        "* TODO E/- State ^WAITING^  from ^TODO^ [2027-02-04 Thu 08:00] | - | - | done"
            + " TODO>WAITING 480-",
        "* E/- Note taken on [2027-02-02 Tue 18:15] \\\\/  Rain. | done NoteTaken 1095- | - | -",
        "* E/- Seen on [2027-02-02 Tue 18:15] | - | - | -",
        "* E/:LOGBOOK:/- Note taken on [2027-02-03 Wed 07:05] \\\\/  Rain./:END: | - | done"
            + " NoteTaken 425- | -",
        "* E/:LOGBOOK:/- Refiled on [2027-02-03 Wed 07:05]/:END: | - | - | -",
        // The diary: read, it names the day; else it is in the list of every day.
        "* E/%%(diary-date 2 3 2027) Storm | - | - | -",
        "* E/%%(diary-date 2 3 2027) 14:00-15:30 Class | - | schedule None 840-930 | -",
        "* E/<%%(my-days)> | to-do None | to-do None | to-do None",
        // Hidden entries are nowhere.
        "* TODO E :ARCHIVE:/SCHEDULED: <2027-02-03 Wed> | - | - | -",
      })
  void thePartOfEachKind(String text, String before, String today, String after) {
    Workspace workspace = new Workspace(KEYWORDS, text.replace('/', '\n').replace('^', '"') + "\n");

    assertEquals(
        "%s | %s | %s".formatted(before, today, after).replace("null", "-"),
        "%s | %s | %s"
            .formatted(
                shown(workspace.on(TODAY.minusDays(1))),
                shown(workspace.on(TODAY)),
                shown(workspace.on(TODAY.plusDays(1)))));
  }

  private static String shown(DayJournal journal) {
    String text =
        journal.parts().stream()
            .flatMap(part ->
                part.lines().stream().map(line -> (part.part().word() + " " + words(line)).strip()))
            .collect(Collectors.joining(", "));
    return text.isEmpty() ? "-" : text;
  }

  private static String words(DayLine line) {
    String sign =
        switch (line.sign()) {
          case DaySign.PartOfRange(var part) -> part.day() + "/" + part.days();
          case DaySign.StateChanged(var from, var to) -> from.orElse("") + ">" + to.orElse("");
          case DaySign.NoteTaken _ -> "NoteTaken";
          case DaySign.None _ -> "None";
          case DaySign.Closed _ -> "Closed";
          default -> line.sign().toString();
        };
    return sign
        + (line.start().isPresent()
            ? " "
                + line.start().getAsInt()
                + "-"
                + line.end().stream().mapToObj(Integer::toString).findFirst().orElse("")
            : "");
  }

  // --- One part only ------------------------------------------------------------

  /** The entry stands in the first part of the list that takes it. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      nullValues = "-",
      value = {
        // Two dates: a time and an announced deadline.
        "schedule deadlines | <2027-02-03 Wed 09:00> | DEADLINE: <2027-02-05 Fri> | schedule",
        "deadlines schedule | <2027-02-03 Wed 09:00> | DEADLINE: <2027-02-05 Fri> | deadlines",
        // A first day with a time is of two parts by itself.
        "schedule under-way | <2027-02-03 Wed 09:00>--<2027-02-04 Thu> | - | schedule",
        "under-way schedule | <2027-02-03 Wed 09:00>--<2027-02-04 Thu> | - | under-way",
        // A section of the user, and one that no list names, which is the last.
        "Mine to-do | <2027-02-03 Wed> | - | Mine",
        "to-do Mine | <2027-02-03 Wed> | - | to-do",
        "to-do | <2027-02-03 Wed> | - | to-do",
        "schedule | <2027-02-03 Wed> | - | Mine",
        // Between its dates, whatever the order.
        "late deadlines under-way | - | SCHEDULED: <2027-02-01 Mon> DEADLINE: <2027-02-05 Fri> |"
            + " under-way",
        "deadlines late | - | SCHEDULED: <2027-02-01 Mon> DEADLINE: <2027-02-05 Fri> | deadlines",
        // Without a part of its own it is where the list of the day has it.
        "schedule to-do | - | DEADLINE: <2027-02-05 Fri> | to-do",
        "schedule to-do | - | SCHEDULED: <2027-02-01 Mon> | to-do",
        "schedule to-do | <2027-02-03 Wed 09:00>--<2027-02-04 Thu> | - | schedule",
        "schedule to-do | <2027-02-02 Tue>--<2027-02-04 Thu> | - | to-do",
        "schedule done | - | SCHEDULED: <2027-02-01 Mon> | Mine",
        // Habits take theirs from the others.
        "schedule to-do Mine habits | <2027-02-03 Wed 09:00> | SCHEDULED: <2027-02-03 Wed .+2d> |"
            + " habits",
        // Done takes none from the others.
        "done schedule to-do | <2027-02-03 Wed> | CLOSED: [2027-02-03 Wed 10:00] | done to-do",
        "to-do done | <2027-02-03 Wed> | CLOSED: [2027-02-03 Wed 10:00] | to-do done",
      })
  void anEntryStandsInTheFirstPartThatTakesIt(
      String parts, String date, String planning, String expected) {
    boolean habit = parts.contains("habits");
    Workspace workspace =
        new Workspace(
            KEYWORDS
                + parts(parts.split(" "))
                + """
                [[ui.journal.section]]
                name = "Mine"
                query = "tag:mine"
                """,
            "* %s E :mine:\n%s%s%s"
                .formatted(
                    planning != null && planning.startsWith("CLOSED") ? "DONE" : "TODO",
                    planning == null ? "" : planning + "\n",
                    habit ? ":PROPERTIES:\n:STYLE: habit\n:END:\n" : "",
                    date == null ? "" : date + "\n"));

    List<String> words =
        workspace.on(TODAY).parts().stream().map(part -> part.part().word()).toList();

    assertEquals(
        expected,
        String.join(" ", words),
        () -> "a section that is not named comes last: " + parts);
  }

  /** On each day of a workspace that has everything. */
  @Test
  void noEntryStandsInTwoPartsButDone() {
    Workspace workspace = new Workspace(EVERYTHING_PREFERENCES, EVERYTHING);
    int seen = 0;
    for (int i = -40; i <= 40; i++) {
      DayJournal journal = workspace.on(TODAY.plusDays(i));
      Set<EntryInfo> before = new HashSet<>();
      for (DayPart part : journal.parts()) {
        assertFalse(part.lines().isEmpty());
        if (part.part() == NamedPart.DONE) {
          continue;
        }
        Set<EntryInfo> own = new HashSet<>();
        part.lines().forEach(line -> own.add(line.entry()));
        assertTrue(own.stream().noneMatch(before::contains), journal.toString());
        before.addAll(own);
        seen++;
        if (i != 0) {
          assertFalse(
              Set.of(NamedPart.LATE, NamedPart.DEADLINES, NamedPart.EARLIER_NOTES)
                  .contains(part.part()));
          assertTrue(
              part.part() != NamedPart.UNDER_WAY
                  || part.lines().stream()
                      .allMatch(line -> line.sign() instanceof DaySign.PartOfRange));
        }
      }
    }
    assertTrue(seen > 20);
  }

  private static final String EVERYTHING_PREFERENCES =
      KEYWORDS
          + """
          [ui.journal]
          under_way = "todo:STARTED"
          [[ui.journal.section]]
          name = "Waiting"
          query = "todo:WAITING"
          [[ui.journal.section]]
          name = "Yard"
          query = "tag:yard"
          on = "every-day"
          """;

  private static final String EVERYTHING =
      """
      * TODO Planned
      SCHEDULED: <2027-02-03 Wed 09:00>
      <2027-02-03 Wed>
      * TODO Late twice
      DEADLINE: <2027-02-02 Tue> SCHEDULED: <2027-01-30 Sat>
      * TODO Statement
      DEADLINE: <2027-02-05 Fri>
      * TODO Report
      SCHEDULED: <2027-01-30 Sat> DEADLINE: <2027-02-12 Fri>
      <2027-02-01 Mon>--<2027-02-04 Thu>
      * STARTED Shed :yard:
      * STARTED Gate
      SCHEDULED: <2027-02-01 Mon>
      * WAITING Answer
      * WAITING Quote
      <2027-02-03 Wed>
      * TODO Walk
      SCHEDULED: <2027-02-03 Wed .+1d>
      :PROPERTIES:
      :STYLE: habit
      :END:
      * DONE Review
      CLOSED: [2027-02-03 Wed 09:40] SCHEDULED: <2027-02-03 Wed>
      :LOGBOOK:
      - State "DONE"       from "TODO"       [2027-02-03 Wed 09:40]
      - State "TODO"       from "WAITING"    [2027-02-03 Wed 08:10]
      - Note taken on [2027-02-03 Wed 08:30] \\\\
        Half of it.
      CLOCK: [2027-02-03 Wed 09:00]--[2027-02-03 Wed 09:35] =>  0:35
      :END:
      """;

  @Test
  void theDayOfEverything() {
    DayJournal journal = new Workspace(EVERYTHING_PREFERENCES, EVERYTHING).on(TODAY);

    assertEquals(
        """
        schedule: Planned
        to-do: Review, Quote
        late: Late twice, Gate, Late twice
        deadlines: Statement
        under-way: Report, Shed
        habits: Walk
        done: Review WAITING>TODO, Review NoteTaken, Review Clocked, Review Closed
        Waiting: Answer
        """,
        titles(journal));
    // The planned one, Quote, Review, Late twice and Gate.
    assertEquals(new Summary(1, 5, 35), journal.summary());
  }

  private static String titles(DayJournal journal) {
    StringBuilder text = new StringBuilder();
    for (DayPart part : journal.parts()) {
      text.append(part.part().word()).append(": ");
      text.append(
          part.lines().stream()
              .map(line ->
                  line.entry().title()
                      + (part.part() == NamedPart.DONE
                          ? " " + words(line).replaceAll("[\\[ ].*", "")
                          : ""))
              .collect(Collectors.joining(", ")));
      text.append('\n');
    }
    return text.toString();
  }

  /**
   * Where the lines go of a part that {@code ui.journal.parts} does not name: to Schedule or To do,
   * as the list of the day has them, or nowhere if that list has none. The others stay as they are.
   */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      nullValues = "-",
      value = {
        "schedule | - | Review, Planned, Quote",
        "to-do | Planned | -",
        "late | Planned | Late twice, Gate, Review, Late twice, Quote",
        "deadlines | Planned | Review, Quote, Statement",
        "under-way | Planned | Review, Report, Quote",
        "earlier-notes | Planned | Review, Quote",
        "habits | Planned | Review, Quote, Walk",
        "done | Planned | Review, Quote",
      })
  void aPartThatIsNotNamedIsNotThere(String left, String schedule, String toDo) {
    List<String> others =
        JournalPreferences.DEFAULTS.parts().stream()
            .map(Part::word)
            .filter(word -> !word.equals(left))
            .toList();
    Workspace workspace =
        new Workspace(KEYWORDS + parts(others.toArray(String[]::new)), EVERYTHING);
    workspace.earlier =
        workspace.files.getFirst().entries().stream()
            .filter(entry -> entry.title().equals("Answer"))
            .map(entry -> new EarlierTask(entry, TODAY.minusDays(1)))
            .toList();

    DayJournal journal = workspace.on(TODAY);

    assertEquals(others, journal.parts().stream().map(part -> part.part().word()).toList());
    String all = "\n" + titles(journal);
    assertEquals(schedule != null, all.contains("\nschedule: " + schedule + "\n"), all);
    assertEquals(toDo != null, all.contains("\nto-do: " + toDo + "\n"), all);
  }

  /** The reminders of the system are no entries: their part takes none from the others. */
  @Test
  void thePartOfTheRemindersOfTheSystemHasNoEntry() {
    String[] parts = {"schedule", "to-do", "late"};
    String[] more = {"system_reminders", "schedule", "to-do", "late"};
    assertEquals(
        titles(new Workspace(KEYWORDS + parts(parts), EVERYTHING).on(TODAY)),
        titles(new Workspace(KEYWORDS + parts(more), EVERYTHING).on(TODAY)));
  }

  // --- Under way ----------------------------------------------------------------

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {"late | late DaysLate[days=2]", "under-way | under-way DaysLeft[days=3]"})
  void anEntryBetweenItsDatesIsWhereThePreferencesPutIt(String word, String expected) {
    String entry = "* TODO E\nSCHEDULED: <2027-02-01 Mon> DEADLINE: <2027-02-06 Sat>\n";
    String preferences = "[ui.journal]\nscheduled_before_deadline = \"" + word + "\"\n";

    assertEquals(expected, shown(new Workspace(preferences, entry).on(TODAY)));
  }

  /** Org has no state for work in progress. */
  @ParameterizedTest
  @ValueSource(strings = {"", "[ui.journal]\nunder_way = \"\"\n"})
  void withoutAQueryNoKeywordIsUnderWay(String preferences) {
    String text = "* STARTED Shed\n* STARTED Fair\n<2027-02-02 Tue>--<2027-02-04 Thu>\n";

    assertEquals(
        "under-way: Fair\n", titles(new Workspace(KEYWORDS + preferences, text).on(TODAY)));
  }

  /** The agenda may list the deadline alone: the entry is between its dates all the same. */
  @Test
  void aWarningAloneIsEnoughToBeUnderWay() {
    String hidden = "[agenda]\nskip_scheduled_if_deadline_is_shown = true\n";
    String entry = "* TODO E\nSCHEDULED: <2027-02-01 Mon> DEADLINE: <2027-02-06 Sat>\n";

    assertEquals("under-way DaysLeft[days=3]", shown(new Workspace(hidden, entry).on(TODAY)));
  }

  /** Unless the query speaks of states, what is done is not under way. */
  @ParameterizedTest
  @CsvSource({
    "tag:now, A",
    "todo:STARTED, C",
    "tag:now todo:any, A B",
    "tag:now done, B",
    "todo:DONE, B"
  })
  void theQueryOfWhatIsUnderWay(String query, String expected) {
    Workspace workspace =
        new Workspace(
            KEYWORDS + "[ui.journal]\nunder_way = \"" + query + "\"\n",
            "* TODO A :now:\n* DONE B :now:\n* STARTED C\n* TODO D :now:ARCHIVE:\n");

    assertEquals("under-way: " + expected.replace(" ", ", ") + "\n", titles(workspace.on(TODAY)));
    assertEquals("", titles(workspace.on(TODAY.plusDays(1))));
    assertEquals("", titles(workspace.on(TODAY.minusDays(1))));
  }

  @Test
  void aClockThatRunsIsTheFirstReason() {
    Workspace workspace =
        new Workspace(
            "",
            """
            * A
            <2027-02-01 Mon>--<2027-02-04 Thu>
            * B
            <2027-02-01 Mon>--<2027-02-04 Thu>
            CLOCK: [2027-02-02 Tue 23:26]
            """);

    assertEquals(
        "under-way Running[since=2027-02-02T23:26, minutes=720], under-way 3/4",
        shown(workspace.on(TODAY)));
    // What runs now is not known to have run on the day before.
    assertEquals("under-way 2/4, under-way 2/4", shown(workspace.on(TODAY.minusDays(1))));
  }

  /** Whichever part has the line, on every day; the entry is under way only if none has it. */
  @Test
  void aLineSaysThatTheClockOfItsEntryRuns() {
    Workspace workspace =
        new Workspace(
            KEYWORDS,
            """
            * TODO Late
            SCHEDULED: <2027-02-01 Mon>
            CLOCK: [2027-02-03 Wed 11:00]
            CLOCK: [2027-02-03 Wed 09:00]--[2027-02-03 Wed 09:30] =>  0:30
            * TODO Planned
            SCHEDULED: <2027-02-04 Thu 09:00>
            CLOCK: [2027-02-03 Wed 10:26]
            * TODO Quiet
            SCHEDULED: <2027-02-01 Mon>
            """);

    DayJournal journal = workspace.on(TODAY);

    assertEquals("late: Late, Quiet\nunder-way: Planned\ndone: Late Clocked\n", titles(journal));
    assertEquals(
        List.of("26", "-", "60", "26"),
        journal.parts().stream()
            .flatMap(part -> part.lines().stream())
            .map(DayJournalTest::runs)
            .toList());
    DayJournal tomorrow = workspace.on(TODAY.plusDays(1));
    assertEquals("schedule: Planned\n", titles(tomorrow));
    assertEquals("60", runs(tomorrow.parts().getFirst().lines().getFirst()));
  }

  private static String runs(DayLine line) {
    return line.running().map(clock -> Long.toString(clock.minutes())).orElse("-");
  }

  /** A query about stuck projects needs to know what keeps a project going. */
  @Test
  void aQueryThatCannotBeEvaluatedIsTold() {
    String unknown =
        """
        [projects]
        next_keywords = []
        """;
    String asked =
        """
        [lists]
        default_sort = ["nothing-known"]
        [ui.journal]
        under_way = "stuck"
        [[ui.journal.section]]
        name = "Stuck"
        query = "stuck"
        [[ui.journal.section]]
        name = "Every day"
        query = "stuck"
        on = "every-day"
        [[ui.journal.section]]
        name = "None"
        query = "tag:none"
        """;
    String entry = "* TODO A\n<2027-02-02 Tue>--<2027-02-04 Thu>\n";
    Workspace workspace = new Workspace(unknown + asked, entry);

    DayJournal journal = workspace.on(TODAY);

    assertEquals("under-way: A\n", titles(journal));
    assertEquals(
        List.of("under-way", "Stuck", "Every day"),
        journal.problems().stream().map(problem -> problem.part().word()).toList());
    assertTrue(
        journal.problems().stream()
            .allMatch(problem -> problem.reason() instanceof ViewProblem.NoNextAction));
    assertEquals(
        List.of("Every day"),
        workspace.on(TODAY.plusDays(1)).problems().stream()
            .map(problem -> problem.part().word())
            .toList());
    assertEquals(List.of(), new Workspace("", entry).on(TODAY).problems());
  }

  // --- Inactive timestamps -----------------------------------------------------------

  private static final String INACTIVE = "[agenda]\ninactive_timestamps = true\n";

  /** On the day before today, on today and on the day after, as the active ones. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "[2027-02-03 Wed] | - | to-do None | -",
        "[2027-02-03 Wed 09:00-10:00] | - | schedule None 540-600 | -",
        "[2027-02-03 Wed]--[2027-02-03 Wed] | - | to-do None | -",
        "[2027-02-02 Tue]--[2027-02-04 Thu] | under-way 1/3 | under-way 2/3 | under-way 3/3",
        "[2027-02-02 Tue 21:00]--[2027-02-03 Wed 06:00] | schedule 1/2 1260- | schedule 2/2 360- |"
            + " -",
      })
  void anInactiveTimestampIsWhereAnActiveOneIs(
      String stamp, String before, String today, String after) {
    String expected = "%s | %s | %s".formatted(before, today, after);
    for (String written : List.of(stamp, stamp.replace('[', '<').replace(']', '>'))) {
      Workspace workspace = new Workspace(INACTIVE, "* TODO E\nSee " + written + ".\n");
      assertEquals(
          expected,
          "%s | %s | %s"
              .formatted(
                  shown(workspace.on(TODAY.minusDays(1))),
                  shown(workspace.on(TODAY)),
                  shown(workspace.on(TODAY.plusDays(1)))));
    }
    assertEquals("-", shown(new Workspace("", "* TODO E\nSee " + stamp + ".\n").on(TODAY)));
  }

  /** The line of each record, with the word of Done that takes it. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "clock | CLOCK: [2027-02-03 Wed 09:00]--[2027-02-03 Wed 09:45] =>  0:45 | schedule",
        "clock | CLOCK: [2027-02-02 Tue 23:00]--[2027-02-03 Wed 00:45] =>  1:45 | schedule",
        "state | - State ^WAITING^    from ^TODO^       [2027-02-03 Wed 08:00] | schedule",
        "note | - Note taken on [2027-02-03 Wed 08:30] | schedule",
        "note | - Note taken on [2027-02-03 Wed] | to-do",
        "closed | CLOSED: [2027-02-03 Wed 08:30] | schedule",
      })
  void aLineOfDoneIsInNoOtherPart(String word, String line, String part) {
    // The first line of the text, so that CLOSED: is not that of the planning line.
    String text = "* E\nText.\n:LOGBOOK:\n%s\n:END:\n".formatted(line.replace('^', '"'));
    for (String done : List.of("closed", "clock", "state", "note")) {
      DayJournal journal =
          new Workspace(KEYWORDS + INACTIVE + "[ui.journal]\ndone = [\"" + done + "\"]\n", text)
              .on(TODAY);
      assertEquals((done.equals(word) ? "done" : part), words(journal), () -> done + ": " + line);
    }
    assertEquals(
        part,
        words(new Workspace(KEYWORDS + INACTIVE + parts("schedule", "to-do"), text).on(TODAY)));
  }

  private static String words(DayJournal journal) {
    return journal.parts().stream()
        .map(found -> found.part().word())
        .collect(Collectors.joining(" "));
  }

  /** Other records and a date in a note stay; the agenda has no line for a clock that runs. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "- Refiled on [2027-02-03 Wed 07:05] | schedule",
        "- Rescheduled from ^[2027-02-09 Tue]^ on [2027-02-03 Wed 07:05] | schedule",
        "CLOCK: [2027-02-03 Wed 10:00] | under-way",
        "CLOCK: [2027-02-03 Wed 10:00]--[2027-02-03 Wed 09:00] => -1:00 | schedule",
        "- Note taken on [2027-02-01 Mon 07:05] \\\\/  For [2027-02-03 Wed]. | to-do",
      })
  void whatDoneDoesNotListStays(String line, String part) {
    String text =
        "* E\n:LOGBOOK:\n%s\n:END:\n".formatted(line.replace('^', '"').replace('/', '\n'));
    assertEquals(part, words(new Workspace(KEYWORDS + INACTIVE, text).on(TODAY)));
  }

  /** The change to the state in which it was closed is not listed, but Done has the entry. */
  @Test
  void aClosedEntryIsUnderDoneOnly() {
    String text =
        """
        * DONE Review
        CLOSED: [2027-02-03 Wed 09:40]
        :LOGBOOK:
        - State "DONE"       from "TODO"       [2027-02-03 Wed 09:40]
        :END:
        """;
    assertEquals("done Closed 580-", shown(new Workspace(INACTIVE, text).on(TODAY)));
  }

  /** The entry is there for the other reason, wherever the part of the inactive date is. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "SCHEDULED: <2027-02-01 Mon> | late DaysLate[days=2]",
        "DEADLINE: <2027-02-01 Mon> | late DaysPast[days=2]",
        "DEADLINE: <2027-02-05 Fri> | deadlines DaysLeft[days=2]",
        "SCHEDULED: <2027-02-01 Mon> DEADLINE: <2027-02-05 Fri> | under-way DaysLeft[days=2]",
        "SCHEDULED: <2027-02-03 Wed> | to-do None",
        "<2027-02-02 Tue>--<2027-02-04 Thu> | under-way 2/3",
        "CLOCK: [2027-02-03 Wed 11:00] | under-way Running[since=2027-02-03T11:00, minutes=26]",
        ":LOGBOOK:/:END: | Yard None",
        "Text. | schedule None 600-",
      })
  void anInactiveDateTakesNoEntryFromAnotherPart(String first, String expected) {
    String section = "[[ui.journal.section]]\nname = \"Yard\"\nquery = \"tag:yard\"\n";
    String text =
        "* TODO E%s\n%s\nSee [2027-02-03 Wed 10:00].\n"
            .formatted(expected.startsWith("Yard") ? " :yard:" : "", first.replace('/', '\n'));

    assertEquals(expected, shown(new Workspace(INACTIVE + section, text).on(TODAY)));
  }

  @Test
  void anInactiveDateLeavesAHabitAndAnEarlierNoteWhereTheyAre() {
    Workspace workspace =
        new Workspace(
            INACTIVE,
            """
            * TODO Walk
            SCHEDULED: <2027-02-03 Wed .+1d>
            :PROPERTIES:
            :STYLE: habit
            :END:
            [2027-02-03 Wed 10:00]
            * TODO Left
            [2027-02-03 Wed 10:00]
            """);
    EntryInfo left = workspace.files.getFirst().entries().getLast();
    workspace.earlier = List.of(new EarlierTask(left, TODAY.minusDays(1)));

    assertEquals("earlier-notes: Left\nhabits: Walk\n", titles(workspace.on(TODAY)));
  }

  /** The active range is one with the date before it, so that only this one is on the day. */
  @Test
  void aRangeThatAnInactiveDateStartsIsNotLost() {
    Workspace workspace = new Workspace(INACTIVE, "* TODO E\n[2027-02-02 Tue]--<2027-02-04 Thu>\n");

    assertEquals("under-way 3/3", shown(workspace.on(TODAY.plusDays(1))));
  }

  /** The agenda has a task of the note for a date of its text in place of the note. */
  @Test
  void aClockedTaskOfTheNoteOfTheDayStaysToDo() {
    String clocked = "CLOCK: [2027-02-03 Wed 08:00]--[2027-02-03 Wed 08:30] =>  0:30\n";
    String text = "* TODO A\n" + clocked + "* TODO B\n* TODO C\n[2027-02-03 Wed 07:00]\n";

    DayJournal without = ofNote("", text);
    DayJournal with = ofNote(INACTIVE, text);

    assertEquals("to-do: A, B, C\ndone: A Clocked\n", titles(without));
    assertEquals("to-do: A, B, C\ndone: A Clocked\n", titles(with));
    assertEquals(new Summary(0, 3, 30), without.summary());
    assertEquals(without.summary(), with.summary());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "[ui.journal]\nparts = [\"schedule\", \"to-do\"]\n",
        "[ui.journal]\nparts = [\"under-way\", \"schedule\", \"late\", \"to-do\"]\n",
        "[ui.journal]\ndone = []\n",
      })
  void aMentionDoesNotChangeTheCount(String more) {
    String text =
        EVERYTHING
            + """
            * TODO Late, and named today
            SCHEDULED: <2027-02-01 Mon>
            [2027-02-03 Wed] and [2027-02-01 Mon]--[2027-02-05 Fri]
            * TODO Announced, and named at nine
            DEADLINE: <2027-02-05 Fri>
            [2027-02-03 Wed 09:00]
            * TODO Named only [2027-02-03 Wed]
            * TODO From one bracket to the other
            <2027-02-02 Tue>--[2027-02-04 Thu]
            * TODO Clocked now
            <2027-02-03 Wed>
            CLOCK: [2027-02-03 Wed 11:00]
            """;
    Workspace without = new Workspace(KEYWORDS + more, text);
    Workspace with = new Workspace(KEYWORDS + INACTIVE + more, text);
    boolean differs = false;
    for (int i = -5; i <= 5; i++) {
      DayJournal expected = without.on(TODAY.plusDays(i));
      DayJournal journal = with.on(TODAY.plusDays(i));
      assertEquals(expected.summary(), journal.summary(), "day " + i);
      assertEquals(expected.dates().size(), journal.dates().size());
      differs |= !titles(expected).equals(titles(journal));
    }
    assertTrue(differs);
  }

  @Test
  void theEarlierNotesAreAskedOnce() {
    Workspace workspace = new Workspace(INACTIVE, "* TODO A\n");
    int[] asked = {0};
    DayJournal.of(
        new Request(
            workspace.files,
            WorkspaceAgenda.of(workspace.files, workspace.preferences.agenda()),
            workspace.preferences,
            TODAY,
            TODAY,
            NOW,
            _ -> true,
            () -> {
              asked[0]++;
              return List.of();
            }));
    assertEquals(1, asked[0]);
  }

  // --- Sections, earlier notes, filter --------------------------------------------

  @Test
  void aSectionIsOnTheDaysThatItSays() {
    Workspace workspace = new Workspace(EVERYTHING_PREFERENCES, "* WAITING A\n* B :yard:\n");

    assertEquals("Waiting: A\nYard: B\n", titles(workspace.on(TODAY)));
    assertEquals("Yard: B\n", titles(workspace.on(TODAY.plusDays(9))));
    assertEquals("Yard: B\n", titles(workspace.on(TODAY.minusDays(9))));
  }

  @Test
  void theTasksOfEarlierNotesAreThoseThatAreGiven() {
    Workspace workspace =
        new Workspace("", "* TODO A\nSCHEDULED: <2027-02-03 Wed>\n* TODO B\n* TODO C :ARCHIVE:\n");
    List<EntryInfo> entries = workspace.files.getFirst().entries();
    LocalDate noted = TODAY.minusDays(2);
    workspace.earlier = entries.stream().map(entry -> new EarlierTask(entry, noted)).toList();

    DayJournal journal = workspace.on(TODAY);

    assertEquals("to-do: A\nearlier-notes: B\n", titles(journal));
    assertEquals(
        new DaySign.LeftInNote(noted),
        journal.part(NamedPart.EARLIER_NOTES).orElseThrow().lines().getFirst().sign());
    assertEquals("", titles(workspace.on(TODAY.plusDays(1))));
  }

  @Test
  void theTasksOfTheNoteOfTheDayAreToDo() {
    DayJournal journal = ofNote("", "* TODO A\n");

    assertEquals("to-do None", shown(journal));
    assertEquals(
        Optional.of(AgendaItem.Kind.NOTE),
        journal.parts().getFirst().lines().getFirst().item().map(AgendaItem::kind));
    assertEquals(new Summary(0, 1, 0), journal.summary());
  }

  /** Returns today, whose note has a text. */
  private static DayJournal ofNote(String more, String note) {
    Path root = Path.of("org").toAbsolutePath();
    String text =
        "[notes.daily]\nmode = \"file-per-day\"\ndirectory = \"journal\"\ntasks = \"show\"\n"
            + more;
    Preferences preferences = Files.preferences(text);
    List<FileOutline> files =
        List.of(
            FileOutline.of(
                Files.file(root.resolve("journal/2027-02-03.org").toString(), text, note)));
    AgendaSource agenda =
        DayNoteAgenda.of(
            WorkspaceAgenda.of(files, preferences.agenda()),
            DayNotes.of(preferences.notes(), List.of(root)),
            true,
            files);
    return DayJournal.of(
        new Request(files, agenda, preferences, TODAY, TODAY, NOW, _ -> true, List::of));
  }

  @Test
  void theFilterIsForTheLinesAndTheCount() {
    Workspace workspace =
        new Workspace(
            KEYWORDS + holiday(),
            """
            * DONE A :in:
            CLOSED: [2027-02-03 Wed 09:00]
            CLOCK: [2027-02-03 Wed 08:00]--[2027-02-03 Wed 09:00] =>  1:00
            * TODO B
            SCHEDULED: <2027-02-03 Wed>
            CLOCK: [2027-02-03 Wed 08:00]--[2027-02-03 Wed 09:00] =>  1:00
            * TODO C :in:
            DEADLINE: <2027-02-01 Mon>
            * %%(diary-date 2 3 2027) Storm
            """);
    workspace.filter = entry -> entry.tags().contains("in");

    DayJournal journal = workspace.on(TODAY);

    assertEquals("late: C\ndone: A Clocked, A Closed\n", titles(journal));
    assertEquals(new Summary(1, 2, 60), journal.summary());
    assertEquals(1, journal.dates().size());
  }

  // --- The names of the day --------------------------------------------------------

  private static String holiday() {
    return """
    [[agenda.holiday]]
    name = "Candlemas"
    date = "02-03"
    [[agenda.holiday]]
    name = "Other"
    date = "02-04"
    """;
  }

  @Test
  void holidaysAndDiaryLinesNameTheDay() {
    Workspace workspace =
        new Workspace(
            holiday(),
            """
            * Family
            %%(diary-anniversary 2 3 1993) Birthday of Ada (%d)
            * Class
            %%(diary-date 2 3 2027) 14:00 Lesson
            """);

    DayJournal journal = workspace.on(TODAY);

    assertEquals(
        List.of("Candlemas", "Birthday of Ada (34)"),
        journal.dates().stream().map(DayJournal.DayName::text).toList());
    assertEquals("schedule: Class\n", titles(journal));
    assertEquals(
        Optional.of("14:00 Lesson"),
        journal.parts().getFirst().lines().getFirst().item().flatMap(AgendaItem::text));
    assertEquals(
        List.of("Other"),
        workspace.on(TODAY.plusDays(1)).dates().stream().map(DayJournal.DayName::text).toList());
    assertFalse(journal.toString().contains("Ada"));
  }

  // --- Done, the clock, the count -----------------------------------------------------

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "closed clock state note | Closed Clocked WAITING>TODO NoteTaken",
        "state | WAITING>TODO TODO>DONE",
        "closed | Closed",
        "closed state | Closed WAITING>TODO",
        "note | NoteTaken",
        "clock | Clocked",
      })
  void doneListsWhatIsAskedFor(String done, String expected) {
    Workspace workspace =
        new Workspace(
            KEYWORDS + "[ui.journal]\ndone = [\"" + done.replace(" ", "\", \"") + "\"" + "]\n",
            EVERYTHING);

    Set<String> shown =
        workspace.on(TODAY).part(NamedPart.DONE).orElseThrow().lines().stream()
            .map(line -> words(line).replaceAll("[\\[ ].*", ""))
            .collect(Collectors.toSet());

    assertEquals(Set.of(expected.split(" ")), shown);
  }

  @Test
  void doneIsNotThereWithoutARecord() {
    Workspace workspace = new Workspace(KEYWORDS + "[ui.journal]\ndone = []\n", EVERYTHING);

    assertEquals(Optional.empty(), workspace.on(TODAY).part(NamedPart.DONE));
    // The count does not depend on it.
    assertEquals(35, workspace.on(TODAY).summary().clockedMinutes());
  }

  /** The log of the lists is where it was if no part says what was done, and else nowhere. */
  @Test
  void theLogOfTheListsIsLeftToThePartDone() {
    String log = KEYWORDS + "[agenda]\nlog_mode = [\"closed\", \"clock\"]\n";

    assertEquals(
        "schedule: Review, Planned, Review\nto-do: Review, Quote\n",
        titles(
                new Workspace(
                        log
                            + parts(
                                "schedule", "to-do", "late", "deadlines", "under-way", "habits"),
                        EVERYTHING)
                    .on(TODAY))
            .replaceAll("(?m)^(late|deadlines|under-way|habits): .*\n", ""));
    assertTrue(titles(new Workspace(log, EVERYTHING).on(TODAY)).startsWith("schedule: Planned\n"));
  }

  @ParameterizedTest
  @ValueSource(ints = {-2, -1, 0, 1})
  void theClockLinesAreTheClockedTimeOfTheDay(int days) {
    LocalDate day = TODAY.plusDays(days);
    Workspace workspace =
        new Workspace(
            "",
            """
            * A
            CLOCK: [2027-02-02 Tue 23:10]--[2027-02-03 Wed 00:50] =>  1:40
            CLOCK: [2027-02-03 Wed 09:00]--[2027-02-03 Wed 10:30] =>  9:99
            ** B
            CLOCK: [2027-02-01 Mon 22:00]--[2027-02-04 Thu 01:00] => 51:00
            CLOCK: [2027-02-03 Wed 09:00]--[2027-02-03 Wed 08:00] => -1:00
            CLOCK: [2027-02-03 Wed 11:00]
            """);
    long expected = ClockedTime.of(workspace.files.getFirst(), Period.ofDays(day, day)).ofFile();

    DayJournal journal = workspace.on(day);

    assertEquals(expected, journal.summary().clockedMinutes());
    assertEquals(
        expected,
        journal.part(NamedPart.DONE).orElseThrow().lines().stream()
            .mapToLong(line -> ((DaySign.Clocked) line.sign()).minutes())
            .sum());
    if (days == 0) {
      // A clock of the night before starts with the day.
      assertEquals(
          List.of(OptionalInt.of(0), OptionalInt.of(0), OptionalInt.of(540)),
          journal.part(NamedPart.DONE).get().lines().stream().map(DayLine::start).toList());
    }
  }

  /** Emacs counts it in every period; a day would have it again each time. */
  @Test
  void aDurationWithoutDateIsOfNoDay() {
    Workspace workspace = new Workspace("", "* A\nCLOCK: =>  2:00\n");

    assertEquals(
        120, ClockedTime.of(workspace.files.getFirst(), Period.ofDays(TODAY, TODAY)).ofFile());
    assertEquals(new Summary(0, 0, 0), workspace.on(TODAY).summary());
    assertEquals(List.of(), workspace.on(TODAY).parts());
  }

  @Test
  void theTasksOfTheDayAreCountedOnce() {
    Workspace workspace =
        new Workspace(
            KEYWORDS,
            """
            * TODO Twice
            <2027-02-03 Wed 09:00> <2027-02-03 Wed 14:00>
            * DONE Planned and done
            CLOSED: [2027-02-03 Wed 10:00] SCHEDULED: <2027-02-03 Wed>
            * DONE Late and done
            CLOSED: [2027-02-03 Wed 10:00] SCHEDULED: <2027-02-01 Mon>
            * DONE Not planned
            CLOSED: [2027-02-03 Wed 10:00]
            * TODO Late
            SCHEDULED: <2027-02-01 Mon>
            * No task
            <2027-02-03 Wed>
            * TODO Announced
            DEADLINE: <2027-02-05 Fri>
            * TODO Not read
            <%%(my-days)>
            """);

    assertEquals(new Summary(3, 5, 0), workspace.on(TODAY).summary());
    assertEquals(new Summary(0, 0, 0), workspace.on(TODAY.plusDays(1)).summary());
    // Late is late today only; what was closed later was open then, but the files say it is done.
    assertEquals(new Summary(1, 2, 0), workspace.on(TODAY.minusDays(2)).summary());
  }

  // --- Events -------------------------------------------------------------------------

  @Test
  void aPartIsGivenItsPlaceForTheEvents() {
    Workspace workspace =
        new Workspace(
            parts("late", "schedule", "to-do"),
            "* TODO A\nSCHEDULED: <2027-02-01 Mon>\n* TODO B\nSCHEDULED: <2027-02-03 Wed>\n");

    DayJournal journal = workspace.on(TODAY);

    assertEquals("late: A\nto-do: B\n", titles(journal));
    List<String> words = new ArrayList<>();
    journal.partsWith(NamedPart.SCHEDULE).forEach(part -> words.add(part.part().word()));
    assertEquals(List.of("late", "schedule", "to-do"), words);
    assertEquals(journal.parts(), journal.partsWith(NamedPart.TO_DO));
    assertEquals(journal.parts(), journal.partsWith(NamedPart.HABITS));
  }

  private static String parts(String... words) {
    return "[ui.journal]\nparts = [\"" + String.join("\", \"", words) + "\"]\n";
  }

  /** Files with what the window has for them. */
  private static final class Workspace {
    private final Preferences preferences;
    private final List<FileOutline> files;
    private Predicate<EntryInfo> filter = _ -> true;
    private List<EarlierTask> earlier = List.of();

    private Workspace(String preferences, String text) {
      this.preferences = Files.preferences(preferences);
      this.files = List.of(FileOutline.of(Files.file("a.org", preferences, text)));
    }

    private DayJournal on(LocalDate day) {
      AgendaSource agenda = WorkspaceAgenda.of(files, preferences.agenda());
      return DayJournal.of(
          new Request(files, agenda, preferences, day, TODAY, NOW, filter, () -> earlier));
    }
  }
}
