package orgami.app.calendar.layout;

/**
 * The hours of a day that are shown, in minutes since its start.
 *
 * @param from the first minute
 * @param to the minute at which they end, after {@code from}
 */
public record HourSpan(int from, int to) {
  /** The 24 hours. */
  public static final HourSpan DAY = new HourSpan(0, DayPart.DAY_MINUTES);

  /** Checks that there is something between both, inside a day. */
  public HourSpan {
    if (from < 0 || to <= from || to > DayPart.DAY_MINUTES) {
      throw new IllegalArgumentException(from + " to " + to);
    }
  }

  public boolean isWholeDay() {
    return equals(DAY);
  }

  public int length() {
    return to - from;
  }

  public double clamp(double minute) {
    return Math.clamp(minute, from, to);
  }

  /** Whether a part of a day is over before the first minute. */
  public boolean isAfter(DayPart<?> part) {
    return part.start() < from && part.end() <= from;
  }

  /** Whether a part of a day begins after the last minute. */
  public boolean isBefore(DayPart<?> part) {
    return part.start() >= to && to < DayPart.DAY_MINUTES;
  }

  /** Whether a part of a day begins before the first minute. */
  public boolean cutsStart(DayPart<?> part) {
    return part.start() < from;
  }

  /** Whether a part of a day goes on after the last minute. */
  public boolean cutsEnd(DayPart<?> part) {
    return part.end() > to;
  }
}
