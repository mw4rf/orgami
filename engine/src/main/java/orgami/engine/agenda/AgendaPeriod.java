package orgami.engine.agenda;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Consecutive days.
 *
 * @param days 1 or more
 */
public record AgendaPeriod(LocalDate first, int days) {
  /**
   * @throws IllegalArgumentException if there is no day
   */
  public AgendaPeriod {
    Objects.requireNonNull(first);
    if (days < 1) {
      throw new IllegalArgumentException("a period has at least one day: " + days);
    }
  }

  /**
   * Returns the period between two days, both included.
   *
   * @throws IllegalArgumentException if {@code last} is before {@code first}
   */
  public static AgendaPeriod between(LocalDate first, LocalDate last) {
    return new AgendaPeriod(first, Math.toIntExact(ChronoUnit.DAYS.between(first, last) + 1));
  }

  public LocalDate last() {
    return first.plusDays(days - 1L);
  }
}
