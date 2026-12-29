package orgami.engine.agenda;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The days found one by one are those reached by counting steps from the first date. */
class RepetitionTest {
  @ParameterizedTest
  @CsvSource({
    "2023-01-31, 1, m", "2023-01-31, 2, m", "2023-11-30, 3, m", "2024-02-29, 1, y",
    "2024-02-29, 4, y", "2024-02-29, 12, m", "2023-12-31, 5, m", "2023-01-29, 1, m",
    "2024-02-14, 1, d", "2024-02-14, 10, d", "2024-02-14, 2, w", "2024-05-31, 1, y"
  })
  void stepsAreCountedFromTheFirstDate(LocalDate first, int amount, char unit) {
    LocalDate end = first.plusYears(9);
    Set<LocalDate> steps = new TreeSet<>();
    for (int step = 0; step < 4000; step++) {
      long count = (long) step * amount;
      LocalDate day =
          switch (unit) {
            case 'd' -> first.plusDays(count);
            case 'w' -> first.plusWeeks(count);
            case 'm' -> overflowing(first, count);
            default -> overflowing(first, 12 * count);
          };
      if (day.isBefore(end)) {
        steps.add(day);
      }
    }

    Repetition repetition = new Repetition(DateText.read(first.toString()).get(), amount, unit);
    Set<LocalDate> found = new TreeSet<>();
    for (LocalDate day = first.minusYears(1); day.isBefore(end); day = day.plusDays(1)) {
      if (repetition.occursOn(day.toEpochDay())) {
        found.add(day);
      }
    }
    assertEquals(steps, found);
  }

  private static LocalDate overflowing(LocalDate first, long months) {
    return first.withDayOfMonth(1).plusMonths(months).plusDays(first.getDayOfMonth() - 1L);
  }
}
