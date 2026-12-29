package orgami.app.note;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import orgami.engine.editing.structure.Selection;
import orgami.engine.operations.Outcome;
import orgami.orgcore.edit.TextEdit;

/** What a command answers for the text of the editor, whichever part of the engine it is of. */
sealed interface Answer {
  /**
   * @param edits for the text that was given, in order and apart; none if only the caret moves
   * @param selection in the text after them
   */
  record Edits(List<TextEdit> edits, Selection selection) implements Answer {
    public Edits {
      edits = List.copyOf(edits);
      Objects.requireNonNull(selection);
    }

    /** Describes the size only: the edits hold file content (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Edits[" + edits.size() + "]";
    }
  }

  /** It does not apply there. */
  record NothingToDo() implements Answer {}

  /**
   * It applies and is not possible.
   *
   * @param message the key of the reason
   */
  record Refused(String message) implements Answer {}

  /** The user has to answer first. */
  record Asks(Outcome.Question question) implements Answer {}

  /** Tries another command where this one does not apply. */
  default Answer or(Supplier<Answer> other) {
    return this instanceof NothingToDo ? other.get() : this;
  }
}
