package orgami.app.note;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.Node;
import orgami.app.write.DateDraft;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Outcome.Question;
import orgami.engine.operations.When;

/**
 * What the commands of the text have to know from the window: the time, and what they ask the user.
 * An answer comes at most once, after the question has gone; none if the user gives up.
 */
public interface Questions {
  LocalDateTime now();

  /** Asks for the note that a change of state wants. */
  void askNote(Question question, String about, Consumer<NoteInput> answer);

  /** Asks whether to go on; the answer comes if so. */
  void confirm(Question question, String about, Runnable yes);

  /**
   * Asks for a date.
   *
   * @param old the one that is there, if there is one
   * @param place what to open it beside
   */
  void askDate(String about, Optional<DateDraft> old, Node place, Consumer<When> answer);

  /** Asks for the name of a new drawer. */
  void askDrawer(Consumer<String> answer);
}
