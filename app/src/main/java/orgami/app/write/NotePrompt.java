package orgami.app.write;

import java.util.Optional;
import java.util.function.Consumer;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Outcome.Question;

/** Asks the user for a note, on the JavaFX Application Thread. */
@FunctionalInterface
public interface NotePrompt {
  /**
   * Asks, and returns at once.
   *
   * @param answer to be called once with what the user says; with nothing if the change is given up
   */
  void ask(Question question, SelectedEntry entry, Consumer<Optional<NoteInput>> answer);
}
