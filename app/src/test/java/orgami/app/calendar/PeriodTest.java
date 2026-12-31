package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.calendar.Period.Kind;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.AgendaPreferences.NamedSpan;

class PeriodTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);

  private static Period of(Kind kind, String day) {
    return Period.of(kind, LocalDate.parse(day), DayOfWeek.MONDAY, 3);
  }

  @ParameterizedTest
  @CsvSource({
    "DAY, 2024-03-06, 2024-03-06, 2024-03-06",
    "THREE_DAYS, 2024-03-06, 2024-03-06, 2024-03-08",
    "WEEK, 2024-03-06, 2024-03-04, 2024-03-10",
    "WEEK, 2024-03-04, 2024-03-04, 2024-03-10",
    "MONTH, 2024-02-29, 2024-02-01, 2024-02-29",
    "YEAR, 2024-03-06, 2024-01-01, 2024-12-31"
  })
  void aPeriodHasItsDaysAndNoOther(Kind kind, String day, LocalDate first, LocalDate last) {
    Period period = of(kind, day);

    assertEquals(first, period.first());
    assertEquals(last, period.last());
    assertTrue(period.contains(first) && period.contains(last));
    assertFalse(period.contains(first.minusDays(1)) || period.contains(last.plusDays(1)));
    assertEquals(last.plusDays(1), period.plus(1).first());
    assertEquals(first.minusDays(1), period.plus(-1).last());
  }

  @Test
  void aWeekBeginsWithTheDayOfThePreferences() {
    assertEquals(
        LocalDate.of(2024, 3, 3),
        Period.of(Kind.WEEK, LocalDate.of(2024, 3, 6), DayOfWeek.SUNDAY, 3).first());
  }

  @ParameterizedTest
  @CsvSource({
    "DAY, 2024-02-29, 1, 2024-03-01",
    "THREE_DAYS, 2024-02-29, -1, 2024-02-26",
    "WEEK, 2024-02-29, 1, 2024-03-07",
    "MONTH, 2024-01-31, 1, 2024-02-29",
    "MONTH, 2024-03-31, -1, 2024-02-29",
    "YEAR, 2024-02-29, 1, 2025-02-28"
  })
  void theNextPeriodIsEnteredAtTheSamePlace(Kind kind, String day, int by, LocalDate expected) {
    Period period = of(kind, day);
    assertEquals(expected, period.plus(by).like(LocalDate.parse(day), period));
  }

  /** A month shows days of its neighbours, on which the user may be. */
  @Test
  void theMonthAfterIsThatOfTheMonthShownAndNotOfTheDay() {
    Period march = of(Kind.MONTH, "2024-03-10");
    assertEquals(LocalDate.of(2024, 4, 29), march.plus(1).like(TODAY, march));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "DAY; 2024-02-29; Today, Thursday 29 February 2024; Aujourd’hui, jeudi 29 février 2024",
        "THREE_DAYS; 2024-02-28; 28 Feb – 1 Mar 2024; 28 févr. – 1 mars 2024",
        "THREE_DAYS; 2024-12-30; 30 Dec 2024 – 1 Jan 2025; 30 déc. 2024 – 1 janv. 2025",
        "WEEK; 2024-03-06; Week 10, March 2024; Semaine 10, mars 2024",
        "WEEK; 2024-02-29; Week 9, February 2024; Semaine 9, février 2024",
        "WEEK; 2024-12-30; Week 1, January 2025; Semaine 1, janvier 2025",
        "MONTH; 2024-03-06; March 2024; Mars 2024",
        "YEAR; 2024-03-06; 2024; 2024"
      })
  void aPeriodHasItsTitle(Kind kind, String day, String english, String french) {
    assertEquals(english, of(kind, day).title(Messages.load(Language.ENGLISH), TODAY));
    assertEquals(french, of(kind, day).title(Messages.load(Language.FRENCH), TODAY));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "DAY; 2024-02-29; Thursday 29 February 2024, Thu 29 Feb 2024, 29 Feb 2024;"
            + " Jeudi 29 février 2024, Jeu. 29 févr. 2024, 29 févr. 2024",
        "THREE_DAYS; 2024-12-30; 30 Dec – 1 Jan; 30 déc. – 1 janv.",
        "WEEK; 2024-12-30; Week 1, Jan 2025, Week 1; Semaine 1, janv. 2025, Semaine 1",
        "MONTH; 2024-03-06; Mar 2024; Mars 2024",
        "YEAR; 2024-03-06; ''; ''"
      })
  void aTitleHasShorterForms(Kind kind, String day, String english, String french) {
    assertEquals(english, shorter(kind, day, Language.ENGLISH));
    assertEquals(french, shorter(kind, day, Language.FRENCH));
  }

  private static String shorter(Kind kind, String day, Language language) {
    return String.join(", ", of(kind, day).shorterTitles(Messages.load(language), TODAY));
  }

  @ParameterizedTest
  @EnumSource
  void aKindIsFoundByItsWord(Kind kind) {
    assertEquals(Optional.of(kind), Kind.of(kind.word()));
    assertEquals(Optional.empty(), Kind.of(kind.name()));
  }

  /** The calendar has not every span of Org: it shows at least as many days. */
  @Test
  void theSpansOfThePreferences() {
    Map<AgendaPreferences.Span, Kind> kinds =
        Map.of(
            NamedSpan.DAY, Kind.DAY,
            NamedSpan.WEEK, Kind.WEEK,
            NamedSpan.FORTNIGHT, Kind.MONTH,
            NamedSpan.MONTH, Kind.MONTH,
            NamedSpan.YEAR, Kind.YEAR);
    kinds.forEach((span, kind) -> assertEquals(kind, Kind.of(span, 3)));
    assertEquals(
        List.of(
            Kind.DAY,
            Kind.THREE_DAYS,
            Kind.THREE_DAYS,
            Kind.WEEK,
            Kind.WEEK,
            Kind.MONTH,
            Kind.MONTH,
            Kind.YEAR),
        Stream.of(1, 2, 3, 4, 7, 8, 31, 32)
            .map(days -> Kind.of(new AgendaPreferences.Days(days), 3))
            .toList());
    assertEquals(Kind.WEEK, Kind.of(new AgendaPreferences.Days(3), 2));
    assertEquals(Kind.THREE_DAYS, Kind.of(new AgendaPreferences.Days(5), 5));
  }

  @Test
  void someDaysAreAsManyAsWanted() {
    LocalDate day = LocalDate.of(2024, 2, 27);
    Period days = Period.of(Kind.THREE_DAYS, day, DayOfWeek.MONDAY, 5);
    assertEquals(day.plusDays(4), days.last());
    assertEquals(day.plusDays(5), days.plus(1).first());
    assertEquals("27 Feb – 2 Mar 2024", days.title(Messages.load(Language.ENGLISH), day));
  }
}
