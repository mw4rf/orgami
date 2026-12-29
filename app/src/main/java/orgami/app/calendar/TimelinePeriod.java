package orgami.app.calendar;

import java.time.LocalDate;

/**
 * The days that a timeline has, or wants.
 *
 * @param last included, not before {@code first}
 */
public record TimelinePeriod(LocalDate first, LocalDate last) {
  /** How many days are asked for at a time, on each side. */
  static final int STEP = 60;

  public TimelinePeriod {
    if (last.isBefore(first)) {
      throw new IllegalArgumentException("a period has at least one day");
    }
  }

  /** Returns the days with which a timeline opens at a day. */
  public static TimelinePeriod around(LocalDate day) {
    return new TimelinePeriod(day.minusDays(STEP), day.plusDays(STEP));
  }

  public boolean contains(LocalDate day) {
    return !day.isBefore(first) && !day.isAfter(last);
  }

  boolean contains(TimelinePeriod other) {
    return contains(other.first) && contains(other.last);
  }
}
