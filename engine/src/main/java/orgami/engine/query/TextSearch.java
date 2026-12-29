package orgami.engine.query;

/** Looks for a text whatever its letter case, without a copy of the text searched. */
final class TextSearch {
  private TextSearch() {}

  /** Returns whether a part of a text contains another text, which is not empty or matches. */
  static boolean contains(String text, int start, int end, String wanted) {
    if (wanted.isEmpty()) {
      return true;
    }
    char lower = Character.toLowerCase(wanted.charAt(0));
    char upper = Character.toUpperCase(wanted.charAt(0));
    int last = end - wanted.length();
    for (int at = start; at <= last; at++) {
      char c = text.charAt(at);
      // As regionMatches does, which compares in both cases.
      boolean first = c == lower || c == upper || Character.toLowerCase(c) == lower;
      if (first && text.regionMatches(true, at, wanted, 0, wanted.length())) {
        return true;
      }
    }
    return false;
  }
}
