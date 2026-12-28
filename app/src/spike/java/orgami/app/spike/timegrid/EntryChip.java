package orgami.app.spike.timegrid;

import javafx.css.PseudoClass;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import orgami.app.spike.timegrid.layout.Box;
import orgami.app.spike.timegrid.layout.TimedEntry;

/** An entry as a node: title, and time when there is room. Styled by CSS only. */
final class EntryChip extends Region {
  static final double TEXT_X = 6;
  static final double TITLE_HEIGHT = 14;
  static final double TIME_HEIGHT = 13;
  private static final PseudoClass DRAGGED = PseudoClass.getPseudoClass("dragged");
  private static final PseudoClass NARROW = PseudoClass.getPseudoClass("narrow");

  /** Below this width an entry has square corners; see time-grid.css. */
  private static final double NARROW_WIDTH = 14;

  private final Label title = new Label();
  private final Label time = new Label();
  private TimedEntry entry;

  EntryChip() {
    getStyleClass().setAll("entry-chip", "");
    title.getStyleClass().add("entry-title");
    time.getStyleClass().add("entry-time");
    // The chip itself is the target of the mouse.
    title.setMouseTransparent(true);
    time.setMouseTransparent(true);
    getChildren().setAll(title, time);
    // Placed by the renderer, and a layout root: a change inside does not lay out the grid.
    setManaged(false);
  }

  TimedEntry entry() {
    return entry;
  }

  void show(TimedEntry newEntry, Box box, boolean dragged) {
    if (newEntry != entry) {
      entry = newEntry;
      title.setText(entry.title());
      time.setText(entry.timeText());
      setAccessibleText(entry.title() + ", " + entry.timeText());
      String category = "category-" + entry.category();
      if (!getStyleClass().get(1).equals(category)) {
        getStyleClass().set(1, category);
      }
    }
    pseudoClassStateChanged(DRAGGED, dragged);
    pseudoClassStateChanged(NARROW, isNarrow(box));
    setViewOrder(dragged ? -1 : 0);
    resizeRelocate(box.x(), box.y(), box.width(), box.height());
    setVisible(true);
  }

  Box box() {
    return new Box(getLayoutX(), getLayoutY(), getWidth(), getHeight());
  }

  static boolean isNarrow(Box box) {
    return box.width() < NARROW_WIDTH;
  }

  static boolean hasTitle(Box box) {
    return box.width() > 2 * TEXT_X;
  }

  static boolean hasTime(Box box) {
    return hasTitle(box) && box.height() >= TITLE_HEIGHT + TIME_HEIGHT;
  }

  @Override
  protected void layoutChildren() {
    double width = getWidth() - TEXT_X - 2;
    title.setVisible(hasTitle(box()));
    time.setVisible(hasTime(box()));
    title.resizeRelocate(TEXT_X, 0, Math.max(0, width), TITLE_HEIGHT);
    time.resizeRelocate(TEXT_X, TITLE_HEIGHT, Math.max(0, width), TIME_HEIGHT);
  }
}
