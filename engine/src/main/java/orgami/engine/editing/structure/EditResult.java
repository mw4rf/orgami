package orgami.engine.editing.structure;

import java.util.List;
import java.util.Objects;
import orgami.orgcore.edit.TextEdit;

/** What a command of the editor answers. */
public sealed interface EditResult {
  /**
   * The change. No text is given: a missing final newline is left to the operation that saves.
   *
   * @param edits for the text of the editor, in order and without overlap; two insertions at one
   *     place give their texts in the order of the list. Empty if only the caret moves.
   * @param selection in the text after the edits
   */
  record Edits(List<TextEdit> edits, Selection selection) implements EditResult {
    public Edits {
      edits = List.copyOf(edits);
      Objects.requireNonNull(selection);
    }

    /** Returns the text after the edits. */
    public String apply(String text) {
      StringBuilder result = new StringBuilder();
      int covered = 0;
      for (TextEdit edit : edits) {
        result.append(text, covered, edit.start()).append(edit.replacement());
        covered = edit.end();
      }
      return result.append(text, covered, text.length()).toString();
    }
  }

  /** The command does not apply there: the key has its other meaning. */
  record NothingToDo() implements EditResult {}

  /**
   * The command applies and is not possible.
   *
   * @param offset where in the text of the editor
   */
  record Refused(Obstacle reason, int offset) implements EditResult {
    public Refused {
      Objects.requireNonNull(reason);
    }
  }
}
