package orgami.orgcore.text;

/**
 * The line terminators found in a text, as they are written. In a text of style {@link Style#MIXED}
 * the {@code \r} before a {@code \n} is read as a character of the line, see {@link SourceText}.
 *
 * @param lineFeeds number of lines ended by {@code \n} alone
 * @param carriageReturnLineFeeds number of lines ended by {@code \r\n}
 * @param loneCarriageReturns number of {@code \r} without {@code \n}, which end no line
 * @param finalNewline whether the last line has a terminator; false for the empty text
 */
public record LineEndings(
    int lineFeeds, int carriageReturnLineFeeds, int loneCarriageReturns, boolean finalNewline) {

  /** What the terminated lines of a text have in common. */
  public enum Style {
    /** No line has a terminator. */
    NONE,
    LF,
    CRLF,
    MIXED
  }

  public Style style() {
    if (lineFeeds > 0 && carriageReturnLineFeeds > 0) {
      return Style.MIXED;
    }
    if (carriageReturnLineFeeds > 0) {
      return Style.CRLF;
    }
    return lineFeeds > 0 ? Style.LF : Style.NONE;
  }
}
