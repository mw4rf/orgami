package orgami.engine.properties;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the durations of Org: {@code 1:30}, {@code 1:30:15}, {@code 1d 2h 5min}, {@code 1d 2:05},
 * and a bare number of minutes.
 *
 * <p>Verify: read in the source of Org 9.8.7 ({@code org-duration-to-minutes}, with the default
 * units), without an oracle case yet.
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
  private static final Map<String, BigDecimal> SECONDS =
      Map.of(
          "min", MINUTE,
          "h", BigDecimal.valueOf(3600),
          "d", BigDecimal.valueOf(86_400),
          "w", BigDecimal.valueOf(7 * 86_400),
          "m", BigDecimal.valueOf(30 * 86_400),
          "y", new BigDecimal("365.25").multiply(BigDecimal.valueOf(86_400)));

  private Durations() {}

  /** Returns the seconds of a duration, rounded to the nearest one. */
  static Optional<Long> seconds(String text) {
    return read(text).filter(seconds -> seconds < TOO_LONG);
  }

  private static Optional<Long> read(String text) {
    if (MINUTES.matcher(text).matches()) {
      return Optional.of(rounded(number(text).multiply(MINUTE)));
    }
    BigDecimal total = BigDecimal.ZERO;
    int at = 0;
    Matcher unit = NEXT_UNIT.matcher(text);
    while (unit.region(at, text.length()).lookingAt()) {
      total = total.add(number(unit.group(1)).multiply(SECONDS.get(unit.group(2))));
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
