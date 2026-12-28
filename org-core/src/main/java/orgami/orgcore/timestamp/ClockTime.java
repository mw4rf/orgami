package orgami.orgcore.timestamp;

/**
 * A time as a timestamp writes it: one or two digits, a colon, two digits. Org does not check it,
 * and hours of 24 and more are used for the night that follows the date.
 */
public record ClockTime(int hour, int minute) {
  /**
   * @throws IllegalArgumentException if a part does not fit in two digits
   */
  public ClockTime {
    if (hour < 0 || hour > 99 || minute < 0 || minute > 99) {
      throw new IllegalArgumentException("a time has two and two digits");
    }
  }

  /** Returns the number of minutes from the start of the date, possibly more than a day. */
  public int toMinutes() {
    return 60 * hour + minute;
  }

  void appendTo(StringBuilder out) {
    Digits.appendTwo(out, hour);
    out.append(':');
    Digits.appendTwo(out, minute);
  }
}
