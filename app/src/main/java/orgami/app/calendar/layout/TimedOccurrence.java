package orgami.app.calendar.layout;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

/**
 * Something to place on the time grid. Times are floating local times, in whole minutes.
 *
 * @param key what the caller knows the occurrence by; the layout only hands it back and compares it
 *     with the comparator it is given
 * @param end nothing for a time without range
 */
public record TimedOccurrence<K>(K key, LocalDateTime start, Optional<LocalDateTime> end) {
  /** Checks that the times are whole minutes. */
  public TimedOccurrence {
    Objects.requireNonNull(key);
    requireMinutes(start);
    end.ifPresent(TimedOccurrence::requireMinutes);
  }

  /** An occurrence with a time but no range. */
  public static <K> TimedOccurrence<K> at(K key, LocalDateTime start) {
    return new TimedOccurrence<>(key, start, Optional.empty());
  }

  /** An occurrence with a range, over as many days as it takes. */
  public static <K> TimedOccurrence<K> between(K key, LocalDateTime start, LocalDateTime end) {
    return new TimedOccurrence<>(key, start, Optional.of(end));
  }

  /**
   * The end of the range. An Org file may hold an end before the start ({@code 10:00-09:00}): it
   * gives no length to draw, so the occurrence counts as a time without range.
   */
  Optional<LocalDateTime> usableEnd() {
    return end.filter(time -> !time.isBefore(start));
  }

  private static void requireMinutes(LocalDateTime time) {
    if (!time.equals(time.truncatedTo(ChronoUnit.MINUTES))) {
      throw new IllegalArgumentException("not a whole minute: " + time);
    }
  }
}
