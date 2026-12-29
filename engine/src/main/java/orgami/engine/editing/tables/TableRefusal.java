package orgami.engine.editing.tables;

/** Why a {@link TableCommand} is not possible. */
public enum TableRefusal {
  /**
   * The table has formulas ({@code #+TBLFM:}), whose references Emacs would rewrite. orgami does
   * not: the change has to be made in Emacs.
   */
  TABLE_WITH_FORMULAS,
  /** The caret is before the first cell of its row, or after the last one. */
  NOT_IN_A_CELL,
  /** The caret is on a rule, and no row below it says which column is meant. */
  NO_ROW_BELOW,
  /** The row or the column is already the first or the last one. */
  AT_THE_EDGE,
  /** A line that starts with {@code |-} is a rule: Emacs would remove the text that it holds. */
  TEXT_IN_RULE,
  /**
   * How wide Emacs shows a cell is not known, because of a character, or of a link that ends in
   * another cell.
   */
  UNKNOWN_WIDTH,
  /** Emacs would take other lines than orgami for the table. */
  READ_DIFFERENTLY
}
