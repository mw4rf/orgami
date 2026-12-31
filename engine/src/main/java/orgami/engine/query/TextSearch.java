package orgami.engine.query;

import java.text.Normalizer;
import java.util.regex.Pattern;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.preferences.SearchPreferences.LetterCase;

/**
 * Looks for a text of a query, as the preferences want capitals and accents to count. A text that
 * the search does not have to read without its accents is not copied. Immutable.
 */
final class TextSearch {
  private static final Pattern MARKS = Pattern.compile("\\p{M}+");

  private final String wanted;
  private final boolean ignoreCase;
  private final boolean ignoreAccents;

  TextSearch(String wanted, SearchPreferences preferences) {
    String bare = withoutAccents(wanted);
    // Accents alone are what is sought.
    this.ignoreAccents = preferences.ignoreAccents() && !bare.isEmpty();
    this.wanted = ignoreAccents ? bare : wanted;
    this.ignoreCase =
        preferences.letterCase() == LetterCase.IGNORE
            || preferences.letterCase() == LetterCase.SMART
                && wanted.codePoints().noneMatch(Character::isUpperCase);
  }

  /** Returns whether a text contains the one that is sought, which is not empty or is in all. */
  boolean isIn(String text) {
    return isIn(text, 0, text.length());
  }

  /** Returns whether a part of a text contains the one that is sought. */
  boolean isIn(String text, int start, int end) {
    if (ignoreAccents && !isAscii(text, start, end)) {
      String bare = withoutAccents(text.substring(start, end));
      return contains(bare, 0, bare.length());
    }
    return contains(text, start, end);
  }

  private boolean contains(String text, int start, int end) {
    return ignoreCase
        ? contains(text, start, end, wanted)
        : end - start >= wanted.length() && text.indexOf(wanted, start, end) >= 0;
  }

  /** Returns whether a part of a text contains another text, whatever the letter case of both. */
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

  private static boolean isAscii(String text, int start, int end) {
    for (int at = start; at < end; at++) {
      if (text.charAt(at) >= 0x80) {
        return false;
      }
    }
    return true;
  }

  private static String withoutAccents(String text) {
    return MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
  }
}
