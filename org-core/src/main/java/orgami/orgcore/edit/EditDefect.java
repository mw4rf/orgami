package orgami.orgcore.edit;

/**
 * Why a list of edits does not fit a text.
 *
 * @param edit index of the edit in its plan
 * @param offset where it goes wrong: in the text before the edits, or in the text after them for
 *     the kinds that say so
 */
public record EditDefect(Kind kind, int edit, int offset) {
  /** The ways an edit can be wrong for a text. */
  public enum Kind {
    /** The range ends after the end of the text. */
    OUT_OF_BOUNDS,
    /** A bound of the range is inside a character of two UTF-16 units. */
    SPLITS_CHARACTER,
    /** A bound of the range is between {@code \r} and {@code \n}. */
    SPLITS_LINE_ENDING,
    /** After the edits, a bound of the replacement is inside a character: offset after them. */
    JOINS_CHARACTER,
    /** After the edits, a bound of the replacement is inside {@code \r\n}: offset after them. */
    JOINS_LINE_ENDING
  }
}
