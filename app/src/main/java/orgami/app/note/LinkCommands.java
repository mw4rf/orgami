package orgami.app.note;

import java.time.LocalDate;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import orgami.app.editor.org.LinkText;

/** What the editor asks the window about links: it knows no other file than its own. */
public interface LinkCommands {
  /** Where a new link goes. Exactly one of the last two is called, once. */
  interface Place {
    /** Returns why a link cannot be there, in words, if it cannot. */
    Optional<String> obstacle(String link);

    /**
     * Saves the text that is around it, for a link that needs its file to change first. If it
     * cannot be saved, the user is told, and the place is left.
     *
     * @param then gets what is open as it is in the file then
     * @return whether that is on its way; if not, nothing has happened
     */
    default boolean save(Consumer<Passage> then) {
      return false;
    }

    /** Writes the link there. */
    void insert(String link);

    /**
     * Writes nothing.
     *
     * @param why what to say about it; empty if the user has given up
     */
    void leave(String why);
  }

  /** Asks what to link to, and writes the link; as {@link #ask} does, for some places. */
  @FunctionalInterface
  interface Asker {
    void ask(Passage passage, BooleanSupplier unsaved, String selected, Place place);
  }

  /**
   * Goes where a link leads.
   *
   * @param passage what is open in the editor
   * @param typed its text, which may not be saved: the link leads where it will once it is
   * @param tell gets the reason if that is not possible
   */
  void follow(Passage passage, String typed, LinkText link, Consumer<String> tell);

  /** Goes to the page of a day, whether it has a note or not. */
  void goTo(LocalDate day);

  /**
   * Asks what to link to, and writes the link.
   *
   * @param unsaved whether what is typed is not in the file, when this is asked
   * @param selected what the link is to show; blank for the name of what it leads to
   */
  void ask(Passage passage, BooleanSupplier unsaved, String selected, Place place);
}
