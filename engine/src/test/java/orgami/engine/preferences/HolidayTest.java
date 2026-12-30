package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.preferences.Holiday.FromEaster;
import orgami.engine.preferences.Holiday.OnDate;
import orgami.engine.preferences.Holiday.OnWeekday;

class HolidayTest {
  private static List<LocalDate> days(Holiday.Rule rule, String first, String last) {
    return new Holiday("Any", rule).between(LocalDate.parse(first), LocalDate.parse(last));
  }

  /** Published dates, with the earliest and the latest that there are. */
  @ParameterizedTest
  @CsvSource({
    "1818-03-22", "1943-04-25", "1954-04-18", "1961-04-02", "1981-04-19", "2000-04-23",
    "2008-03-23", "2019-04-21", "2024-03-31", "2025-04-20", "2026-04-05", "2027-03-28",
    "2038-04-25", "2049-04-18", "2076-04-19", "2100-03-28"
  })
  void easterSunday(LocalDate easter) {
    int year = easter.getYear();

    assertEquals(List.of(easter), days(new FromEaster(0), year + "-01-01", year + "-12-31"));
    assertEquals(
        List.of(easter.plusDays(39)), days(new FromEaster(39), year + "-01-01", year + "-12-31"));
  }

  /** Both ends of a period count, and a day far from Easter is in the year next to it. */
  @Test
  void aPeriodHasItsEnds() {
    assertEquals(1, days(new FromEaster(0), "2026-04-05", "2026-04-05").size());
    assertEquals(0, days(new FromEaster(0), "2026-04-06", "2027-03-27").size());
    assertEquals(
        List.of(LocalDate.parse("2027-01-30")),
        days(new FromEaster(300), "2027-01-01", "2027-01-31"));
    assertEquals(
        List.of(LocalDate.parse("2026-06-01")),
        days(new FromEaster(-300), "2026-06-01", "2026-06-30"));
  }

  @Test
  void aDateIsEachYearAndTheLeapDayInLeapYears() {
    assertEquals(
        List.of(LocalDate.parse("2026-12-25"), LocalDate.parse("2027-12-25")),
        days(new OnDate(MonthDay.of(12, 25)), "2026-12-25", "2027-12-25"));
    assertEquals(
        List.of(LocalDate.parse("2024-02-29"), LocalDate.parse("2028-02-29")),
        days(new OnDate(MonthDay.of(2, 29)), "2023-01-01", "2028-12-31"));
  }

  @ParameterizedTest
  @CsvSource({
    "11, THURSDAY, 4, 2026-11-26",
    "5, MONDAY, -1, 2026-05-25",
    "5, MONDAY, 1, 2026-05-04",
    "5, FRIDAY, 5, 2026-05-29",
    "5, FRIDAY, -5, 2026-05-01",
    "5, MONDAY, 5, ''",
    "5, MONDAY, -5, ''",
  })
  void aDayOfTheWeekHasARank(int month, DayOfWeek weekday, int rank, String expected) {
    assertEquals(
        expected,
        days(new OnWeekday(month, weekday, rank), "2026-01-01", "2026-12-31").stream()
            .map(LocalDate::toString)
            .collect(Collectors.joining(" ")));
  }
}
