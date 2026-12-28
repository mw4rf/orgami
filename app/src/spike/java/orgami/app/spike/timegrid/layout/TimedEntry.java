package orgami.app.spike.timegrid.layout;

import java.util.Objects;

/**
 * An entry of the week, inside one day.
 *
 * <p>Times are minutes since the start of the day, so that the end of the day has a value of its
 * own ({@link #DAY_MINUTES}), which {@code LocalTime} cannot give.
 *
 * @param category index of a colour
 * @param day column of the entry, from 0
 */
public record TimedEntry(int id, String title, int category, int day, int start, int end) {
  /** Minutes in a day; the end of an entry that stops at midnight. */
  public static final int DAY_MINUTES = 24 * 60;

  /** Checks that the entry lies inside its day. A zero length is allowed. */
  public TimedEntry {
    Objects.requireNonNull(title);
    if (day < 0 || start < 0 || end < start || end > DAY_MINUTES) {
      throw new IllegalArgumentException("day " + day + ", " + start + " to " + end);
    }
  }

  /** Length in minutes. */
  public int length() {
    return end - start;
  }

  /** The same entry at another time. */
  public TimedEntry at(int newDay, int newStart, int newEnd) {
    return new TimedEntry(id, title, category, newDay, newStart, newEnd);
  }

  /** Start and end as shown on the entry, for example {@code 09:05-10:00}. */
  public String timeText() {
    return clock(start) + "-" + clock(end);
  }

  private static String clock(int minutes) {
    int hour = minutes / 60;
    int minute = minutes % 60;
    return (hour < 10 ? "0" : "") + hour + (minute < 10 ? ":0" : ":") + minute;
  }
}
