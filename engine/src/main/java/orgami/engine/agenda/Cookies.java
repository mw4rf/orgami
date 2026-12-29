package orgami.engine.agenda;

import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The cookies of a timestamp, searched in its text: the first one counts, whichever date of a range
 * has it.
 */
final class Cookies {
  private static final Pattern DELAY =
      Pattern.compile("-([0-9]{1,9})([hdwmy])(?=$|>| )", Pattern.MULTILINE);

  private Cookies() {}

  /** Returns the number of days of a warning period or a delay. A month has 30 of them. */
  static OptionalInt delayDays(String text) {
    Matcher delay = DELAY.matcher(text);
    if (!delay.find()) {
      return OptionalInt.empty();
    }
    double days =
        switch (delay.group(2)) {
          case "h" -> 0.041667;
          case "d" -> 1;
          case "w" -> 7;
          case "m" -> 30.4;
          default -> 365.25;
        };
    return OptionalInt.of((int) Math.floor(Integer.parseInt(delay.group(1)) * days));
  }
}
