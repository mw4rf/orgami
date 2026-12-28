package orgami.orgcore.text;

import java.util.Arrays;
import java.util.Objects;

/**
 * The text of a file, immutable, exactly as decoded, with an index of its lines.
 *
 * <p>Nothing is normalised: line terminators, a byte order mark and a missing final newline are
 * kept (plan/SAFETY.md §2). Any string is accepted, unpaired surrogates included.
 *
 * <p>A line ends with {@code \n} or {@code \r\n}, and the terminator belongs to the line. A {@code
 * \r} that no {@code \n} follows is an ordinary character. The lines tile the text and none is
 * empty: a text that ends with a newline has no additional last line, and the empty text has no
 * line. Lines are numbered from 0.
 */
public final class SourceText {
  private final String text;

  /** Offset of the start of each line, followed by the length of the text. */
  private final int[] lineBounds;

  private SourceText(String text, int[] lineBounds) {
    this.text = text;
    this.lineBounds = lineBounds;
  }

  public static SourceText of(String text) {
    Objects.requireNonNull(text);
    int[] bounds = new int[16];
    int lines = 0;
    int start = 0;
    while (start < text.length()) {
      if (lines + 1 == bounds.length) {
        bounds = Arrays.copyOf(bounds, bounds.length * 2);
      }
      bounds[lines++] = start;
      int newline = text.indexOf('\n', start);
      start = newline < 0 ? text.length() : newline + 1;
    }
    bounds[lines] = text.length();
    return new SourceText(text, Arrays.copyOf(bounds, lines + 1));
  }

  /** Returns the whole text, equal to the string this object was made from. */
  public String text() {
    return text;
  }

  public String text(Span span) {
    return text.substring(span.start(), span.end());
  }

  public int length() {
    return text.length();
  }

  public char charAt(int offset) {
    return text.charAt(offset);
  }

  public int lineCount() {
    return lineBounds.length - 1;
  }

  public int lineStart(int line) {
    Objects.checkIndex(line, lineCount());
    return lineBounds[line];
  }

  /** Returns the offset after the terminator of the line, which is the start of the next line. */
  public int lineEnd(int line) {
    Objects.checkIndex(line, lineCount());
    return lineBounds[line + 1];
  }

  /** Returns the offset of the terminator of the line, or the end of the text if it has none. */
  public int lineContentEnd(int line) {
    int start = lineStart(line);
    int end = lineEnd(line);
    if (text.charAt(end - 1) != '\n') {
      return end;
    }
    end--;
    return end > start && text.charAt(end - 1) == '\r' ? end - 1 : end;
  }

  /** Returns the span of a line, terminator included. */
  public Span lineSpan(int line) {
    return new Span(lineStart(line), lineEnd(line));
  }

  /**
   * Returns the position of an offset from 0 to {@link #length()}. The end of a text that is empty
   * or ends with a newline is column 0 of line {@link #lineCount()}, where a next line would start.
   */
  public TextPosition positionAt(int offset) {
    Objects.checkIndex(offset, text.length() + 1);
    if (offset == text.length() && endsWithNewlineOrEmpty()) {
      return new TextPosition(lineCount(), 0);
    }
    int found = Arrays.binarySearch(lineBounds, 0, lineCount(), offset);
    int line = found >= 0 ? found : -found - 2;
    return new TextPosition(line, offset - lineBounds[line]);
  }

  /**
   * Inverse of {@link #positionAt}.
   *
   * @throws IndexOutOfBoundsException if no offset has this position
   */
  public int offsetOf(TextPosition position) {
    if (position.line() == lineCount() && position.column() == 0 && endsWithNewlineOrEmpty()) {
      return text.length();
    }
    int start = lineStart(position.line());
    int end = lineEnd(position.line());
    boolean open = end == text.length() && !endsWithNewlineOrEmpty();
    return start + Objects.checkIndex(position.column(), end - start + (open ? 1 : 0));
  }

  /** Counts the line terminators. Runs in time linear in the text. */
  public LineEndings lineEndings() {
    int lineFeeds = 0;
    int carriageReturnLineFeeds = 0;
    for (int line = 0; line < lineCount(); line++) {
      switch (lineEnd(line) - lineContentEnd(line)) {
        case 1 -> lineFeeds++;
        case 2 -> carriageReturnLineFeeds++;
        default -> {}
      }
    }
    int carriageReturns = 0;
    for (int at = text.indexOf('\r'); at >= 0; at = text.indexOf('\r', at + 1)) {
      carriageReturns++;
    }
    return new LineEndings(
        lineFeeds,
        carriageReturnLineFeeds,
        carriageReturns - carriageReturnLineFeeds,
        text.endsWith("\n"));
  }

  private boolean endsWithNewlineOrEmpty() {
    return text.isEmpty() || text.charAt(text.length() - 1) == '\n';
  }

  /** Two source texts are equal when their characters are. */
  @Override
  public boolean equals(Object other) {
    return other instanceof SourceText that && text.equals(that.text);
  }

  @Override
  public int hashCode() {
    return text.hashCode();
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "SourceText[length=" + text.length() + ", lines=" + lineCount() + "]";
  }
}
