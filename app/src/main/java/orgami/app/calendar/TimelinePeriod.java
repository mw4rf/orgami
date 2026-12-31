package orgami.app.calendar;

import java.time.LocalDate;
import orgami.engine.preferences.CalendarList;

/**
 * The days that a timeline has, or wants.
 *
 * @param last included, not before {@code first}
 */
public record TimelinePeriod(LocalDate first, LocalDate last) {
  /** How many days are asked for at a time, on each side, if the preferences say nothing. */
  static final int STEP = CalendarList.DEFAULTS.days();

  public TimelinePeriod {
    if (last.isBefore(first)) {
      throw new IllegalArgumentException("a period has at least one day");
    }
  }

  /** Returns the days with which a timeline opens at a day. */
  public static TimelinePeriod around(LocalDate day) {
    return around(day, STEP);
  }

  /** Returns a day with as many others before it, and after it. */
  static TimelinePeriod around(LocalDate day, int days) {
    return new TimelinePeriod(day.minusDays(days), day.plusDays(days));
  }

  public boolean contains(LocalDate day) {
    return !day.isBefore(first) && !day.isAfter(last);
  }

  boolean contains(TimelinePeriod other) {
    return contains(other.first) && contains(other.last);
  }
}
