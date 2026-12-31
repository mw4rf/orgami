package orgami.engine.agenda;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.index.FileOutline;
import orgami.engine.oracle.AgendaDump;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.LogRecordKind;
import orgami.orgcore.timestamp.ClockTime;

/** What the dumps of Emacs do not show: several files, periods, the form of the result. */
class AgendaTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 14);

  @Test
  void everyDayOfThePeriodIsThere() {
    Agenda agenda = agenda(new AgendaPeriod(TODAY, 3), "* A\n<2024-02-15 Thu>\n");

    assertEquals(
        List.of(TODAY, TODAY.plusDays(1), TODAY.plusDays(2)),
        agenda.days().stream().map(AgendaDay::date).toList());
    assertEquals(
        List.of(0, 1, 0), agenda.days().stream().map(day -> day.occurrences().size()).toList());
  }

  @Test
  void equalOccurrencesKeepTheOrderOfTheFiles() {
    Agenda agenda =
        agenda(
            new AgendaPeriod(TODAY, 1),
            "* A\n<2024-02-14 Wed>\n* B\n<2024-02-14 Wed 10:00>\n",
            "* TODO C\nDEADLINE: <2024-02-14 Wed>\n* D\n<2024-02-14 Wed 09:00>\n");

    assertEquals(
        List.of("D", "B", "A", "C"),
        agenda.days().getFirst().occurrences().stream()
            .map(occurrence -> occurrence.entry().title())
            .toList());
  }

  @Test
  void anOccurrenceNamesItsPlace() {
    String text = "* A\n* B at 9:15\nx <2024-02-14 Wed>\n";
    Occurrence found =
        agenda(new AgendaPeriod(TODAY, 1), text).days().getFirst().occurrences().getFirst();

    assertEquals("0.org", found.path().toString());
    assertEquals(1, found.line());
    assertEquals("<2024-02-14 Wed>", text.substring(found.span().start(), found.span().end()));
    assertEquals(new ClockTime(9, 15), found.time().orElseThrow().start());
    assertFalse(found.isRepeat());
    assertFalse(found.toString().contains("at 9:15"));
  }

  @Test
  void theOrderCanBeRestored() {
    AgendaDump dump = AgendaDump.read("sorting.org.agenda");
    for (AgendaDay day : AgendaDumpTest.agenda(dump).days()) {
      List<Occurrence> sorted = new ArrayList<>(day.occurrences());
      sorted.sort(Occurrence.emacsOrder(true));
      assertEquals(day.occurrences(), sorted);
      Collections.reverse(sorted);
      sorted.sort(Occurrence.emacsOrder(true));
      assertEquals(
          day.occurrences().stream().map(Occurrence::urgency).toList(),
          sorted.stream().map(Occurrence::urgency).toList());
    }
  }

  /** A day does not depend on the period in which it is asked for. */
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AgendaDump#all")
  void aPeriodIsTheSumOfItsDays(AgendaDump dump) {
    List<AgendaFile> files =
        List.of(AgendaFile.of(FileOutline.of(dump.file()), dump.agendaPreferences()));
    AgendaPreferences preferences =
        dump.agendaPreferences().withLogMode(EnumSet.allOf(LogRecordKind.class));
    AgendaPeriod period = new AgendaPeriod(dump.first(), dump.length());
    List<AgendaDay> days = new ArrayList<>();
    for (int i = 0; i < period.days(); i++) {
      AgendaPeriod day = new AgendaPeriod(period.first().plusDays(i), 1);
      days.addAll(Agenda.of(files, day, dump.today(), preferences).days());
    }

    assertEquals(Agenda.of(files, period, dump.today(), preferences).days(), days);
  }

  /**
   * Whether the parser takes a planning keyword in lower case for one or not (V-07), the agenda of
   * Emacs does not list it, neither as planned nor as a timestamp.
   */
  @Test
  void aPlanningKeywordInLowerCaseIsNotListed() {
    Agenda agenda = agenda(new AgendaPeriod(TODAY, 1), "* TODO A\nscheduled: <2024-02-14 Wed>\n");

    assertEquals(List.of(), agenda.days().getFirst().occurrences());
  }

  /** Files are written by hand and by other programs: whatever they hold, there is an agenda. */
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AgendaDump#all")
  void anyTextHasAnAgenda(AgendaDump dump) {
    String original = dump.file().document().source().text();
    String alphabet = "<>[]-+%(&:0123456789 dwmyh/\n\r|=*\"";
    Random random = new Random(20_240_214);
    for (int run = 0; run < 40; run++) {
      StringBuilder text = new StringBuilder(original);
      for (int edit = 0; edit < 40 && !text.isEmpty(); edit++) {
        int at = random.nextInt(text.length());
        int end = Math.min(text.length(), at + random.nextInt(3));
        String added = String.valueOf(alphabet.charAt(random.nextInt(alphabet.length())));
        text.replace(at, end, random.nextBoolean() ? added : "");
      }
      List<AgendaFile> files =
          List.of(
              AgendaFile.of(
                  FileOutline.of(Files.file("x.org", "", text.toString())),
                  AgendaPreferences.DEFAULTS));
      Agenda agenda =
          Agenda.of(
              files,
              new AgendaPeriod(dump.first(), dump.length()),
              dump.today(),
              AgendaPreferences.DEFAULTS.withLogMode(EnumSet.allOf(LogRecordKind.class)));
      assertEquals(dump.length(), agenda.days().size());
    }
  }

  @Test
  void anExpressionWithoutItsBracketIsNone() {
    Agenda agenda =
        agenda(new AgendaPeriod(TODAY, 1), "* A\n:PROPERTIES:\n:When: <%%(diary-date\n:END:\n");

    assertEquals(List.of(), agenda.unevaluated());
  }

  @Test
  void theResultCannotBeChanged() {
    Agenda agenda = agenda(new AgendaPeriod(TODAY, 1), "* A\n<2024-02-14 Wed>\n");

    assertThrows(UnsupportedOperationException.class, () -> agenda.days().clear());
    assertThrows(
        UnsupportedOperationException.class, () -> agenda.days().getFirst().occurrences().clear());
  }

  @Test
  void aPeriodHasADay() {
    assertEquals(new AgendaPeriod(TODAY, 1), AgendaPeriod.between(TODAY, TODAY));
    assertEquals(TODAY.plusDays(6), new AgendaPeriod(TODAY, 7).last());
    assertThrows(IllegalArgumentException.class, () -> new AgendaPeriod(TODAY, 0));
  }

  @Test
  void theEndOfATimeMayBeBeforeItsStart() {
    Agenda agenda = agenda(new AgendaPeriod(TODAY, 1), "* A\n<2024-02-14 Wed 22:00-01:00>\n");

    TimeOfDay time = agenda.days().getFirst().occurrences().getFirst().time().orElseThrow();
    assertEquals(-1260, time.minutes().orElseThrow());
    assertTrue(time.end().isPresent());
  }

  /** Today is Wednesday the 14th: a week after the 7th, not after the 6th. */
  @ParameterizedTest
  @CsvSource({
    "2024-02-07, +1w, true",
    "2024-02-07, ++1w, true",
    "2024-02-07, .+1w, true",
    "2024-02-06, +1w, false",
    "2024-02-06, ++1w, false",
    "2024-02-06, .+1w, false",
    "2024-01-14, +1m, true",
    "2024-01-13, +1m, false",
    "2024-02-07, +0d, false",
    "2024-02-07, -0d, false",
  })
  void aLateDateSaysWhetherARepeatIsDueToday(String date, String cookie, boolean due) {
    for (String keyword : List.of("SCHEDULED", "DEADLINE")) {
      for (String time : List.of("", " 09:30")) {
        String text = "* TODO A\n" + keyword + ": <" + date + time + " " + cookie + ">\n";
        List<Occurrence> found = today(text);

        assertEquals(1, found.size());
        Occurrence reminder = found.getFirst();
        assertEquals(
            keyword.equals("SCHEDULED")
                ? OccurrenceKind.SCHEDULED_REMINDER
                : OccurrenceKind.DEADLINE_OVERDUE,
            reminder.kind());
        assertEquals(Optional.empty(), reminder.time());
        assertFalse(reminder.isRepeat());
        assertEquals(due, reminder.due().isPresent(), text);
        assertEquals(
            due && !time.isEmpty() ? Optional.of(new ClockTime(9, 30)) : Optional.empty(),
            reminder.due().flatMap(DueRepeat::time).map(TimeOfDay::start));
      }
    }
  }

  /** The deadline at 24:30 is tomorrow's, although its repeats are counted from today. */
  @ParameterizedTest
  @CsvSource({
    "TODO, SCHEDULED: <2024-02-14 Wed +1w>, SCHEDULED",
    "TODO, DEADLINE: <2024-02-14 Wed +1w>, DEADLINE",
    "TODO, DEADLINE: <2024-02-15 Thu +1w>, DEADLINE_WARNING",
    "TODO, DEADLINE: <2024-02-14 Wed 24:30 +1w>, DEADLINE_WARNING",
    "TODO, <2024-02-07 Wed +1w>, TIMESTAMP",
    "DONE, <2024-02-07 Wed +1w>, TIMESTAMP",
  })
  void whatIsNotLateHasNoRepeatDue(String keyword, String date, OccurrenceKind kind) {
    List<Occurrence> found = today("* " + keyword + " A\n" + date + "\n");

    assertEquals(List.of(kind), found.stream().map(Occurrence::kind).toList());
    assertEquals(Optional.empty(), found.getFirst().due());
  }

  /** A done entry has no reminder, so nothing is due; its own day has none either. */
  @ParameterizedTest
  @CsvSource({"SCHEDULED", "DEADLINE"})
  void aDoneEntryHasNoRepeatDue(String keyword) {
    AgendaPeriod period = new AgendaPeriod(TODAY.minusDays(7), 15);
    Agenda agenda = agenda(period, "* DONE A\n" + keyword + ": <2024-02-07 Wed 09:30 +1w>\n");

    List<Occurrence> found =
        agenda.days().stream().flatMap(day -> day.occurrences().stream()).toList();
    assertEquals(List.of(TODAY.minusDays(7)), found.stream().map(Occurrence::day).toList());
    assertEquals(Optional.empty(), found.getFirst().due());
  }

  /** The days around today are listed for themselves, and say nothing of today. */
  @ParameterizedTest
  @CsvSource({"SCHEDULED", "DEADLINE"})
  void onlyTheReminderHasTheRepeatDue(String keyword) {
    AgendaPeriod period = new AgendaPeriod(TODAY.minusDays(7), 15);
    Agenda agenda = agenda(period, "* TODO A\n" + keyword + ": <2024-02-07 Wed 09:30 +1w>\n");

    assertEquals(
        List.of(TODAY.minusDays(7) + " false", TODAY + " true", TODAY.plusDays(7) + " false"),
        agenda.days().stream()
            .flatMap(day -> day.occurrences().stream())
            .map(found -> found.day() + " " + found.due().isPresent())
            .toList());
  }

  private static List<Occurrence> today(String text) {
    return agenda(new AgendaPeriod(TODAY, 1), text).days().getFirst().occurrences();
  }

  private static Agenda agenda(AgendaPeriod period, String... texts) {
    List<AgendaFile> files = new ArrayList<>();
    for (String text : texts) {
      files.add(
          AgendaFile.of(
              FileOutline.of(Files.file(files.size() + ".org", "", text)),
              AgendaPreferences.DEFAULTS));
    }
    return Agenda.of(files, period, TODAY, AgendaPreferences.DEFAULTS);
  }

  @Test
  void aLineOfTheDiaryHasItsTextAndNamesItsPlace() {
    String text = "* TODO A\n%%(diary-float t 3 2) Secret at 9:15\n";
    Agenda agenda = agenda(new AgendaPeriod(TODAY.minusDays(7), 14), text);
    List<Occurrence> found =
        agenda.days().stream().flatMap(day -> day.occurrences().stream()).toList();

    assertEquals(1, found.size());
    assertEquals(1, agenda.days().get(7).occurrences().size());
    assertEquals(OccurrenceKind.SEXP, found.getFirst().kind());
    assertEquals(Optional.of("Secret at 9:15"), found.getFirst().text());
    assertEquals(new ClockTime(9, 15), found.getFirst().time().orElseThrow().start());
    assertEquals(0, found.getFirst().line());
    assertFalse(found.toString().contains("Secret"));
  }

  /** A symbol, a call, a wrong number of arguments: no day has it, and nothing is evaluated. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "(diary-float t 3)",
        "(diary-float t 3 2 1 1 1)",
        "(diary-date t x 2)",
        "(diary-block 1 1 2024 12 31 (+ 1 2024))",
        "(org-calendar-holiday)",
        "(delete-file \"a\")",
        "(diary-float t 3 2",
        "()",
      })
  void whatIsNoDataIsNotShown(String expression) {
    Agenda agenda =
        agenda(
            new AgendaPeriod(TODAY.minusDays(30), 60),
            "* A\n%%" + expression + " x\n* B\n<%%" + expression + ">\n");

    assertTrue(agenda.days().stream().allMatch(day -> day.occurrences().isEmpty()));
  }

  /** Org gives an error there; a deadline that nobody is told of would be worse. */
  @Test
  void aComputedScheduledDateLeavesTheWarningAsItIs() {
    AgendaPreferences preferences =
        Files.preferences("agenda.skip_deadline_warning_if_scheduled = \"pre-scheduled\"\n")
            .agenda();
    String text = "* TODO A\nSCHEDULED: <%%(diary-float t 3 3)> DEADLINE: <2024-02-20 Tue>\n";
    AgendaFile file = AgendaFile.of(FileOutline.of(Files.file("a.org", "", text)), preferences);
    assertEquals(
        List.of(OccurrenceKind.DEADLINE_WARNING),
        Agenda.of(List.of(file), new AgendaPeriod(TODAY, 1), TODAY, preferences)
            .days()
            .getFirst()
            .occurrences()
            .stream()
            .map(Occurrence::kind)
            .toList());
  }
}
