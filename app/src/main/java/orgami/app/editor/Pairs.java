package orgami.app.editor;

/**
 * The brackets and quotation marks that are typed in pairs, and where. What Org writes around an
 * emphasis is not among them: a star or a slash is as often alone.
 */
final class Pairs {
  private static final String OPENING = "([{\"";
  private static final String CLOSING = ")]}\"";

  private Pairs() {}

  /** Returns what closes a character, or nothing if it opens nothing. */
  static String closing(String typed) {
    int pair = typed.length() == 1 ? OPENING.indexOf(typed) : -1;
    return pair < 0 ? "" : CLOSING.substring(pair, pair + 1);
  }

  /**
   * Whether a character that is typed brings its closing one: not before a word or before the same
   * character, which it is rather to go around; nor for a quotation mark after a word, or one that
   * ends a quotation of the line.
   */
  static boolean opens(String typed, String line, int column) {
    if (closing(typed).isEmpty()) {
      return false;
    }
    if (column < line.length()
        && (line.startsWith(typed, column)
            || Character.isLetterOrDigit(line.codePointAt(column)))) {
      return false;
    }
    return !typed.equals("\"")
        || column == 0
        || !Character.isLetterOrDigit(line.codePointBefore(column))
            && line.substring(0, column).chars().filter(c -> c == '"').count() % 2 == 0;
  }

  /** Whether a character that is typed is the closing one that comes next. */
  static boolean stepsOver(String typed, String line, int column) {
    return typed.length() == 1 && CLOSING.contains(typed) && line.startsWith(typed, column);
  }

  /** Whether a place is between two characters of a pair with nothing in it. */
  static boolean isBetween(String line, int column) {
    return column > 0
        && column < line.length()
        && !closing(line.substring(column - 1, column)).isEmpty()
        && line.startsWith(closing(line.substring(column - 1, column)), column);
  }
}
