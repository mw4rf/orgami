package orgami.engine.operations;

import java.util.Objects;

/** What the user has said when a change wants a note. */
public sealed interface NoteInput {
  /** Nothing yet: an operation that wants a note asks for it. */
  record Unasked() implements NoteInput {}

  /** No note. The change is made without the record that the note was for. */
  record Cancelled() implements NoteInput {}

  /**
   * The note.
   *
   * @param text possibly empty, and then the record is made without text
   */
  record Text(String text) implements NoteInput {
    public Text {
      Objects.requireNonNull(text);
    }

    /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Text[length=" + text.length() + "]";
    }
  }
}
