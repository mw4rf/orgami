package orgami.orgcore.text;

import java.util.Arrays;

/** The classes of characters that decide where Org sees a name, a word or a space. */
public final class OrgCharacters {
  /**
   * The characters beyond ASCII that are in no word. Emacs decides with a table rather than with a
   * property of Unicode: anything is part of a word but the punctuation and the symbols listed
   * there. The first of each pair is the start of a range, the second the character after its end.
   */
  private static final int[] WORD_BOUNDARIES = {
    0xA0, 0xA5, 0xA6, 0xB2, 0xB4, 0xB5, 0xB6, 0xB7, 0xB8, 0xB9,
    0xBA, 0xC0, 0xD7, 0xD8, 0xF7, 0xF8, 0x2C7, 0x2C8, 0x2C9, 0x2CA,
    0x2D0, 0x2D1, 0x2D8, 0x2DC, 0x2DD, 0x2DE, 0x384, 0x386, 0x5BE, 0x5BF,
    0x5C0, 0x5C1, 0x5C3, 0x5C4, 0x5C6, 0x5C7, 0xE2F, 0xE30, 0xE3F, 0xE40,
    0xE46, 0xE47, 0xE4F, 0xE50, 0xE5A, 0xE5C, 0xEAF, 0xEB0, 0xEC6, 0xEC7,
    0xF00, 0xF0C, 0xF0D, 0xF19, 0xF1A, 0xF20, 0xF34, 0xF35, 0xF36, 0xF37,
    0xF38, 0xF40, 0xF7F, 0xF80, 0xF85, 0xF86, 0xFBE, 0xFD0, 0x1361, 0x1369,
    0x1800, 0x180B, 0x2000, 0x2027, 0x202F, 0x2060, 0x207D, 0x207F, 0x208D, 0x208F,
    0x20AC, 0x20AD, 0x2103, 0x2104, 0x2109, 0x210A, 0x2116, 0x2117, 0x2121, 0x2123,
    0x2153, 0x2155, 0x215B, 0x215F, 0x2190, 0x2450, 0x2460, 0x246F, 0x2474, 0x24B6,
    0x2500, 0x254C, 0x2592, 0x2593, 0x25A0, 0x25A2, 0x25A3, 0x25AA, 0x25B2, 0x25B4,
    0x25B6, 0x25B8, 0x25BC, 0x25BE, 0x25C0, 0x25C2, 0x25C6, 0x25C9, 0x25CB, 0x25CC,
    0x25CE, 0x25D2, 0x25EF, 0x25F0, 0x2605, 0x2607, 0x260E, 0x2610, 0x261C, 0x261D,
    0x261E, 0x261F, 0x2640, 0x2641, 0x2642, 0x2643, 0x2660, 0x2662, 0x2663, 0x2666,
    0x2667, 0x266B, 0x266C, 0x266E, 0x266F, 0x2670, 0x2768, 0x276E, 0x2770, 0x2776,
    0x27E6, 0x27EC, 0x2983, 0x2999, 0x29FC, 0x29FE, 0x2A00, 0x2C00, 0x2E00, 0x2E80,
    0x3000, 0x3004, 0x3008, 0x301D, 0x30FB, 0x30FC, 0x3200, 0x321D, 0x3220, 0x322A,
    0x3260, 0x327C, 0x327E, 0x3280, 0x3380, 0x3385, 0x3388, 0x33CB, 0x33CF, 0x33D1,
    0x33D3, 0x33D4, 0x33D6, 0x33D7, 0x33D8, 0x33D9, 0x33DB, 0x33DE, 0xAADB, 0xAAE0,
    0xD800, 0xE000, 0xFD3E, 0xFD40, 0xFE35, 0xFE45, 0xFE59, 0xFE5F, 0xFF01, 0xFF10,
    0xFF1B, 0xFF21, 0xFF3B, 0xFF41, 0xFF5B, 0xFF66, 0xFFE0, 0xFFE4, 0xFFE5, 0xFFE6,
    0x11660, 0x1166D, 0x1FB00, 0x1FC00,
  };

  /** The blocks of the Latin script, first and last characters, and those of marks for any. */
  private static final int[][] LATIN_BLOCKS = {
    {0x0000, 0x024F},
    {0x02B0, 0x02E9},
    {0x02EC, 0x036F},
    {0x1AB0, 0x1AFF},
    {0x1DC0, 0x1EFF},
    {0x20D0, 0x20FF},
    {0x2C60, 0x2C7F},
    {0xA700, 0xA7FF},
    {0xAB30, 0xAB64},
    {0xAB66, 0xAB6F},
    {0xFB00, 0xFB06},
    {0x10780, 0x107BF},
    {0x1DF00, 0x1DFFF},
  };

  private OrgCharacters() {}

  /** Returns whether a character is a space or a tab, the only ones that Org skips in a line. */
  public static boolean isBlank(char c) {
    return c == ' ' || c == '\t';
  }

  /**
   * Returns whether a character is white space for Emacs, which ends a key or a URL (class {@code
   * space} of {@code oracle/cases/syntax/vocabulary.txt}). A no-break space is; a vertical tab and
   * a line separator are not.
   */
  public static boolean isWhitespace(char c) {
    return switch (c) {
      case '\t', '\n', '\f', '\r', ' ', '\u00A0', '\u202F', '\u205F', '\u3000' -> true;
      default -> c >= '\u2000' && c <= '\u200B';
    };
  }

  /**
   * Returns whether a code point is part of a word for Emacs in an Org buffer (class {@code word}
   * of {@code oracle/cases/syntax/vocabulary.txt}). The names of drawers and the labels of
   * footnotes are made of them, and of {@code -} and {@code _}.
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
    int at = Arrays.binarySearch(WORD_BOUNDARIES, c);
    // The offset of the last boundary that is c or before it, or -1.
    int boundary = at >= 0 ? at : -at - 2;
    return boundary % 2 != 0;
  }

  /**
   * Returns whether an ASCII letter after a code point goes on with its word (class {@code
   * before-letter} of {@code oracle/cases/syntax/vocabulary.txt}). Emacs starts a new word where
   * the script changes, so a link may follow a Chinese character directly but not an accented
   * letter. A mark belongs to the letter before it, whatever the script.
   */
  public static boolean joinsLetter(int c) {
    if (!isWord(c)) {
      return false;
    }
    for (int[] block : LATIN_BLOCKS) {
      if (c >= block[0] && c <= block[1]) {
        return true;
      }
    }
    return Character.getType(c) == Character.NON_SPACING_MARK;
  }

  /**
   * Returns whether a code point is a letter for Emacs (class {@code letter} of {@code
   * oracle/cases/syntax/vocabulary.txt}): marks and numbers made of letters are.
   */
  public static boolean isLetter(int c) {
    return Character.isLetter(c)
        || switch (Character.getType(c)) {
          case Character.NON_SPACING_MARK,
              Character.COMBINING_SPACING_MARK,
              Character.ENCLOSING_MARK,
              Character.LETTER_NUMBER ->
              true;
          default -> false;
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
