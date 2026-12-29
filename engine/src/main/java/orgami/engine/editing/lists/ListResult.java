package orgami.engine.editing.lists;

import java.util.List;
import java.util.Objects;
import orgami.orgcore.edit.TextEdit;

/** What a command answers. */
public sealed interface ListResult {
  /**
   * The text changes.
   *
   * @param edits at least one, in text order and apart from each other, with the offsets of the
   *     text before any of them
   * @param caret its place in the text after all of them
   */
  record Edits(List<TextEdit> edits, int caret) implements ListResult {
    public Edits {
      edits = List.copyOf(edits);
      if (edits.isEmpty() || caret < 0) {
        throw new IllegalArgumentException("edits=" + edits.size() + ", caret=" + caret);
      }
    }
  }

  /**
   * The command does not apply at the caret, or the text already is as it would leave it: the key
   * does what it does elsewhere.
   */
  record NothingToDo() implements ListResult {}

  /** The command applies, and is not carried out. */
  record Refused(ListRefusal reason) implements ListResult {
    public Refused {
      Objects.requireNonNull(reason);
    }
  }
}
