package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.preferences.DatePreferences.Shortcut;

/** The day that the button of the weekend gives. */
class DateShortcutTest {
  /** 2024-02-29 is a Thursday. */
  @ParameterizedTest
  @CsvSource({
    "2024-02-29, saturday sunday, 2024-03-02",
    // Today is never the answer, and the second day of a weekend does not begin one.
    "2024-03-02, saturday sunday, 2024-03-09",
    "2024-03-03, saturday sunday, 2024-03-09",
    "2024-02-29, friday saturday, 2024-03-01",
    "2024-03-01, friday saturday, 2024-03-08",
    // Over the end of the week, and two weekends in one week.
    "2024-02-29, monday sunday, 2024-03-03",
    "2024-02-29, wednesday sunday, 2024-03-03",
    "2024-03-03, wednesday sunday, 2024-03-06",
    "2024-02-29, '',",
    "2024-02-29, monday tuesday wednesday thursday friday saturday sunday,"
  })
  void theWeekendBeginsAfterADayThatIsNotOfIt(LocalDate today, String days, LocalDate wanted) {
    List<DayOfWeek> weekend =
        Stream.of(days.split(" "))
            .filter(day -> !day.isEmpty())
            .map(day -> DayOfWeek.valueOf(day.toUpperCase(Locale.ROOT)))
            .toList();
    assertEquals(
        Optional.ofNullable(wanted), Shortcut.WEEKEND.day(today, DayOfWeek.MONDAY, weekend));
  }
}
