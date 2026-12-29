package orgami.app.calendar.layout;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;

/**
 * The part of an occurrence that falls on one day, in minutes since the start of that day.
 *
 * <p>Every day has 24 hours, whatever a time zone does. {@code start} and {@code end} are equal
 * only when the occurrence itself has no length.
 *
 * @param end end of the part, up to {@link #DAY_MINUTES}; for a time without range, the start plus
 *     the default length, cut at midnight
 * @param continuesBefore whether the occurrence began on an earlier day
 * @param continuesAfter whether the occurrence goes on after the midnight that ends the day
 */
public record DayPart<K>(
    K key, int start, int end, boolean continuesBefore, boolean continuesAfter) {
  /** Minutes in a day; the end of a part that stops at midnight. */
  public static final int DAY_MINUTES = 24 * 60;

  /** Checks that the part lies inside its day. */
  public DayPart {
    Objects.requireNonNull(key);
    if (start < 0 || end < start || end > DAY_MINUTES) {
      throw new IllegalArgumentException(start + " to " + end);
    }
  }

  /**
   * Returns the part of an occurrence on a day, or nothing if it does not touch that day. An
   * occurrence that ends at 00:00 does not touch the day which begins then.
   *
   * @param defaultLength minutes given to a time without range, which never reaches the next day
   */
  public static <K> Optional<DayPart<K>> of(
      TimedOccurrence<K> occurrence, LocalDate day, int defaultLength) {
    LocalDateTime start = occurrence.start();
    boolean startsHere = start.toLocalDate().equals(day);
    int from = startsHere ? minuteOfDay(start) : 0;
    if (occurrence.usableEnd().isEmpty()) {
      int to = Math.min(from + defaultLength, DAY_MINUTES);
      return startsHere
          ? Optional.of(new DayPart<>(occurrence.key(), from, to, false, false))
          : Optional.empty();
    }

    LocalDateTime end = occurrence.usableEnd().get();
    LocalDateTime midnight = day.atStartOfDay();
    boolean continuesBefore = start.isBefore(midnight) && end.isAfter(midnight);
    if (!startsHere && !continuesBefore) {
      return Optional.empty();
    }
    LocalDateTime nextMidnight = midnight.plusDays(1);
    int to = end.isBefore(nextMidnight) ? minuteOfDay(end) : DAY_MINUTES;
    return Optional.of(
        new DayPart<>(occurrence.key(), from, to, continuesBefore, end.isAfter(nextMidnight)));
  }

  private static int minuteOfDay(LocalDateTime time) {
    return time.getHour() * 60 + time.getMinute();
  }
}
