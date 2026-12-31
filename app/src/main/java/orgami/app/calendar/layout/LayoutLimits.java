package orgami.app.calendar.layout;

/**
 * What the view decides about a day.
 *
 * @param defaultLength minutes given to a time without range
 * @param minimumLength shortest displayed length, in minutes: the height below which a rectangle is
 *     unreadable, converted by the view
 * @param maxColumns largest number of rectangles side by side
 * @param hours those that are shown: what is wholly outside has no place, and the rest is cut
 */
public record LayoutLimits(int defaultLength, int minimumLength, int maxColumns, HourSpan hours) {
  /** Checks that the lengths fit in a day and that there is at least one column. */
  public LayoutLimits {
    if (!fitsInDay(defaultLength)
        || !fitsInDay(minimumLength)
        || minimumLength > hours.length()
        || maxColumns < 1) {
      throw new IllegalArgumentException(
          "default " + defaultLength + ", minimum " + minimumLength + ", columns " + maxColumns);
    }
  }

  /** The limits of a day that is shown whole. */
  public LayoutLimits(int defaultLength, int minimumLength, int maxColumns) {
    this(defaultLength, minimumLength, maxColumns, HourSpan.DAY);
  }

  private static boolean fitsInDay(int minutes) {
    return minutes >= 1 && minutes <= DayPart.DAY_MINUTES;
  }
}
