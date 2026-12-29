package orgami.app.calendar;

import java.util.Optional;
import java.util.function.Consumer;
import orgami.app.write.Change;
import orgami.app.write.SelectedEntry;

/**
 * What a calendar needs from outside to change the dates that it shows, on the JavaFX Application
 * Thread. Behind it is the {@link orgami.app.write.Writer}; a calendar makes no write by itself.
 */
public interface CalendarChanges {
  /**
   * Returns why nothing of an entry can be changed now, in words for the user: its file is
   * read-only, or writes are stopped. Empty if it can. It is asked before a drag starts and when an
   * entry is selected, and must answer at once.
   */
  Optional<String> obstacle(SelectedEntry entry);

  /**
   * Makes a change.
   *
   * @param done to be called once with what became of it, not before the session has the state that
   *     holds it
   */
  void submit(Change change, Consumer<Result> done);

  /** What became of a change. */
  sealed interface Result {
    /** The file has it. The entry stays where it was dropped until the calendar shows the file. */
    record Written() implements Result {}

    /** The file already was like that, or the user gave the change up: there is nothing to say. */
    record Nothing() implements Result {}

    /**
     * It was not made.
     *
     * @param text why, in words for the user
     */
    record Refused(String text) implements Result {}
  }
}
