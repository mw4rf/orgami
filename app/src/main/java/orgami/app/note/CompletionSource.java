package orgami.app.note;

import java.util.List;
import java.util.function.BooleanSupplier;
import orgami.app.note.LinkCommands.Place;

/**
 * Something that a link which is typed in the text may lead to: the notes, the headings. The list
 * under the caret asks each of its sources, in their order, and knows nothing else of them: another
 * kind of place is another source (see {@link OrgEditor#setCompletion}).
 */
@FunctionalInterface
public interface CompletionSource {
  /** Looks for suggestions. Runs in the background. */
  @FunctionalInterface
  interface Search {
    /**
     * Returns the best ones, the best one first.
     *
     * @param limit how many at most
     */
    List<Suggestion> find(int limit);
  }

  /** What becomes of a suggestion that the user takes. */
  @FunctionalInterface
  interface Action {
    /**
     * Writes a link in the place of what is typed. On the JavaFX Application Thread.
     *
     * @param passage what is open in the editor
     * @param unsaved whether what is typed is not in the file, when this is asked
     */
    void take(Passage passage, BooleanSupplier unsaved, Place place);
  }

  /**
   * A line of the list.
   *
   * @param label the name of what the link would lead to
   * @param detail where it is; may be empty
   */
  record Suggestion(String label, String detail, Action action) {
    /** What a screen reader says of it. */
    String spoken() {
      return detail.isEmpty() ? label : label + ", " + detail;
    }

    /** Describes nothing of the content (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Suggestion[]";
    }
  }

  /**
   * Returns how to look for what is typed, in the files as they are now. It is called on the JavaFX
   * Application Thread for each key, and must not take time itself.
   *
   * @param passage what is open in the editor
   * @param typed what follows the two brackets; may be empty
   */
  Search search(Passage passage, String typed);
}
