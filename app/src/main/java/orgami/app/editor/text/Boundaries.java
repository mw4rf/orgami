package orgami.app.editor.text;

import java.text.BreakIterator;
import java.util.Locale;

/**
 * Where the caret may stop in a line: between grapheme clusters (an emoji with its modifiers, a
 * letter with its combining accents) and at the ends of words. Columns are in UTF-16 units.
 *
 * <p>Only the part of the line around the column is read, so a very long line costs no more than
 * another; a word longer than {@value #WINDOW} characters is cut.
 */
public final class Boundaries {
  private static final int WINDOW = 1_000;

  private Boundaries() {}

  /** The end of the cluster that begins at a column, or the end of the line. */
  public static int nextCluster(String line, int column) {
    if (column >= line.length() - 1) {
      return line.length();
    }
    if (isPlain(line.charAt(column)) && isPlain(line.charAt(column + 1))) {
      return column + 1;
    }
    int from = clusterStart(line, column);
    BreakIterator breaks = BreakIterator.getCharacterInstance(Locale.ROOT);
    breaks.setText(line.substring(from, wholePair(line, column + WINDOW)));
    return from + breaks.following(column - from);
  }

  /** The start of the cluster that ends at a column, or 0. */
  public static int previousCluster(String line, int column) {
    if (column <= 1) {
      return 0;
    }
    if (isPlain(line.charAt(column - 1))) {
      return column - 1;
    }
    int from = clusterStart(line, column - 1);
    BreakIterator breaks = BreakIterator.getCharacterInstance(Locale.ROOT);
    breaks.setText(line.substring(from, column));
    return from + breaks.preceding(column - from);
  }

  /** The column itself, or the start of the cluster that it is inside of. */
  public static int snap(String line, int column) {
    if (column <= 0 || column >= line.length() || isPlain(line.charAt(column))) {
      return Math.clamp(column, 0, line.length());
    }
    int from = clusterStart(line, column);
    BreakIterator breaks = BreakIterator.getCharacterInstance(Locale.ROOT);
    breaks.setText(line.substring(from, wholePair(line, column + WINDOW)));
    return breaks.isBoundary(column - from) ? column : from + breaks.preceding(column - from);
  }

  /** The column itself, or the end of the cluster that it is inside of. */
  public static int snapForward(String line, int column) {
    int start = snap(line, column);
    return start == column || start == line.length() ? start : nextCluster(line, start);
  }

  /** A place before the column where a cluster surely begins, as near as can be told cheaply. */
  private static int clusterStart(String line, int column) {
    int limit = Math.max(0, column - WINDOW);
    int at = column;
    while (at > limit && !isPlain(line.charAt(at))) {
      at--;
    }
    if (at == 0 || isPlain(line.charAt(at))) {
      return at;
    }
    at = wholePair(line, at);
    // Two letters make a flag: only the start of a run of them tells which two.
    while (at > 0 && isFlagLetter(line.codePointBefore(at))) {
      at -= 2;
    }
    return at;
  }

  /** The column, or the one after it if it is between the two halves of a character. */
  private static int wholePair(String line, int column) {
    if (column >= line.length()) {
      return line.length();
    }
    boolean inside =
        column > 0
            && Character.isLowSurrogate(line.charAt(column))
            && Character.isHighSurrogate(line.charAt(column - 1));
    return inside ? column + 1 : column;
  }

  private static boolean isFlagLetter(int character) {
    return character >= 0x1F1E6 && character <= 0x1F1FF;
  }

  /** Whether a character always begins a cluster. */
  private static boolean isPlain(char c) {
    return c >= ' ' && c <= '~';
  }

  /** The end of the word at the column or after it, or -1 if there is none. */
  public static int wordEnd(String line, int column) {
    int at = column;
    while (at < line.length()) {
      int character = line.codePointAt(at);
      if (Character.isLetterOrDigit(character)) {
        return wordAt(line, at).end();
      }
      at += Character.charCount(character);
    }
    return -1;
  }

  /** The start of the word at the column or before it, or -1 if there is none. */
  public static int wordStart(String line, int column) {
    int at = column;
    while (at > 0) {
      int character = line.codePointBefore(at);
      at -= Character.charCount(character);
      if (Character.isLetterOrDigit(character)) {
        return wordAt(line, at).start();
      }
    }
    return -1;
  }

  /** Columns of a line. */
  public record Range(int start, int end) {}

  /**
   * What a double click selects: the word, the blanks or the sign at a column; the last one for the
   * end of the line.
   */
  public static Range wordAt(String line, int column) {
    if (line.isEmpty()) {
      return new Range(0, 0);
    }
    int at = Math.clamp(column, 0, line.length() - 1);
    if (isBlank(line.charAt(at))) {
      int start = at;
      int end = at + 1;
      while (start > 0 && isBlank(line.charAt(start - 1))) {
        start--;
      }
      while (end < line.length() && isBlank(line.charAt(end))) {
        end++;
      }
      return new Range(start, end);
    }
    int from = at;
    int to = at + 1;
    while (from > 0 && at - from < WINDOW && !isBlank(line.charAt(from - 1))) {
      from--;
    }
    while (to < line.length() && to - at < WINDOW && !isBlank(line.charAt(to))) {
      to++;
    }
    BreakIterator breaks = BreakIterator.getWordInstance(Locale.ROOT);
    from = wholePair(line, from);
    to = wholePair(line, to);
    breaks.setText(line.substring(from, to));
    int end = breaks.following(at - from);
    return new Range(from + breaks.previous(), from + end);
  }

  private static boolean isBlank(char c) {
    return c == ' ' || c == '\t';
  }
}
