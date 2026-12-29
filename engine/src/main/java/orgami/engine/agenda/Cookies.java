package orgami.engine.agenda;

import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The cookies of a timestamp, searched in its text: the first one counts, whichever date of a range
 * has it (oracle {@code agenda/repeaters-ranges.org}).
 */
final class Cookies {
  private static final Pattern DELAY =
      Pattern.compile("-([0-9]{1,9})([hdwmy])(?=$|>| )", Pattern.MULTILINE);
  private static final Pattern REPEATER = Pattern.compile("\\+([0-9]{1,9})([hdwmy])");

  /** In a plain timestamp only a repeater before the closing bracket counts. */
  private static final Pattern FINAL_REPEATER = Pattern.compile("\\+[0-9]+[hdwmy]>$");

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

  /** Returns the repetition of a scheduled date or a deadline. */
  static Optional<Repetition> repetition(DateText date, String text) {
    Matcher repeater = REPEATER.matcher(text);
    if (!repeater.find()) {
      return Optional.empty();
    }
    return Optional.of(
        new Repetition(date, Integer.parseInt(repeater.group(1)), repeater.group(2).charAt(0)));
  }

  /**
   * Returns the repetition of a timestamp that is not in a planning line. Emacs overlooks a
   * repeater that something follows, such as the limit of a habit or a warning.
   *
   * @param text with its brackets
   */
  static Optional<Repetition> plainRepetition(DateText date, String text) {
    return FINAL_REPEATER.matcher(text).find() ? repetition(date, text) : Optional.empty();
  }
}
