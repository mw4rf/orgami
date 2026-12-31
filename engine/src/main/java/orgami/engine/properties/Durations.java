package orgami.engine.properties;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.preferences.DurationPreferences;

/**
 * Reads the durations of Org: {@code 1:30}, {@code 1:30:15}, {@code 1d 2h 5min}, {@code 1d 2:05},
 * and a bare number of minutes.
 *
 * <p>As {@code org-duration-to-minutes}, with the units of {@code org-duration-units}, of which the
 * preferences choose the day and the week (oracle {@code sum-durations} and {@code
 * sum-durations-working-days}).
 */
final class Durations {
  private static final String CLOCK = "(\\d{1,12}):(\\d\\d)(?::(\\d\\d))?";
  private static final String UNIT = "(\\d{1,9}(?:\\.\\d{0,9})?)[ \\t]*(min|h|d|w|m|y)";
  private static final Pattern MINUTES = Pattern.compile("\\d{1,9}(?:\\.\\d{0,9})?");
  private static final Pattern NEXT_UNIT = Pattern.compile("[ \\t]*" + UNIT);
  private static final Pattern LAST_CLOCK = Pattern.compile("[ \\t]*" + CLOCK);

  /** The first length that has too many hours to be read back. */
  private static final long TOO_LONG = 3600L * 1_000_000_000_000L;

  private static final BigDecimal MINUTE = BigDecimal.valueOf(60);
  private static final BigDecimal HOUR = BigDecimal.valueOf(3600);

  /** Those that the preferences do not choose. */
  private static final Map<String, BigDecimal> SECONDS =
      Map.of(
          "min",
          MINUTE,
          "h",
          HOUR,
          "m",
          BigDecimal.valueOf(30 * 86_400),
          "y",
          new BigDecimal("365.25").multiply(BigDecimal.valueOf(86_400)));

  private Durations() {}

  /** Returns the seconds of a duration, rounded to the nearest one. */
  static Optional<Long> seconds(String text, DurationPreferences units) {
    return read(text, units).filter(seconds -> seconds < TOO_LONG);
  }

  private static BigDecimal seconds(DurationPreferences units, String unit) {
    BigDecimal day = HOUR.multiply(BigDecimal.valueOf(units.hoursPerDay()));
    return switch (unit) {
      case "d" -> day;
      case "w" -> day.multiply(BigDecimal.valueOf(units.daysPerWeek()));
      default -> SECONDS.get(unit);
    };
  }

  private static Optional<Long> read(String text, DurationPreferences units) {
    if (MINUTES.matcher(text).matches()) {
      return Optional.of(rounded(number(text).multiply(MINUTE)));
    }
    BigDecimal total = BigDecimal.ZERO;
    int at = 0;
    Matcher unit = NEXT_UNIT.matcher(text);
    while (unit.region(at, text.length()).lookingAt()) {
      total = total.add(number(unit.group(1)).multiply(seconds(units, unit.group(2))));
      at = unit.end();
    }
    if (at == text.length()) {
      return at == 0 ? Optional.empty() : Optional.of(rounded(total));
    }
    Matcher clock = LAST_CLOCK.matcher(text).region(at, text.length());
    if (!clock.matches()) {
      return Optional.empty();
    }
    long seconds =
        Long.parseLong(clock.group(1)) * 3600
            + Long.parseLong(clock.group(2)) * 60
            + (clock.group(3) == null ? 0 : Long.parseLong(clock.group(3)));
    return Optional.of(rounded(total) + seconds);
  }

  private static BigDecimal number(String text) {
    return new BigDecimal(text.endsWith(".") ? text + "0" : text);
  }

  private static long rounded(BigDecimal seconds) {
    return seconds.setScale(0, RoundingMode.HALF_UP).longValueExact();
  }
}
