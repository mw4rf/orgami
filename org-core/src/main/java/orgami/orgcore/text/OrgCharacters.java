package orgami.orgcore.text;

/** The classes of characters that decide where Org sees a name, a word or a space. */
public final class OrgCharacters {
  private OrgCharacters() {}

  /** Returns whether a character is a space or a tab, the only ones that Org skips in a line. */
  public static boolean isBlank(char c) {
    return c == ' ' || c == '\t';
  }

  /**
   * Returns whether a character is white space for Emacs, which ends a key or a URL. A no-break
   * space is; a vertical tab is not.
   *
   * <p>Verify: probed with Org 9.8.7 for the characters of the test, not yet an oracle case.
   */
  public static boolean isWhitespace(char c) {
    return switch (c) {
      case '\t', '\n', '\f', '\r', '\u200B' -> true;
      default -> c >= ' ' && Character.isSpaceChar(c);
    };
  }

  /**
   * Returns whether a code point is part of a word for Emacs in an Org buffer. The names of drawers
   * and the labels of footnotes are made of them, and of {@code -} and {@code _}.
   *
   * <p>Verify: the syntax table of Org mode decides, character by character. This is its content
   * for ASCII and an approximation beyond: letters, marks, digits, three superscripts, the middle
   * dot and the symbols outside the basic plane, such as emoji. Probed with Org 9.8.7 for the
   * characters of the test; the oracle case {@code syntax/drawers.org} settles {@code .} and
   * {@code @}, which are not.
   */
  public static boolean isWord(int c) {
    if (c < 0x80) {
      return c >= 'a' && c <= 'z'
          || c >= 'A' && c <= 'Z'
          || c >= '0' && c <= '9'
          || c == '\''
          || c == '$'
          || c == '%';
    }
    return switch (c) {
      case '\u00AA', '\u00BA' -> false;
      case '\u00B2', '\u00B3', '\u00B9', '\u00B7' -> true;
      default ->
          switch (Character.getType(c)) {
            case Character.UPPERCASE_LETTER,
                Character.LOWERCASE_LETTER,
                Character.TITLECASE_LETTER,
                Character.MODIFIER_LETTER,
                Character.OTHER_LETTER,
                Character.LETTER_NUMBER,
                Character.DECIMAL_DIGIT_NUMBER,
                Character.NON_SPACING_MARK,
                Character.COMBINING_SPACING_MARK,
                Character.ENCLOSING_MARK ->
                true;
            case Character.OTHER_SYMBOL -> Character.isSupplementaryCodePoint(c);
            default -> false;
          };
    };
  }

  /**
   * Returns whether a word that Org knows, in ASCII, is at an offset, whatever its letter case.
   * Only the letters of ASCII are alike: for Emacs the long s is no {@code s}, nor the Kelvin sign
   * a {@code k}, unlike {@link String#regionMatches(boolean, int, String, int, int)} (harness test
   * {@code letter-case-of-other-characters}).
   */
  public static boolean startsWithIgnoringCase(String text, int offset, String word) {
    if (offset < 0 || offset + word.length() > text.length()) {
      return false;
    }
    for (int i = 0; i < word.length(); i++) {
      if (foldAscii(text.charAt(offset + i)) != foldAscii(word.charAt(i))) {
        return false;
      }
    }
    return true;
  }

  private static int foldAscii(int c) {
    return c >= 'A' && c <= 'Z' ? c + 'a' - 'A' : c;
  }

  /**
   * Returns a name in a form that is equal for two names that differ in letter case only, for
   * Emacs. ASCII letters are in lower case; no other character becomes one of them.
   */
  public static String foldCase(String name) {
    return name.codePoints()
        .map(OrgCharacters::foldCase)
        .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
        .toString();
  }

  private static int foldCase(int c) {
    if (c < 0x80) {
      return foldAscii(c);
    }
    // By way of the capital, so that the two forms of the small sigma are alike.
    int folded = Character.toLowerCase(Character.toUpperCase(c));
    return folded < 0x80 ? c : folded;
  }

  /**
   * Returns the end of the name that starts at an offset: a run of word characters, {@code -} and
   * {@code _}. It is the offset itself when there is none.
   */
  public static int nameEnd(String text, int start, int limit) {
    int at = start;
    while (at < limit) {
      int c = text.codePointAt(at);
      if (c != '-' && c != '_' && !isWord(c)) {
        break;
      }
      at += Character.charCount(c);
    }
    return Math.min(at, limit);
  }
}
