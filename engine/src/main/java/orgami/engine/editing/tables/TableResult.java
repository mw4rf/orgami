package orgami.engine.editing.tables;

import java.util.List;
import java.util.Objects;
import orgami.orgcore.edit.TextEdit;

/** What a {@link TableCommand} proposes for the text of the editor. */
public sealed interface TableResult {

  /**
   * The command does this.
   *
   * @param edits in the order of the text, without contact; none if only the caret moves
   * @param caret where the caret is afterwards, an offset in the new text; nothing is selected
   */
  record Edits(List<TextEdit> edits, int caret) implements TableResult {
    public Edits {
      edits = List.copyOf(edits);
      for (int i = 1; i < edits.size(); i++) {
        if (edits.get(i).start() <= edits.get(i - 1).end()) {
          throw new IllegalArgumentException("edits out of order");
        }
      }
      if (caret < 0) {
        throw new IllegalArgumentException("caret " + caret);
      }
    }
  }

  /** The caret is not where the command applies: the key does what it does elsewhere. */
  record NothingToDo() implements TableResult {}

  /**
   * The caret is in a table, and the command is not possible there. The text stays as it is.
   *
   * @param offset the place of the cause, in the text given
   */
  record Refused(TableRefusal reason, int offset) implements TableResult {
    public Refused {
      Objects.requireNonNull(reason);
    }
  }
}
