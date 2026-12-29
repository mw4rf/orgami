package orgami.app.editor.text;

/** What an edit is for the undo history: edits of one kind that follow each other are joined. */
public enum EditKind {
  TYPING,
  ERASING_BACK,
  ERASING_FORWARD,
  /** Never joined: a line break, a paste, a cut, a command. */
  OTHER
}
