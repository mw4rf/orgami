package orgami.engine.links;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.Span;

/**
 * Finds a title in a text, as whole words: no letter and no digit is directly before or after it.
 * Letter case does not matter, nor whether accents are composed; an accent that is missing makes
 * another word. Any blanks stand for any others, the end of a line included. Immutable.
 */
final class TitleWords {
  /** How many letters and digits a title has at least. */
  static final int SHORTEST = 3;

  private static final String BLANK = " ";

  /** The letters of the title with their marks, each in one form; {@link #BLANK} between words. */
  private final List<String> letters;

  private TitleWords(List<String> letters) {
    this.letters = letters;
  }

  /** Returns what finds a title; nothing if it is too short to be looked for. */
  static Optional<TitleWords> of(String title) {
    List<String> letters = new ArrayList<>();
    int counted = 0;
    for (int at = 0; at < title.length(); ) {
      if (OrgCharacters.isWhitespace(title.charAt(at))) {
        if (!letters.isEmpty() && !letters.getLast().equals(BLANK)) {
          letters.add(BLANK);
        }
        at++;
        continue;
      }
      int end = letterEnd(title, at);
      counted += Character.isLetterOrDigit(title.codePointAt(at)) ? 1 : 0;
      letters.add(folded(title.substring(at, end)));
      at = end;
    }
    if (!letters.isEmpty() && letters.getLast().equals(BLANK)) {
      letters.removeLast();
    }
    return counted < SHORTEST ? Optional.empty() : Optional.of(new TitleWords(letters));
  }

  /** Returns every place of the title in a text, in its order; two may share a part of it. */
  List<Span> in(String text) {
    List<Span> found = new ArrayList<>();
    boolean inWord = false;
    for (int at = 0; at < text.length(); ) {
      int c = text.codePointAt(at);
      if (!inWord) {
        int end = end(text, at);
        if (end >= 0) {
          found.add(new Span(at, end));
        }
      }
      inWord = isInWord(c);
      at += Character.charCount(c);
    }
    return found;
  }

  /** Returns the end of the title that starts at an offset, or -1. */
  private int end(String text, int start) {
    int at = start;
    for (String letter : letters) {
      if (at == text.length()) {
        return -1;
      }
      char c = text.charAt(at);
      if (letter.equals(BLANK)) {
        if (!OrgCharacters.isWhitespace(c)) {
          return -1;
        }
        while (at < text.length() && OrgCharacters.isWhitespace(text.charAt(at))) {
          at++;
        }
        continue;
      }
      int end = letterEnd(text, at);
      if (end == at + 1 && c < 0x80) {
        // Nothing to make, as almost every place of a text ends here.
        if (letter.length() != 1 || letter.charAt(0) != lower(c)) {
          return -1;
        }
      } else if (!folded(text.substring(at, end)).equals(letter)) {
        return -1;
      }
      at = end;
    }
    return at < text.length() && isInWord(text.codePointAt(at)) ? -1 : at;
  }

  private static char lower(char c) {
    return c >= 'A' && c <= 'Z' ? (char) (c + 'a' - 'A') : c;
  }

  /** Returns where a character ends with the marks and the parts of a syllable that follow it. */
  private static int letterEnd(String text, int start) {
    int at = start + Character.charCount(text.codePointAt(start));
    while (at < text.length()) {
      int c = text.codePointAt(at);
      if (c < 0x300 || !isMark(c) && !(c >= 0x1160 && c <= 0x11FF)) {
        break;
      }
      at += Character.charCount(c);
    }
    return at;
  }

  private static String folded(String letter) {
    String composed = Normalizer.normalize(letter, Normalizer.Form.NFC);
    // Another letter case may have its accents composed otherwise.
    return Normalizer.normalize(OrgCharacters.foldCase(composed), Normalizer.Form.NFC);
  }

  private static boolean isInWord(int c) {
    return Character.isLetterOrDigit(c) || c >= 0x300 && isMark(c);
  }

  private static boolean isMark(int c) {
    return switch (Character.getType(c)) {
      case Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK ->
          true;
      default -> false;
    };
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "TitleWords[length=" + letters.size() + "]";
  }
}
