package orgami.app.editor;

import java.util.List;
import orgami.app.editor.LineStyler.StyledRange;

/**
 * What an input method is composing: displayed at the caret, never in the document nor in the undo
 * history before it is committed.
 *
 * @param caret place of the caret in the text
 * @param ranges the clauses of the text
 */
record Composition(String text, int caret, List<StyledRange> ranges) {
  static final Composition NONE = new Composition("", 0, List.of());

  boolean isEmpty() {
    return text.isEmpty();
  }

  /** Without the text, which never goes to a log. */
  @Override
  public String toString() {
    return "Composition[length=" + text.length() + "]";
  }
}
