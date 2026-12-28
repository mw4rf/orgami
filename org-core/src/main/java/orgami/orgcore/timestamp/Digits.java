package orgami.orgcore.timestamp;

/** ASCII digits, the only ones that Org reads in a timestamp. */
final class Digits {
  /** Longest run that always fits in an int. */
  static final int MAX_RUN = 9;

  private Digits() {}

  static boolean isDigit(char c) {
    return c >= '0' && c <= '9';
  }

  /** Returns the number of digits from {@code start}, at most {@code end - start}. */
  static int count(String text, int start, int end) {
    int at = start;
    while (at < end && isDigit(text.charAt(at))) {
      at++;
    }
    return at - start;
  }

  /** Returns the value of a run of 1 to {@link #MAX_RUN} digits. */
  static int value(String text, int start, int end) {
    return Integer.parseInt(text, start, end, 10);
  }

  static void appendTwo(StringBuilder out, int value) {
    if (value < 10) {
      out.append('0');
    }
    out.append(value);
  }
}
