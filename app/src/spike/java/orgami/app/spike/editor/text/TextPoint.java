package orgami.app.spike.editor.text;

import java.util.Comparator;

/** A place between two characters of a document: line and column, from 0, in UTF-16 units. */
public record TextPoint(int line, int column) implements Comparable<TextPoint> {
  public static final TextPoint START = new TextPoint(0, 0);

  private static final Comparator<TextPoint> ORDER =
      Comparator.comparingInt(TextPoint::line).thenComparingInt(TextPoint::column);

  @Override
  public int compareTo(TextPoint other) {
    return ORDER.compare(this, other);
  }

  /** Where a text inserted here ends. */
  public TextPoint after(String text) {
    int lastBreak = text.lastIndexOf('\n');
    if (lastBreak < 0) {
      return new TextPoint(line, column + text.length());
    }
    int breaks = (int) text.chars().filter(c -> c == '\n').count();
    return new TextPoint(line + breaks, text.length() - lastBreak - 1);
  }
}
