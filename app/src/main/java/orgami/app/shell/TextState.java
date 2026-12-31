package orgami.app.shell;

/**
 * Whether the file has the text that is open in the note editor.
 *
 * @param reason why it could not be saved, for the user; empty unless it is {@link Kind#NOT_SAVED}
 */
record TextState(Kind kind, String reason) {
  /** No text is open, or that of a note which is not there yet. */
  static final TextState NONE = new TextState(Kind.NONE, "");

  static final TextState SAVED = new TextState(Kind.SAVED, "");
  static final TextState MODIFIED = new TextState(Kind.MODIFIED, "");

  enum Kind {
    NONE,
    SAVED,
    /** Something is typed that is not saved yet. */
    MODIFIED,
    /** What is typed could not be saved, or cannot be. */
    NOT_SAVED
  }

  static TextState notSaved(String reason) {
    return new TextState(Kind.NOT_SAVED, reason);
  }
}
