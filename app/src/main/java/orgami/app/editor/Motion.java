package orgami.app.editor;

/**
 * Where the caret can go from where it is. Back and forward follow the order of the text, not the
 * screen: in right-to-left text the caret goes back to the right.
 */
public enum Motion {
  CHARACTER_BACK,
  CHARACTER_FORWARD,
  /** To the start of the word, or of the one before. */
  WORD_BACK,
  /** To the end of the word, or of the next one. */
  WORD_FORWARD,
  /** To the ends of the line of the document, of which a wrapped line shows several rows. */
  LINE_START,
  LINE_END,
  /** The same; to those of the line before or after when it is there already. */
  LINE_BACK,
  LINE_FORWARD,
  /** To the ends of the line of the screen. */
  VISUAL_LINE_START,
  VISUAL_LINE_END,
  UP,
  DOWN,
  PAGE_UP,
  PAGE_DOWN,
  DOCUMENT_START,
  DOCUMENT_END
}
