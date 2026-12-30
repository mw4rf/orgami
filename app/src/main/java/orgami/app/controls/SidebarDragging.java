package orgami.app.controls;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.geometry.Dimension2D;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.ImageCursor;
import javafx.scene.Scene;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import orgami.app.controls.LineDrag.Mark;
import orgami.app.controls.LineDrag.Reception;
import orgami.app.model.SidebarItem.Key;
import orgami.app.model.SidebarItem.Tag;
import orgami.app.model.SidebarModel.Row;

/**
 * What is dragged over the lines of the sidebar, one of them or something from elsewhere: marks the
 * line that would take it, opens a closed one on which the pointer rests, and scrolls when the
 * pointer is at an edge.
 */
final class SidebarDragging {
  /** How long the pointer rests on a closed line before it opens. */
  static final Duration OPENING_DELAY = Duration.millis(700);

  private static final PseudoClass INTO = PseudoClass.getPseudoClass("drop-into");
  private static final PseudoClass BEFORE = PseudoClass.getPseudoClass("drop-before");
  private static final PseudoClass AFTER = PseudoClass.getPseudoClass("drop-after");

  /** The pointer moves by so much before a press is a drag. */
  private static final double DRAG_START = 4;

  /** From here to the edge, the list scrolls by so much at each step. */
  private static final double EDGE = 18;

  private static final double SCROLL = 6;
  private static final Duration SCROLL_STEP = Duration.millis(25);

  /**
   * A press on a line, which may become a drag.
   *
   * @param selected the line that was selected before
   */
  private record Press(Key key, double x, double y, Optional<Key> selected) {}

  private final ListView<Row> list;
  private final Consumer<Row> opener;
  private final PauseTransition resting = new PauseTransition(OPENING_DELAY);
  private final Timeline scrolling = new Timeline(new KeyFrame(SCROLL_STEP, _ -> scroll()));
  private Function<Key, Optional<LineDrag>> source = _ -> Optional.empty();

  /** Null if no line is pressed that may be dragged. */
  private Press press;

  /** The line that is dragged; null if none is. */
  private Key held;

  /** Whether the last press has become a drag: it chooses nothing when it ends. */
  private boolean dragged;

  /** What is over the list; null if nothing is. */
  private LineDrag over;

  private double x;
  private double y;

  /** The line under it; null if there is none. */
  private Key at;

  private Reception reception = Reception.NONE;

  /** The one whose cursor is changed; null if none is. */
  private Scene scene;

  private Cursor cursorBefore;

  /**
   * @param opener opens a line that is closed
   */
  SidebarDragging(ListView<Row> list, Consumer<Row> opener) {
    this.list = list;
    this.opener = opener;
    scrolling.setCycleCount(Animation.INDEFINITE);
    resting.setOnFinished(_ -> openLine());
  }

  /** Sets what gives a line that can be dragged. */
  void setSource(Function<Key, Optional<LineDrag>> value) {
    source = value;
  }

  void setOpeningDelay(Duration value) {
    resting.setDuration(value);
  }

  // --- A line that is dragged ------------------------------------------------

  /** Whether the pointer drags a line. */
  boolean holds() {
    return held != null;
  }

  boolean wasDrag() {
    return dragged;
  }

