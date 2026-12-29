package orgami.app.calendar.layout;

/**
 * What the view decides about a day.
 *
 * @param defaultLength minutes given to a time without range
 * @param minimumLength shortest displayed length, in minutes: the height below which a rectangle is
 *     unreadable, converted by the view
 * @param maxColumns largest number of rectangles side by side
 */
public record LayoutLimits(int defaultLength, int minimumLength, int maxColumns) {
  /** Checks that the lengths fit in a day and that there is at least one column. */
  public LayoutLimits {
    if (!fitsInDay(defaultLength) || !fitsInDay(minimumLength) || maxColumns < 1) {
      throw new IllegalArgumentException(
          "default " + defaultLength + ", minimum " + minimumLength + ", columns " + maxColumns);
    }
  }

  private static boolean fitsInDay(int minutes) {
    return minutes >= 1 && minutes <= DayPart.DAY_MINUTES;
  }
}
