package orgami.app.write;

import java.util.Optional;
import java.util.function.Consumer;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Outcome.Question;

/** Asks the user what a change must know, on the JavaFX Application Thread. It returns at once. */
public interface Prompt {
  /**
   * Asks for a note.
   *
   * @param answer to be called once with what the user says; with nothing if the change is given up
   */
  void askNote(Question question, SelectedEntry entry, Consumer<Optional<NoteInput>> answer);

  /**
   * Asks for a yes or a no.
   *
   * @param answer to be called once; no leaves the entry as it is
   */
  void confirm(Question question, SelectedEntry entry, Consumer<Boolean> answer);
}