  /**
   * To be called before the list selects the line.
   *
   * @param line the one under the pointer; empty if there is none that could be dragged
   */
  void pressed(Optional<Key> line, MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY) {
      // Another button, while a line is dragged perhaps.
      return;
    }
    cancel();
    dragged = false;
    if (line.isPresent() && !event.isPopupTrigger()) {
      press =
          new Press(
              line.get(),
              event.getSceneX(),
              event.getSceneY(),
              Optional.ofNullable(list.getSelectionModel().getSelectedItem()).map(Row::key));
    }
  }

  /** The events of a drag go to the line that was pressed, wherever the pointer is. */
  void dragged(MouseEvent event) {
    if (press != null
        && Math.hypot(event.getSceneX() - press.x(), event.getSceneY() - press.y()) >= DRAG_START) {
      Press from = press;
      press = null;
      Key key = from.key();
      Optional<LineDrag> line = source.apply(key);
      if (line.isPresent()) {
        held = key;
        dragged = true;
        over =
            (target, lower) -> target.equals(key) ? Reception.NONE : line.get().over(target, lower);
        restore(from.selected());
      }
    }
    if (held != null) {
      bring(over, event.getSceneX(), event.getSceneY());
    }
  }

  /** The press has selected the line, which a drag does not. */
  private void restore(Optional<Key> selected) {
    list.getSelectionModel().clearSelection();
    list.getItems().stream()
        .filter(row -> selected.equals(Optional.of(row.key())))
        .findFirst()
        .ifPresent(list.getSelectionModel()::select);
  }

  void released(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY) {
      return;
    }
    press = null;
    if (held != null) {
      bring(over, event.getSceneX(), event.getSceneY());
      held = null;
      letGo();
    }
  }

  /** Gives up what is dragged or pressed. */
  void cancel() {
    press = null;
    held = null;
    sendAway();
  }

  // --- What is over the list -------------------------------------------------

  /** Something is at a place of the scene now, over the list or not. */
  void bring(LineDrag what, double sceneX, double sceneY) {
    over = what;
    x = sceneX;
    y = sceneY;
    look();
  }

  /** The user lets go of it where it is. */
  void letGo() {
    Runnable drop = reception.onDrop();
    sendAway();
    drop.run();
  }

  /** Nothing is over the list any more. */
  void sendAway() {
    over = null;
    at = null;
    reception = Reception.NONE;
    resting.stop();
    scrolling.stop();
    mark();
    showCursor();
  }

  /** Other lines may be under the pointer. */
  void linesChanged() {
    if (over != null) {
      look();
    }
  }

  private void look() {
    // The lines may have changed since they were shown.
    list.layout();
    Optional<ListCell<Row>> cell = cellAt();
    Key now = cell.map(one -> one.getItem().key()).orElse(null);
    reception =
        cell.map(one ->
                over.over(now, one.sceneToLocal(x, y).getY() > one.getLayoutBounds().getCenterY()))
            .orElse(Reception.NONE);
    if (now == null || !now.equals(at)) {
      resting.stop();
      if (cell.filter(one -> isClosed(one.getItem())).isPresent()) {
        resting.playFromStart();
      }
    }
    at = now;
    mark();
    showCursor();
    if (direction() == 0) {
      scrolling.stop();
    } else {
      scrolling.play();
    }
  }

  /** Nothing goes to a tag. */
  private static boolean isClosed(Row row) {
    return row.expandable() && !row.open() && !(row.key() instanceof Tag);
  }

  private List<ListCell<Row>> cells() {
    return list.lookupAll(".sidebar-row").stream()
        .filter(ListCell.class::isInstance)
        .<ListCell<Row>>map(SidebarDragging::cell)
        .filter(cell -> cell.isVisible() && !cell.isEmpty() && cell.getItem() != null)
        .toList();
  }

  @SuppressWarnings("unchecked") // the list has no others
  private static ListCell<Row> cell(Object node) {
    return (ListCell<Row>) node;
  }

  private Optional<ListCell<Row>> cellAt() {
    return isInside()
        ? cells().stream().filter(cell -> cell.contains(cell.sceneToLocal(x, y))).findFirst()
        : Optional.empty();
  }

  /** In a pane that is hidden, or a drawer that is closed, the list still has its least width. */
  private boolean isInside() {
    return list.getScene() != null
        && ThreePanes.isInSight(list)
        && list.contains(list.sceneToLocal(x, y));
  }

  private void openLine() {
    if (!isInside()) {
      // Hidden while the pointer was resting.
      return;
    }
    list.getItems().stream()
        .filter(row -> row.key().equals(at) && isClosed(row))
        .findFirst()
        .ifPresent(opener);
  }

  // --- The edges -------------------------------------------------------------

  /** Returns -1 at the top edge, 1 at the other one, else 0. */
  private int direction() {
    if (!isInside()) {
      return 0;
    }
    Point2D place = list.sceneToLocal(x, y);
    Bounds bounds = list.getLayoutBounds();
    return place.getY() < bounds.getMinY() + EDGE
        ? -1
        : place.getY() > bounds.getMaxY() - EDGE ? 1 : 0;
  }

  private void scroll() {
    if (list.lookup(".virtual-flow") instanceof VirtualFlow<?> flow
        && flow.scrollPixels(direction() * SCROLL) != 0) {
      look();
    }
  }

  // --- What is seen ----------------------------------------------------------

  private void mark() {
    cells().forEach(this::mark);
  }

  /** Marks a line, or no longer. */
  void mark(ListCell<Row> cell) {
    Mark mark =
        !cell.isEmpty() && cell.getItem() != null && cell.getItem().key().equals(at)
            ? reception.mark()
            : Mark.NONE;
    cell.pseudoClassStateChanged(INTO, mark == Mark.INTO);
    cell.pseudoClassStateChanged(BEFORE, mark == Mark.BEFORE);
    cell.pseudoClassStateChanged(AFTER, mark == Mark.AFTER);
  }

  private void showCursor() {
    boolean refused = reception.mark() == Mark.REFUSED;
    if (refused && scene == null) {
      scene = list.getScene();
      cursorBefore = scene.getCursor();
      scene.setCursor(No.CURSOR);
    } else if (!refused && scene != null) {
      scene.setCursor(cursorBefore);
      scene = null;
    }
  }

  /** JavaFX has no pointer that says no. */
  private static final class No {
    /** What is asked for; the platform may want another size. */
    private static final int SIZE = 32;

    /** Under this size, the sign cannot be told. */
    private static final int SMALLEST = 24;

    private static final Cursor CURSOR = cursor();

    private static Cursor cursor() {
      Dimension2D best = ImageCursor.getBestSize(SIZE, SIZE);
      int size = (int) Math.min(best.getWidth(), best.getHeight());
      return size < SMALLEST
          ? Cursor.CROSSHAIR
          : new ImageCursor(sign(size), size / 2.0, size / 2.0);
    }
  }

  /** Draws a black ring with a bar across, on white as the pointers of the systems are. */
  static WritableImage sign(int size) {
    WritableImage image = new WritableImage(size, size);
    for (int row = 0; row < size; row++) {
      for (int column = 0; column < size; column++) {
        double right = column + 0.5 - size / 2.0;
        double down = row + 0.5 - size / 2.0;
        double distance = Math.hypot(right, down);
        double fromBar = Math.abs(right - down);
        if (distance < 8.5 && (distance > 5.5 || fromBar < 2)) {
          image.getPixelWriter().setColor(column, row, Color.BLACK);
        } else if (distance < 10 && (distance > 4 || fromBar < 4)) {
          image.getPixelWriter().setColor(column, row, Color.WHITE);
        }
      }
    }
    return image;
  }
}
