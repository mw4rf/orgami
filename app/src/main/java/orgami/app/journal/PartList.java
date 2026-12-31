package orgami.app.journal;

import java.util.List;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Rows under a title, which scroll. Those that do something are buttons: Tab goes through them, and
 * so do Up, Down, Home and End, which stay among them.
 */
final class PartList extends VBox {
  private final VBox rows = new VBox();
  private final ScrollPane scroll = new ScrollPane(rows);
  private final Node title;
  private final Runnable elsewhere;

  /** The row that had the keyboard last. */
  private int current;

  /**
   * @param title over the rows, which it does not scroll with
   * @param elsewhere gives the keyboard to something else, once the last row that had it is gone
   */
  PartList(Node title, Runnable elsewhere) {
    this.title = title;
    this.elsewhere = elsewhere;
    getStyleClass().add("part-list");
    rows.getStyleClass().add("part-list-rows");
    scroll.setFitToWidth(true);
    scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    scroll.setFocusTraversable(false);
    scroll.getStyleClass().add("part-list-scroll");
    // It takes the keyboard whenever it is pressed, and has no use for it.
    scroll
        .focusedProperty()
        .subscribe(focused -> {
          if (focused) {
            focus(current);
          }
        });
    VBox.setVgrow(scroll, Priority.ALWAYS);
    getChildren().addAll(title, scroll);
    rows.addEventFilter(KeyEvent.KEY_PRESSED, this::pressed);
  }

  @Override
  public Orientation getContentBias() {
    return Orientation.HORIZONTAL;
  }

  /** The rows may be of several lines, which the part that scrolls does not say of them. */
  @Override
  protected double computePrefHeight(double width) {
    double room = width < 0 ? -1 : Math.max(0, width - snappedLeftInset() - snappedRightInset());
    return snappedTopInset()
        + Math.ceil(title.prefHeight(room))
        + getSpacing()
        + Math.ceil(rows.prefHeight(room))
        + snappedBottomInset();
  }

  /** Shows rows. Those that were there keep the keyboard. */
  void setRows(List<? extends Node> value) {
    if (rows.getChildren().equals(value)) {
      return;
    }
    Node owner = rows.isFocusWithin() ? getScene().getFocusOwner() : null;
    if (owner != null) {
      current = Math.max(0, stops().indexOf(owner));
    }
    rows.getChildren().setAll(value);
    if (owner != null) {
      focus(current);
    }
  }

  /** The rows that do something, from the top. */
  List<ButtonBase> stops() {
    return rows.getChildren().stream()
        .filter(ButtonBase.class::isInstance)
        .map(ButtonBase.class::cast)
        .toList();
  }

  private void focus(int index) {
    List<ButtonBase> all = stops();
    if (all.isEmpty()) {
      elsewhere.run();
    } else {
      current = Math.clamp(index, 0, all.size() - 1);
      all.get(current).requestFocus();
    }
  }

  private void pressed(KeyEvent event) {
    if (event.isShortcutDown()
        || event.isAltDown()
        || event.isShiftDown()
        || event.isControlDown()) {
      return;
    }
    int from = Math.max(0, stops().indexOf(getScene().getFocusOwner()));
    switch (event.getCode()) {
      case UP -> focus(from - 1);
      case DOWN -> focus(from + 1);
      case HOME -> focus(0);
      case END -> focus(stops().size() - 1);
      default -> {
        return;
      }
    }
    event.consume();
    bringInSight(stops().get(current));
  }

  private void bringInSight(Region row) {
    double height = scroll.getViewportBounds().getHeight();
    double most = rows.getHeight() - height;
    if (most > 0) {
      double top = scroll.getVvalue() * most;
      double least = row.getBoundsInParent().getMaxY() - height;
      double first = row.getLayoutY();
      scroll.setVvalue(Math.clamp(top, Math.min(least, first), first) / most);
    }
  }
}
