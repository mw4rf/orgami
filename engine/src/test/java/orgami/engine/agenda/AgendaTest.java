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
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.Files;
import orgami.engine.index.FileOutline;
import orgami.engine.oracle.AgendaDump;
import orgami.engine.preferences.AgendaPreferences;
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
      sorted.sort(Occurrence.EMACS_ORDER);
      assertEquals(day.occurrences(), sorted);
      Collections.reverse(sorted);
      sorted.sort(Occurrence.EMACS_ORDER);
      assertEquals(
          day.occurrences().stream().map(Occurrence::urgency).toList(),
          sorted.stream().map(Occurrence::urgency).toList());
    }
  }

  /** A day does not depend on the period in which it is asked for. */
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AgendaDump#all")
  void aPeriodIsTheSumOfItsDays(AgendaDump dump) {
    List<AgendaFile> files = List.of(AgendaFile.of(FileOutline.of(dump.file())));
    AgendaPreferences preferences = dump.preferences().agenda();
    Set<LogRecordKind> log = EnumSet.allOf(LogRecordKind.class);
    AgendaPeriod period = new AgendaPeriod(dump.first(), dump.length());
    List<AgendaDay> days = new ArrayList<>();
    for (int i = 0; i < period.days(); i++) {
      AgendaPeriod day = new AgendaPeriod(period.first().plusDays(i), 1);
      days.addAll(Agenda.of(files, day, dump.today(), preferences, log).days());
    }

    assertEquals(Agenda.of(files, period, dump.today(), preferences, log).days(), days);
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
          List.of(AgendaFile.of(FileOutline.of(Files.file("x.org", "", text.toString()))));
      Agenda agenda =
          Agenda.of(
              files,
              new AgendaPeriod(dump.first(), dump.length()),
              dump.today(),
              AgendaPreferences.DEFAULTS,
              EnumSet.allOf(LogRecordKind.class));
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

  private static Agenda agenda(AgendaPeriod period, String... texts) {
    List<AgendaFile> files = new ArrayList<>();
    for (String text : texts) {
      files.add(AgendaFile.of(FileOutline.of(Files.file(files.size() + ".org", "", text))));
    }
    return Agenda.of(files, period, TODAY, AgendaPreferences.DEFAULTS, Set.of());
  }
}
