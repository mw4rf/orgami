package orgami.app.spike.timegrid;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import javafx.scene.Node;
import javafx.scene.input.MouseEvent;
import orgami.app.spike.timegrid.layout.Box;

/**
 * One way of drawing the week. The nodes live in the coordinates of the whole grid, inside the
 * scroll pane; everything else (scrolling, model, drag) is common to all renderers.
 */
interface GridRenderer {
  /** What has changed since the last call of {@link #render}. */
  enum Change {
    /** Entries, geometry or size of the viewport. */
    LAYOUT,
    /** Scroll position. */
    SCROLL,
    /** The dragged entry. */
    DRAG
  }

  /** The nodes to put in the grid, back to front. Always the same. */
  List<Node> nodes();

  /** Brings the nodes up to date. Called at most once per pulse, before its CSS pass. */
  void render(Set<Change> changes);

  /** Hit test: the entry under a mouse event given in the coordinates of the grid. */
  OptionalInt entryAt(MouseEvent event);

  /** The entries really on screen, counted from what was drawn, after a pulse. */
  int shownEntries();

  /** Where an entry was drawn, if it was. */
  Optional<Box> shownBox(int id);

  /** The node on which JavaFX would deliver a mouse press; for simulated input. */
  Node targetAt(double x, double y);
}
