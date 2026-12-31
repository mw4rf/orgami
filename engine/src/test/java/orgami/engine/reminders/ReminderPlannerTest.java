package orgami.engine.reminders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.NotificationPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ReminderPreferences.LeadTime;
import orgami.engine.query.QueryError;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.WorkspaceAgenda;

/** A reminder is written "due title KIND occurrence rule/lead". 2 December 2026 is a Wednesday. */
class ReminderPlannerTest {
  private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
  private static final String ANY = rule("date:any", "\"1d\", \"1h\"", "09:00");

  // --- Habits ------------------------------------------------------------------

  /** A list has a habit on today only; it is due on its days all the same. */
  @Test
  void aHabitIsAnnouncedOnItsDays() {
    String text =
        "* TODO a\nSCHEDULED: <2026-12-04 Fri 10:00 .+2d>\n:PROPERTIES:\n:STYLE: habit\n:END:\n";
    String expected =
        """
        2026-12-04T09:00 a SCHEDULED 2026-12-04T10:00 0/1h
        2026-12-06T09:00 a SCHEDULED 2026-12-06T10:00 0/1h
        """;
    String rule = rule("sched:any", "\"1h\"", "09:00");

    assertEquals(expected, lines(between(rule, text, "2026-12-02T00:00", "2026-12-07T00:00")));
    assertEquals(
        expected,
        lines(
            between(
                rule + "[agenda.habit]\nshow_all_today = true\n",
                text,
                "2026-12-02T00:00",
                "2026-12-07T00:00")));
  }

