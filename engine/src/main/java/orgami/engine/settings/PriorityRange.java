package orgami.engine.settings;

import orgami.engine.preferences.PriorityPreferences;

/**
 * The range of the priority cookie in one file, in the numbers of Org: the code of a character, or
 * a number as it is. A smaller one is a higher priority.
 *
 * <p>A file may write anything in {@code #+PRIORITIES:}, so nothing is guaranteed about the three
 * numbers, not even their order.
 *
 * @param standard the priority of an entry without cookie
 */
public record PriorityRange(int highest, int lowest, int standard) {
  private static final int LONGEST_NUMBER = 9;

  static PriorityRange of(PriorityPreferences preferences) {
    return new PriorityRange(
        preferences.highest().value(),
        preferences.lowest().value(),
        preferences.standard().value());
  }

  /**
   * Returns the number of a priority as written, in a cookie without its brackets or in {@code
   * #+PRIORITIES:}. As in Org, digits win over the characters around them. A number of more than
   * nine digits stands for the largest of nine.
   *
   * @param text not empty
   */
  public static int read(String text) {
    int start = 0;
    while (start < text.length() && !isDigit(text.charAt(start))) {
      start++;
    }
    if (start == text.length()) {
      return text.codePointAt(0);
    }
    int end = start;
    while (end < text.length() && isDigit(text.charAt(end))) {
      end++;
    }
    while (start < end - 1 && text.charAt(start) == '0') {
      start++;
    }
    return end - start > LONGEST_NUMBER
        ? 999_999_999
        : Integer.parseInt(text.substring(start, end));
  }

  private static boolean isDigit(char c) {
    return c >= '0' && c <= '9';
  }

  /**
   * Returns the number by which Org sorts entries, the highest first: 1000 × (lowest − priority).
   * It is negative below the range and unbounded above it (oracle {@code agenda/priorities.org}).
   */
  public long sortValue(int priority) {
    return 1000L * ((long) lowest - priority);
  }
}
