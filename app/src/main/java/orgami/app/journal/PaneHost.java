package orgami.app.journal;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import javafx.scene.Node;
import orgami.engine.index.EntryInfo;

/**
 * A page of the journal layout that has a {@link PagePane}, where the pencil puts the note editor.
 * It is what the window asks of such a page whichever it is. Used on the JavaFX Application Thread.
 */
public interface PaneHost {
  /** The page as it is put in the window: always the same node. */
  Node node();

  PagePane pane();

  /** Whether the page has its pane now; one that has none is a page like any other. */
  default boolean hasPane() {
    return true;
  }

  /** The entries that are selected, for the commands; none if the page is that of a file. */
  List<EntryInfo> selectedEntries();

  /** What a popover about the selection is shown beside. */
  Node selectedNode();

  /** Gives the keyboard to the main part of the page, which is not the editor. */
  void focusContent();

  /** Whether all that was asked for is in sight. */
  boolean isReady();

  boolean hasFailed();

  /** The file of the pane; nothing if there is no page in it. */
  default Optional<Path> file() {
    return pane().asked().map(PageSubject::file);
  }

  /** What links to what has been found for the state that is shown. */
  default void showLinks() {
    pane().showLinks();
  }

  /** The events of the calendar of the system have changed. */
  default void showEvents() {}

  /** Whether the tags of the window narrow what the page lists. */
  default boolean isNarrowed() {
    return true;
  }
}
