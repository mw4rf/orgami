package orgami.orgcore.text;

/**
 * A place in a {@link SourceText}. Both numbers start at 0; the column counts UTF-16 units from the
 * start of the line.
 */
public record TextPosition(int line, int column) {
  public TextPosition {
    if (line < 0 || column < 0) {
      throw new IllegalArgumentException("not a position: " + line + ":" + column);
    }
  }
}