  // --- When a date is due ------------------------------------------------------

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "<2026-12-02 Wed 10:00> | 12-01T10:00 1d, 12-02T09:00 1h",
        "<2026-12-02 Wed 10:00-11:30> | 12-01T10:00 1d, 12-02T09:00 1h",
        // Hours are for dates with a time.
        "<2026-12-02 Wed> | 12-01T09:00 1d, 12-02T09:00 none",
        // The night that follows the date.
        "<2026-12-02 Wed 25:30> | 12-02T01:30 1d, 12-03T00:30 1h",
        // A range is announced for its first day.
        "<2026-12-02 Wed>--<2026-12-04 Fri> | 12-01T09:00 1d, 12-02T09:00 none",
        "<2026-12-02 Wed 10:00>--<2026-12-04 Fri 12:00> | 12-01T10:00 1d, 12-02T09:00 1h",
        "<2026-12-02 Wed 10:00>--<2026-12-02 Wed 12:00> | 12-01T10:00 1d, 12-02T09:00 1h",
        "[2026-12-02 Wed 10:00] | ''",
        "<%%(diary-float t 4 2)> | 12-09T09:00 1d, 12-10T09:00 none",
        // The first Wednesday is the day itself.
        "<%%(diary-float t 3 1)> | 12-01T09:00 1d, 12-02T09:00 none",
        "<%%(diary-float t 4 2) 10:00> | 12-09T10:00 1d, 12-10T09:00 1h",
        "<%%(diary-float t 4 2) 10:00-11:30> | 12-09T10:00 1d, 12-10T09:00 1h",
        "at 14:00 <%%(diary-float t 4 2)> | 12-09T14:00 1d, 12-10T13:00 1h",
        // Only Emacs can read it.
        "<%%(my-days) 10:00> | ''",
        // The agenda reads the time of the headline.
        "at 14:00 <2026-12-02 Wed> | 12-01T14:00 1d, 12-02T13:00 1h",
      })
  void theDueTimeComesFromTheTimestamp(String stamp, String expected) {
    ReminderSchedule schedule = december(ANY, "* a " + stamp + "\n");

    assertEquals(
        expected,
        schedule.reminders().stream()
            .map(reminder ->
                reminder.due().toString().substring(5)
                    + " "
                    + reminder.id().lead().map(ReminderPlannerTest::text).orElse("none"))
            .collect(Collectors.joining(", ")));
  }

  /** As for {@code org-agenda-to-appt}, a line of the diary is not announced, nor is a holiday. */
  @Test
  void computedDatesAreAnnouncedOnTheirDays() {
    String text =
        """
        * TODO s
        SCHEDULED: <%%(diary-float t 4 2) 10:00>
        * TODO d
        DEADLINE: <%%(diary-date 12 '(8 20) t)>
        * l
        %%(diary-float t 4 2) 11:00 Line
        * DONE x
        SCHEDULED: <%%(diary-float t 4 2) 10:00>
        """;

    assertEquals(
        """
        2026-12-07T09:00 d DEADLINE 2026-12-08T00:00 0/1d
        2026-12-08T09:00 d DEADLINE 2026-12-08T00:00 0/none
        2026-12-09T10:00 s SCHEDULED 2026-12-10T10:00 0/1d
        2026-12-10T09:00 s SCHEDULED 2026-12-10T10:00 0/1h
        2026-12-19T09:00 d DEADLINE 2026-12-20T00:00 0/1d
        2026-12-20T09:00 d DEADLINE 2026-12-20T00:00 0/none
        """,
        lines(
            december(
                rule("date:any and not done", "\"1d\", \"1h\"", "09:00")
                    + "[[agenda.holiday]]\nname = \"Saint Nicholas\"\ndate = \"12-06\"\n",
                text)));
  }

  /** Nor does the key change the dates that are announced, as it does the days of a range. */
  @Test
  void anInactiveDateIsNeverAnnounced() {
    String rule = rule("date:any or inactive:any", "\"1h\"", "09:00");
    String text =
        "* a [2026-12-08 Tue 10:00]\n<2026-12-09 Wed 10:00>\n"
            + "* b\n[2026-12-10 Thu] <2026-12-09 Wed>--<2026-12-11 Fri>\n";
    String off = lines(between(rule, text, "2026-12-01T00:00", "2027-01-01T00:00"));

    assertTrue(off.startsWith("2026-12-09T09:00 "), off);
    assertEquals(
        off,
        lines(
            between(
                "agenda.inactive_timestamps = true\n" + rule,
                text,
                "2026-12-01T00:00",
                "2027-01-01T00:00")));
  }

  @Test
  void everyUnitOfLeadTimeIsSubtracted() {
    assertEquals(
        """
        2026-11-24T10:00 a TIMESTAMP 2026-12-08T10:00 0/2w
        2026-12-05T10:00 a TIMESTAMP 2026-12-08T10:00 0/3d
        2026-12-08T05:00 a TIMESTAMP 2026-12-08T10:00 0/5h
        2026-12-08T09:45 a TIMESTAMP 2026-12-08T10:00 0/15min
        """,
        lines(
            between(
                rule("date:any", "\"15min\", \"5h\", \"3d\", \"2w\"", "09:00"),
                "* a\n<2026-12-08 Tue 10:00>\n",
                "2026-11-01T00:00",
                "2027-01-01T00:00")));
  }

  @Test
  void aDateWithoutTimeHasTheLeadTimesOfWholeDays() {
    String rule = rule("dead:any", "\"3d\", \"1d\", \"2h\"", "08:30");

    ReminderSchedule wholeDay = december(rule, "* a\nDEADLINE: <2026-12-10 Thu>\n");
    assertEquals(
        """
        2026-12-07T08:30 a DEADLINE 2026-12-10T00:00 0/3d
        2026-12-09T08:30 a DEADLINE 2026-12-10T00:00 0/1d
        2026-12-10T08:30 a DEADLINE 2026-12-10T00:00 0/none
        """,
        lines(wholeDay));
    assertEquals(3, ids(wholeDay).size());
    assertEquals(
        """
        2026-12-07T10:00 a DEADLINE 2026-12-10T10:00 0/3d
        2026-12-09T10:00 a DEADLINE 2026-12-10T10:00 0/1d
        2026-12-10T08:00 a DEADLINE 2026-12-10T10:00 0/2h
        """,
        lines(december(rule, "* a\nDEADLINE: <2026-12-10 Thu 10:00>\n")));
  }

  @Test
  void equalLeadTimesOfWholeDaysGiveOneReminder() {
    assertEquals(
        """
        2026-12-03T09:00 a TIMESTAMP 2026-12-10T00:00 0/1w
        2026-12-10T09:00 a TIMESTAMP 2026-12-10T00:00 0/none
        """,
        lines(
            december(
                rule("date:any", "\"24h\", \"1w\", \"7d\"", "09:00"), "* a <2026-12-10 Thu>\n")));
  }

  /** The first repeat is after the interval, and its lead time is in it. */
  @Test
  void aRepeatHasTheLeadTimesOfWholeDays() {
    assertEquals(
        """
        2026-12-07T09:00 a SCHEDULED 2026-12-09T00:00 0/2d
        2026-12-09T09:00 a SCHEDULED 2026-12-09T00:00 0/none
        2026-12-14T09:00 a SCHEDULED 2026-12-16T00:00 0/2d
        """,
        lines(
            between(
                rule("date:any", "\"2d\"", "09:00"),
                "* a\nSCHEDULED: <2026-11-04 Wed +1w>\n",
                "2026-12-03T00:00",
                "2026-12-15T00:00")));
  }

  /** A day is a day of the calendar, even if it lasts 23 or 25 hours. */
  @ParameterizedTest
  @CsvSource({
    "2026-03-29 Sun, 2026-03-28T02:30, 2026-03-29T02:30",
    "2026-03-30 Mon, 2026-03-29T02:30, 2026-03-30T02:30",
    "2026-10-25 Sun, 2026-10-24T02:30, 2026-10-25T02:30",
    "2026-10-26 Mon, 2026-10-25T02:30, 2026-10-26T02:30"
  })
  void aChangeOfTheClockDoesNotMoveAReminder(String day, String before, String itself) {
    String rule = rule("date:any", "\"1d\"", "02:30");
    List<FileOutline> files = List.of(outline("a.org", rule, "* a <" + day + ">\n"));
    LocalDate date = day(day.substring(0, 10));

    List<Reminder> missed =
        planner(Files.preferences(rule), files)
            .missed(
                files,
                Optional.of(date.minusDays(2).atStartOfDay(PARIS).toInstant()),
                date.plusDays(1).atStartOfDay(PARIS).toInstant(),
                PARIS)
            .reminders();

    assertEquals(
        List.of(itself, before),
        missed.stream().map(reminder -> reminder.due().toString()).toList());
  }

  @Test
  void aRuleWithoutLeadTimeAnnouncesTheTimeItself() {
    assertEquals(
        """
        2026-12-02T08:15 b DEADLINE 2026-12-02T00:00 0/none
        2026-12-02T10:00 a SCHEDULED 2026-12-02T10:00 0/none
        """,
        lines(
            december(
                rule("date:any", "", "08:15"),
                "* a\nSCHEDULED: <2026-12-02 Wed 10:00>\n* b\nDEADLINE: <2026-12-02 Wed>\n")));
  }

  @Test
  void theIntervalHasItsStartAndNotItsEnd() {
    String text = "* a <2026-12-02 Wed 10:00>\n* b <2026-12-02 Wed>\n";
    String rule = rule("date:any", "\"1h\"", "09:00");

    assertEquals(2, count(between(rule, text, "2026-12-02T09:00", "2026-12-02T09:01")));
    assertEquals(0, count(between(rule, text, "2026-12-02T08:00", "2026-12-02T09:00")));
    assertEquals(0, count(between(rule, text, "2026-12-02T09:01", "2026-12-03T00:00")));
    assertEquals(0, count(between(rule, text, "2026-12-02T09:00", "2026-12-02T09:00")));
    assertEquals(0, count(between(rule, text, "2026-12-03T09:00", "2026-12-01T09:00")));
  }

  // --- Which dates ---------------------------------------------------------------

  @Test
  void repeatsAreAnnouncedAsTheAgendaListsThem() {
    assertEquals(
        """
        2026-12-02T09:00 a SCHEDULED 2026-12-02T10:00 0/1h
        2026-12-03T09:00 b DEADLINE 2026-12-03T00:00 0/none
        2026-12-09T09:00 a SCHEDULED 2026-12-09T10:00 0/1h
        """,
        lines(
            between(
                rule("date:any", "\"1h\"", "09:00"),
                "* a\nSCHEDULED: <2026-11-04 Wed 10:00 +1w>\n"
                    + "* b\nDEADLINE: <2026-10-03 Sat .+1m>\n",
                "2026-12-02T00:00",
                "2026-12-10T00:00")));
  }

  @Test
  void aDoneEntryFollowsTheSettingsOfTheAgenda() {
    String text =
        "* DONE a <2026-12-02 Wed>\n"
            + "SCHEDULED: <2026-12-03 Thu +1d> DEADLINE: <2026-12-04 Fri>\n"
            + "* DONE COMMENT hidden <2026-12-02 Wed>\n"
            + "* late\nSCHEDULED: <2026-12-02 Wed -2d>\n";

    assertEquals(3, count(december(rule("date:any", "", "09:00"), text)));
    assertEquals(
        0,
        count(
            december(
                "[agenda]\nskip_scheduled_if_done = true\nskip_deadline_if_done = true\n"
                    + "skip_timestamp_if_done = true\n"
                    + ANY,
                text)));
  }

  @Test
  void theQueryChoosesTheEntries() {
    assertEquals(
        "2026-12-02T09:00 b TIMESTAMP 2026-12-02T00:00 0/none\n",
        lines(
            december(
                rule("tag:x and not done", "", "09:00"),
                "* a <2026-12-02 Wed>\n* b <2026-12-02 Wed> :x:\n"
                    + "* DONE c <2026-12-02 Wed> :x:\n")));
  }

  /** Whatever the interval, today is the day on which the reminder is due. */
  @Test
  void todayIsTheDayOfTheReminder() {
    String text = "* a\nSCHEDULED: <2026-12-02 Wed 10:00>\n* b\nSCHEDULED: <2026-12-03 Thu>\n";

    assertEquals(
        """
        2026-12-02T09:00 a SCHEDULED 2026-12-02T10:00 0/1h
        2026-12-03T09:00 b SCHEDULED 2026-12-03T00:00 0/none
        """,
        lines(december(rule("sched:today", "\"1d\", \"1h\"", "09:00"), text)));
    assertEquals(
        """
        2026-12-01T10:00 a SCHEDULED 2026-12-02T10:00 0/1d
        2026-12-02T09:00 b SCHEDULED 2026-12-03T00:00 0/1d
        """,
        lines(december(rule("sched:tomorrow", "\"1d\", \"1h\"", "09:00"), text)));
  }

  // --- Once --------------------------------------------------------------------

  @Test
  void theFirstRuleAndItsFirstLeadTimeAreNamed() {
    String rules =
        rule("tag:x", "\"24h\", \"1d\"", "09:00") + rule("date:any", "\"1d\", \"2h\"", "09:00");

    assertEquals(
        """
        2026-12-01T10:00 a TIMESTAMP 2026-12-02T10:00 0/24h
        2026-12-01T10:00 b TIMESTAMP 2026-12-02T10:00 1/1d
        2026-12-02T08:00 a TIMESTAMP 2026-12-02T10:00 1/2h
        2026-12-02T08:00 b TIMESTAMP 2026-12-02T10:00 1/2h
        """,
        lines(
            december(
                rules,
                "* a <2026-12-02 Wed 10:00> :x:\n<2026-12-02 Wed 10:00>\n"
                    + "* b <2026-12-02 Wed 10:00>\n")));
  }

  @Test
  void theKindsOfDatesStayApart() {
    assertEquals(
        """
        2026-12-02T09:00 a SCHEDULED 2026-12-02T00:00 0/none
        2026-12-02T09:00 a DEADLINE 2026-12-02T00:00 0/none
        """,
        lines(
            december(
                rule("date:any", "", "09:00"),
                "* a\nDEADLINE: <2026-12-02 Wed> SCHEDULED: <2026-12-02 Wed>\n")));
  }

  @Test
  void aWrongQueryIsReportedAndTheOtherRulesApply() {
    ReminderSchedule schedule =
        december(
            rule("sched:", "", "09:00") + rule("date:any", "", "09:00"), "* a <2026-12-02 Wed>\n");

    assertEquals("2026-12-02T09:00 a TIMESTAMP 2026-12-02T00:00 1/none\n", lines(schedule));
    assertEquals(1, schedule.problems().size());
    assertEquals(0, schedule.problems().getFirst().rule());
    assertEquals(QueryError.Kind.MISSING_VALUE, schedule.problems().getFirst().error().kind());
  }

  @Test
  void withoutRuleThereIsNoReminder() {
    assertEquals(new ReminderSchedule(List.of(), List.of()), december("", "* a <2026-12-02>\n"));
  }

  // --- What a rule announces ------------------------------------------------------

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "whole_days = true | s SCHEDULED, d DEADLINE, t TIMESTAMP, h TIMESTAMP",
        "whole_days = false | h TIMESTAMP",
        "dates = ['scheduled'] | s SCHEDULED",
        "dates = ['deadline'] | d DEADLINE",
        "dates = ['timestamp'] | t TIMESTAMP, h TIMESTAMP",
        "dates = [] | ``",
      })
  void aRuleAnnouncesTheDatesThatItNames(String line, String expected) {
    String text =
        """
        * TODO s
        SCHEDULED: <2026-12-02 Wed>
        * TODO d
        DEADLINE: <2026-12-03 Thu>
        * t <2026-12-04 Fri>
        * h <2026-12-05 Sat 10:00>
        """;

    assertEquals(
        expected,
        december(rule("date:any", "", "09:00") + line + "\n", text).reminders().stream()
            .map(reminder ->
                reminder.entry().title().substring(0, 1) + " " + reminder.id().kind().name())
            .collect(Collectors.joining(", ")));
  }

  // --- What was missed -----------------------------------------------------------

  private static final String DAILY = "* a\n<2026-01-01 Thu +1d>\n* b\n<2026-01-01 Thu +1d>\n";

  @Test
  void whatFellDueWhileClosedIsListedTheLatestFirst() {
    assertEquals(
        """
        2026-12-02T09:00 a TIMESTAMP 2026-12-02T00:00 0/none
        2026-12-02T09:00 b TIMESTAMP 2026-12-02T00:00 0/none
        2026-12-01T09:00 a TIMESTAMP 2026-12-01T00:00 0/none
        2026-12-01T09:00 b TIMESTAMP 2026-12-01T00:00 0/none
        """,
        lines(missed(Optional.of("2026-12-01T08:00:00Z"), "2026-12-02T09:00:00Z")));
    // Nine o'clock in Paris is not over yet.
    assertEquals(0, count(missed(Optional.of("2026-12-01T08:01:00Z"), "2026-12-02T08:00:00Z")));
  }

  @Test
  void aLongAbsenceGivesAWeek() {
    ReminderSchedule week = missed(Optional.of("2025-12-02T12:00:00Z"), "2026-12-02T12:00:00Z");

    assertEquals(2 * NotificationPreferences.DEFAULTS.missedDays(), count(week));
    assertEquals(LocalDateTime.parse("2026-11-26T09:00"), week.reminders().getLast().due());
  }

  @Test
  void nothingIsMissedAtTheFirstStartOrWhenTheClockGoesBack() {
    assertEquals(0, count(missed(Optional.empty(), "2026-12-02T12:00:00Z")));
    assertEquals(0, count(missed(Optional.of("2026-12-05T12:00:00Z"), "2026-12-02T12:00:00Z")));
    // An hour that exists twice.
    assertEquals(0, count(missed(Optional.of("2026-10-25T00:50:00Z"), "2026-10-25T01:10:00Z")));
  }

  @ParameterizedTest
  @CsvSource({"0, 0", "1, 2", "2, 4", "30, 60"})
  void theDaysThatAreLookedAtAreThoseOfThePreferences(int days, int expected) {
    assertEquals(
        expected,
        count(
            missed(
                Optional.of("2025-12-02T12:00:00Z"),
                "2026-12-02T12:00:00Z",
                "[notifications]\nmissed_days = " + days + "\n")));
  }

  private static ReminderSchedule missed(Optional<String> lastSeen, String now) {
    return missed(lastSeen, now, "");
  }

  private static ReminderSchedule missed(Optional<String> lastSeen, String now, String more) {
    String rule = rule("date:any", "", "09:00") + more;
    Preferences preferences = Files.preferences(rule);
    List<FileOutline> files = List.of(outline("a.org", rule, DAILY));
    return planner(preferences, files)
        .missed(files, lastSeen.map(Instant::parse), Instant.parse(now), PARIS);
  }

  // --- Identity ------------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {"", ":PROPERTIES:\n:ID: 7b7f\n:END:\n"})
  void aRescheduledEntryMovesItsReminder(String drawer) {
    String rule = rule("date:any", "\"1h\"", "09:00");
    String other = "* other\nSCHEDULED: <2026-12-02 Wed 10:00>\n";
    ReminderSchedule before =
        december(rule, "* a\nSCHEDULED: <2026-12-02 Wed 10:00>\n" + drawer + other);
    ReminderSchedule after =
        december(rule, "* a\nSCHEDULED: <2026-12-03 Thu 11:00>\n" + drawer + other);

    ReminderId old = before.reminders().getFirst().id();
    ReminderId moved = after.reminders().getLast().id();
    assertEquals("2026-12-02T09:00", before.reminders().getFirst().due().toString());
    assertEquals("2026-12-03T10:00", after.reminders().getLast().due().toString());
    assertFalse(ids(after).contains(old));
    assertFalse(ids(before).contains(moved));
    assertEquals(old.entry(), moved.entry());
    // The other entry did not move.
    assertEquals(before.reminders().getLast().id(), after.reminders().getFirst().id());
  }

  @Test
  void anotherChangeOfAnEntryKeepsItsReminder() {
    assertEquals(
        ids(december(ANY, "* TODO a [0/1]\nSCHEDULED: <2026-12-02 Wed 10:00>\n- [ ] b\n")),
        ids(
            december(
                ANY,
                "* new\n* TODO [#A] a [1/1] :x:\nSCHEDULED: <2026-12-02 Wed 10:00>\n- [X] b\n")));
  }

  private static Set<ReminderId> ids(ReminderSchedule schedule) {
    return schedule.reminders().stream().map(Reminder::id).collect(Collectors.toSet());
  }

  // --- Descriptions --------------------------------------------------------------

  @Test
  void theDescriptionsHaveNoContent() {
    String text =
        "* MARKER one <2026-12-02 Wed 10:00> :MARKER:\n:PROPERTIES:\n:ID: MARKER\n:END:\nMARKER\n"
            + "* MARKER two\nDEADLINE: <2026-12-02 Wed>\n";
    String rules = rule("MARKER", "\"2h\"", "09:00") + rule("MARKER:x", "", "09:00");
    Preferences preferences = Files.preferences(rules);
    List<FileOutline> files = List.of(outline("a.org", rules, text));
    ReminderPlanner planner = planner(preferences, files);
    ReminderSchedule schedule =
        planner.between(files, time("2026-12-01T00:00"), time("2027-01-01T00:00"));

    assertEquals("ReminderPlanner[rules=1, problems=1]", planner.toString());
    assertEquals("ReminderSchedule[reminders=2, problems=1]", schedule.toString());
    assertEquals(
        "Reminder[due=2026-12-02T08:00, id=ReminderId[kind=TIMESTAMP,"
            + " occurrence=2026-12-02T10:00, wholeDay=false, rule=0, lead=2h]]",
        schedule.reminders().getFirst().toString());
    assertFalse((schedule.reminders() + " " + schedule.problems()).contains("MARKER"));
  }

  // --- Random entries --------------------------------------------------------------

  private static final List<String> QUERIES =
      List.of(
          "date:any",
          "sched:any or dead:any",
          "not done",
          "sched:today",
          "dead:<=+3d",
          "date:this-week",
          "tag:x or sched:tomorrow",
          "date:2026-12");
  private static final List<String> LEADS =
      List.of("1d", "24h", "1h", "90min", "3d", "1w", "36h", "5min");

  @Test
  void theScheduleIsWhatTheAgendaGivesAndHasNoSeam() {
    int found = 0;
    int entries = 0;
    for (long seed = 0; seed < 300; seed++) {
      Random random = new Random(seed);
      String rules = randomRules(random);
      Preferences preferences = Files.preferences(rules);
      List<FileOutline> files =
          List.of(
              outline("a.org", rules, randomText(random)),
              outline("b.org", rules, randomText(random)));
      ReminderPlanner planner = planner(preferences, files);
      LocalDateTime from = time("2026-11-25T00:00").plusMinutes(random.nextInt(14 * 24 * 60));
      LocalDateTime to = from.plusMinutes(1 + random.nextInt(20 * 24 * 60));
      List<Reminder> all = planner.between(files, from, to).reminders();
      String message = "seed " + seed;

      // Today is long before, so every repeat is listed.
      Set<String> agenda = new TreeSet<>();
      for (AgendaItem item :
          WorkspaceAgenda.of(files, preferences.agenda())
              .items(files, day("2026-11-10"), day("2027-02-10"), day("2026-10-01"))) {
        agenda.add(occurrence(item));
      }
      for (int i = 0; i < all.size(); i++) {
        Reminder reminder = all.get(i);
        assertTrue(!reminder.due().isBefore(from) && reminder.due().isBefore(to), message);
        assertTrue(i == 0 || !reminder.due().isBefore(all.get(i - 1).due()), message);
        assertFalse(reminder.due().isAfter(reminder.id().occurrence().plusDays(1)), message);
        assertTrue(agenda.contains(occurrence(reminder)), message);
      }
      assertEquals(all.size(), all.stream().map(Reminder::id).distinct().count(), message);

      // The seam is often at the very minute of a reminder.
      LocalDateTime seam =
          all.isEmpty() || random.nextInt(4) == 0
              ? from.plusMinutes(random.nextInt(24 * 60))
              : all.get(random.nextInt(all.size())).due();
      seam = seam.isAfter(to) ? to : seam;
      List<Reminder> parts = new ArrayList<>(planner.between(files, from, seam).reminders());
      parts.addAll(planner.between(files, seam, to).reminders());
      assertEquals(all, parts, message);
      found += all.size();
      entries += files.stream().mapToInt(file -> file.entries().size()).sum();
    }
    assertTrue(found > entries, "the random files have too few reminders: " + found);
  }

  /** The other direction: with a rule for every entry, no date of the agenda is forgotten. */
  @Test
  void everyDateOfTheAgendaHasItsReminder() {
    String rule = rule("todo:any or todo:none", "", "09:00");
    Preferences preferences = Files.preferences(rule);
    for (long seed = 0; seed < 100; seed++) {
      List<FileOutline> files = List.of(outline("a.org", rule, randomText(new Random(seed))));
      Set<String> expected = new TreeSet<>();
      for (AgendaItem item :
          WorkspaceAgenda.of(files, preferences.agenda())
              .items(files, day("2026-11-30"), day("2026-12-31"), day("2026-10-01"))) {
        boolean announced =
            switch (item.kind()) {
              case SCHEDULED, DEADLINE, TIMESTAMP -> true;
              case RANGE -> item.part().map(part -> part.day() == 1).orElse(true);
              default -> false;
            };
        String occurrence = occurrence(item);
        String day = occurrence.split(" ")[2];
        if (announced && day.compareTo("2026-12-01") >= 0 && day.compareTo("2027-01-01") < 0) {
          expected.add(occurrence);
        }
      }

      Set<String> found = new TreeSet<>();
      planner(preferences, files)
          .between(files, time("2026-12-01T00:00"), time("2027-01-01T00:00"))
          .reminders()
          .forEach(reminder -> found.add(occurrence(reminder)));

      assertEquals(expected, found, "seed " + seed);
    }
  }

  private static String occurrence(AgendaItem item) {
    LocalDateTime midnight = item.day().orElseThrow().atStartOfDay();
    String kind = item.kind() == AgendaItem.Kind.RANGE ? "TIMESTAMP" : item.kind().name();
    return item.entry().title().split(" ")[0]
        + " "
        + kind
        + " "
        + item.time()
            .map(time -> midnight.plusMinutes(time.start().toMinutes()) + " timed")
            .orElse(midnight + " whole");
  }

  private static String occurrence(Reminder reminder) {
    return reminder.entry().title().split(" ")[0]
        + " "
        + reminder.id().kind()
        + " "
        + reminder.id().occurrence()
        + (reminder.id().wholeDay() ? " whole" : " timed");
  }

  private static String randomRules(Random random) {
    StringBuilder rules = new StringBuilder();
    for (int i = 1 + random.nextInt(3); i > 0; i--) {
      String leads =
          random
              .ints(random.nextInt(4), 0, LEADS.size())
              .mapToObj(lead -> '"' + LEADS.get(lead) + '"')
              .collect(Collectors.joining(", "));
      rules.append(
          rule(
              QUERIES.get(random.nextInt(QUERIES.size())),
              leads,
              List.of("09:00", "00:00", "23:59").get(random.nextInt(3))));
    }
    if (random.nextInt(4) == 0) {
      rules.insert(0, "[agenda]\nskip_deadline_if_done = true\n");
    }
    return rules.toString();
  }

  private static String randomText(Random random) {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < 12; i++) {
      text.append("* ")
          .append(List.of("", "TODO ", "DONE ", "COMMENT ").get(random.nextInt(4)))
          .append("e" + random.nextInt(1_000_000))
          .append(random.nextInt(3) == 0 ? " :x:\n" : "\n");
      if (random.nextInt(2) == 0) {
        text.append("SCHEDULED: ").append(stamp(random, true)).append('\n');
      } else if (random.nextInt(2) == 0) {
        text.append("DEADLINE: ").append(stamp(random, true)).append('\n');
      }
      for (int j = random.nextInt(3); j > 0; j--) {
        text.append(stamp(random, false));
        text.append(random.nextInt(4) == 0 ? "--" + stamp(random, false) + "\n" : "\n");
      }
    }
    return text.toString();
  }

  private static String stamp(Random random, boolean planned) {
    LocalDate day = day("2026-11-20").plusDays(random.nextInt(35));
    return "<"
        + day
        + " "
        + List.of("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").get(day.getDayOfWeek().ordinal())
        + List.of("", "", " 00:00", " 09:00", " 10:30-12:00", " 23:59", " 26:15")
            .get(random.nextInt(7))
        + List.of("", "", "", " +1d", " ++1w", " .+3d", " +1m", " +36h").get(random.nextInt(8))
        + (planned && random.nextInt(5) == 0 ? " -2d" : "")
        + ">";
  }

  // --- Helpers -------------------------------------------------------------------

  private static String rule(String query, String before, String allDayAt) {
    return "[[reminder]]\nquery = \""
        + query
        + "\"\nbefore = ["
        + before
        + "]\nall_day_at = \""
        + allDayAt
        + "\"\n";
  }

  private static ReminderSchedule december(String preferences, String text) {
    return between(preferences, text, "2026-12-01T00:00", "2027-01-01T00:00");
  }

  private static ReminderSchedule between(String preferences, String text, String from, String to) {
    List<FileOutline> files = List.of(outline("a.org", preferences, text));
    return planner(Files.preferences(preferences), files).between(files, time(from), time(to));
  }

  private static ReminderPlanner planner(Preferences preferences, List<FileOutline> files) {
    return new ReminderPlanner(preferences, WorkspaceAgenda.of(files, preferences.agenda()));
  }

  private static FileOutline outline(String path, String preferences, String text) {
    return FileOutline.of(Files.file(path, preferences, text));
  }

  private static LocalDateTime time(String text) {
    return LocalDateTime.parse(text);
  }

  private static LocalDate day(String text) {
    return LocalDate.parse(text);
  }

  private static int count(ReminderSchedule schedule) {
    return schedule.reminders().size();
  }

  private static String text(LeadTime lead) {
    return lead.amount() + lead.unit().word();
  }

  private static String lines(ReminderSchedule schedule) {
    return schedule.reminders().stream()
        .map(reminder ->
            String.join(
                    " ",
                    reminder.due().toString(),
                    reminder.entry().title().substring(0, 1),
                    reminder.id().kind().name(),
                    reminder.id().occurrence().toString(),
                    reminder.id().rule()
                        + "/"
                        + reminder.id().lead().map(ReminderPlannerTest::text).orElse("none"))
                + "\n")
        .collect(Collectors.joining());
  }

  // --- The choices of the agenda ------------------------------------------------

  /** What a list leaves out until its day, or shows once, is announced all the same. */
  @Test
  void theDatesThatTheListsLeaveOutAreAnnounced() {
    String text =
        "* TODO a\nSCHEDULED: <2026-11-04 Wed 10:00 +1w> DEADLINE: <2026-12-09 Wed 10:00>\n"
            + "* b\n<2026-12-01 Tue 10:00 +1d>\n";
    String expected = lines(december(ANY, text));

    assertTrue(expected.lines().count() > 60, expected);
    for (String key :
        List.of(
            "future_repeats = false",
            "future_repeats = \"next\"",
            "skip_scheduled_if_deadline_is_shown = true",
            "skip_scheduled_if_deadline_is_shown = \"not-today\"",
            "skip_deadline_warning_if_scheduled = true",
            "deadline_past_days = 0",
            "untimed_last = false")) {
      assertEquals(expected, lines(december(ANY + "[agenda]\n" + key + "\n", text)), key);
    }
  }

  @Test
  void aTimeOfTheTitleAndALateRepeatFollowTheAgenda() {
    String none = "[agenda]\ntime_in_headline = false\n";
    assertEquals(
        """
        2026-12-02T09:00 a TIMESTAMP 2026-12-03T00:00 0/1d
        2026-12-03T09:00 a TIMESTAMP 2026-12-03T00:00 0/none
        """,
        lines(december(ANY + none, "* a 14:00\n<2026-12-03 Thu>\n")));
    assertEquals(
        """
        2026-12-02T09:00 a SCHEDULED 2026-12-02T10:00 0/1h
        2026-12-09T09:00 a SCHEDULED 2026-12-09T10:00 0/1h
        """,
        lines(
            december(
                rule("date:any", "\"1h\"", "09:00") + "[agenda]\nscheduled_past_days = 7\n",
                "* TODO a\nSCHEDULED: <2026-12-02 Wed 10:00 +1w>\n")));
  }
}
