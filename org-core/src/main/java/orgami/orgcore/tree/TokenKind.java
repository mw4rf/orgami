package orgami.orgcore.tree;

/** What a {@link Token} is in the line that contains it. */
public enum TokenKind {
  /** U+FEFF at the start of the file. */
  BYTE_ORDER_MARK,
  /** The stars of a headline. */
  STARS,
  /** The task keyword of a headline. */
  TODO_KEYWORD,
  /** A priority cookie in first position, brackets included. */
  PRIORITY,
  /** The word that comments an entry out. */
  COMMENT_KEYWORD,
  /** The title of a headline, without the space around it. */
  TITLE,
  /** The tag group of a headline, outer colons included. */
  TAGS,
  /** The name in a planning pair. */
  PLANNING_KEYWORD,
  /** The name of a drawer or a block, the label of a footnote. */
  NAME,
  /** The key of a property or of a keyword line. */
  KEY,
  /** The value of a property or of a keyword line, what follows the name of a block. */
  VALUE,
  /** Punctuation that gives a line its shape, such as the colons around the name of a drawer. */
  DELIMITER,
  /** The bullet of a list item. */
  BULLET,
  /** The counter that sets the number of a list item, brackets included. */
  COUNTER,

  /** The checkbox of a list item, brackets included. */
  CHECKBOX,
  /** The term of a description item, before {@code ::}. */
  TERM,

  /** Text without a more precise kind. */
  TEXT,
  /** Spaces and tabs between two other tokens, or before the first one. */
  WHITESPACE,
  /** Spaces and tabs at the end of a line. */
  TRAILING_WHITESPACE,
  /** The terminator of a line. */
  LINE_END
}
