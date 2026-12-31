package orgami.engine.report;

import java.math.BigDecimal;
import java.math.RoundingMode;
import orgami.engine.preferences.FormatPreferences.DurationDisplay;
import orgami.engine.preferences.Preferences;

/**
 * How a total of time is shown, the same in every language. What Org writes in a file, such as the
 * end of a clock line, never has this form.
 *
 * <p>The forms are those of {@code org-duration-from-minutes} (oracle {@code sum-durations} and
 * those after it), but for the seconds, which Org drops and which are shown here if there are any.
 *
 * @param hoursPerDay how long a day of {@link DurationDisplay#DAYS} is
 */
public record DurationStyle(DurationDisplay display, int hoursPerDay) {
  /** {@code 26:05}, whatever the preferences. */
  public static final DurationStyle HOURS = of(Preferences.DEFAULTS);

  private static final BigDecimal SIXTY = BigDecimal.valueOf(60);
  private static final BigDecimal HOUR = BigDecimal.valueOf(3600);

  public static DurationStyle of(Preferences preferences) {
    return new DurationStyle(
        preferences.format().durationDisplay(), preferences.durations().hoursPerDay());
  }

  /**
   * A length of time in the parts that are shown.
   *
   * @param days empty text if there are none, or the form has none
   * @param time {@code 2:05}, or {@code 2:05:30} with seconds; a number of hours with two decimals
   *     for {@link DurationDisplay#DECIMAL}
   */
  public record Parts(String days, String time) {}

  /**
   * @param seconds a whole number, zero or more
   */
  public Parts parts(BigDecimal seconds) {
    return switch (display) {
      case HOURS -> new Parts("", clock(seconds));
      case DAYS -> {
        BigDecimal[] days =
            seconds.divideAndRemainder(HOUR.multiply(BigDecimal.valueOf(hoursPerDay)));
        yield new Parts(days[0].signum() == 0 ? "" : days[0].toPlainString(), clock(days[1]));
      }
      case DECIMAL -> new Parts("", seconds.divide(HOUR, 2, RoundingMode.HALF_UP).toPlainString());
    };
  }

  /** Returns {@code 26:05}, {@code 1d 2:05} or {@code 26.08h}. */
  public String format(BigDecimal seconds) {
    Parts parts = parts(seconds);
    return (parts.days().isEmpty() ? "" : parts.days() + "d ")
        + parts.time()
        + (display == DurationDisplay.DECIMAL ? "h" : "");
  }

  private static String clock(BigDecimal seconds) {
    BigDecimal[] minutes = seconds.divideAndRemainder(SIXTY);
    BigDecimal[] hours = minutes[0].divideAndRemainder(SIXTY);
    String text = hours[0].toPlainString() + ":" + twoDigits(hours[1]);
    return minutes[1].signum() == 0 ? text : text + ":" + twoDigits(minutes[1]);
  }

  private static String twoDigits(BigDecimal number) {
    int value = number.intValueExact();
    return value < 10 ? "0" + value : Integer.toString(value);
  }
}
