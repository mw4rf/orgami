package orgami.engine.toml;

/**
 * A place in a TOML text.
 *
 * @param line from 1; a line ends with a line feed
 * @param column from 1, counted in code points
 */
public record SourcePosition(int line, int column) {
  public static final SourcePosition START = new SourcePosition(1, 1);

  /** Returns the index in {@code text}, which must be the text the position was read from. */
  public int offsetIn(String text) {
    int lineStart = 0;
    for (int i = 1; i < line; i++) {
      lineStart = text.indexOf('\n', lineStart) + 1;
    }
    return text.offsetByCodePoints(lineStart, column - 1);
  }
}
