package orgami.app.model;

import java.util.ArrayList;
import java.util.List;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * How the lines that a paragraph has in the file make a text that flows: the one rule of the page
 * to read and of the page that is written, so that both have the same lines on the screen.
 *
 * <p>The end of a line is shown as {@link #JOIN}, and the blanks that the next line starts with are
 * not shown. A line that {@link #isBroken} ends on the screen too.
 */
public final class ParagraphLines {
  /** What the end of a line is shown as: one character, so that every place stays. */
  public static final char JOIN = ' ';

  /** What ends a line inside a paragraph. */
  public static final String BREAK = "\\\\";

  /** The most lines of one row of a page. */
  public static final int PART_LINES = 40;

  /** The most characters of one row, but for the end of the line that they are on. */
  public static final int PART_LENGTH = 6_000;

  /** Lists that are deeper are shown as they are written. */
  public static final int MAX_INDENT = 24;

  private ParagraphLines() {}

  /** Whether the text goes on in a new line after this one, given without what ends it. */
  public static boolean isBroken(String line) {
    return line.endsWith(BREAK);
  }

  /** Returns a span without the blanks at both ends. */
  public static Span stripped(SourceText source, Span span) {
    int start = span.start();
    int end = span.end();
    while (end > start && Character.isWhitespace(source.charAt(end - 1))) {
      end--;
    }
    while (start < end && Character.isWhitespace(source.charAt(start))) {
      start++;
    }
    return new Span(start, end);
  }

  /**
   * Cuts a long text at ends of lines, or at a space if a line is too long, so that no row of a
   * page is much higher than a window.
   *
   * @param span as {@link #stripped} gives it
   */
  public static List<Span> parts(SourceText source, Span span) {
    List<Span> parts = new ArrayList<>();
    int start = span.start();
    int lines = 0;
    int space = -1;
    for (int at = span.start(); at < span.end(); at++) {
      char character = source.charAt(at);
      if (character == '\n') {
        lines++;
      } else if (character == ' ') {
        space = at;
      }
      int cut = -1;
      if (character == '\n' && (lines == PART_LINES || at - start > PART_LENGTH / 2)) {
        cut = at + 1;
      } else if (at - start >= PART_LENGTH && !Character.isHighSurrogate(character)) {
        cut = space > start ? space + 1 : at + 1;
      }
      if (cut > 0 && cut < span.end()) {
        parts.add(new Span(start, cut));
        start = cut;
        lines = 0;
      }
    }
    if (start < span.end() || parts.isEmpty()) {
      parts.add(new Span(start, span.end()));
    }
    return parts;
  }
}
