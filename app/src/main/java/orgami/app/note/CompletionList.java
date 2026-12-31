package orgami.app.note;

import java.util.List;
import java.util.function.Consumer;
import javafx.beans.InvalidationListener;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import orgami.app.note.CompletionSource.Suggestion;

/**
 * The list under the caret, over the window as the other popovers are. The text keeps the keyboard:
 * whoever shows the list gives it the keys. It follows the caret, and stays inside the text.
 */
final class CompletionList extends Pane {
  /** How many lines are in sight at most. */
  private static final int ROWS = 8;

  private static final double WIDTH = 440;
  private static final double GAP = 4;
  private static final double MARGIN = 8;

  private final StackPane overlay;
  private final Node text;
  private final Node caret;
  private final Consumer<Suggestion> onTaken;
  private final ListView<Suggestion> rows = new ListView<>();
  private final StackPane card = new StackPane(rows);
  private final InvalidationListener moved = _ -> requestLayout();

  /** Where the left edge of the card is; it does not move with what is typed. */
  private double left = Double.NaN;

  /**
   * @param text the node that has the text, whose width the list keeps to
   * @param caret what is drawn at the caret
   * @param name what a screen reader calls the list
   * @param onTaken gets what is clicked
   */
  CompletionList(
      StackPane overlay, Node text, Node caret, String name, Consumer<Suggestion> onTaken) {
    this.overlay = overlay;
    this.text = text;
    this.caret = caret;
    this.onTaken = onTaken;
    getStyleClass().add("completion");
    setPickOnBounds(false);
    card.getStyleClass().addAll("date-card", "completion-card");
    rows.getStyleClass().addAll("palette-list", "completion-rows");
    rows.setAccessibleText(name);
    rows.setFocusTraversable(false);
    rows.setCellFactory(_ -> new Row());
    card.addEventFilter(MouseEvent.MOUSE_PRESSED, this::pressed);
    getChildren().add(card);
  }

  void show(List<Suggestion> suggestions) {
    rows.getItems().setAll(suggestions);
    select(0);
    requestLayout();
    if (getParent() == null) {
      overlay.getChildren().add(this);
      caret.localToSceneTransformProperty().addListener(moved);
    }
  }

  void close() {
    caret.localToSceneTransformProperty().removeListener(moved);
    overlay.getChildren().remove(this);
  }

  Suggestion selected() {
    return rows.getSelectionModel().getSelectedItem();
  }

  /** Goes some lines down, or up; it stays at the first and at the last one. */
  void move(int lines) {
    select(rows.getSelectionModel().getSelectedIndex() + lines);
  }

  private void select(int row) {
    int index = Math.clamp(row, 0, rows.getItems().size() - 1);
    rows.getSelectionModel().clearAndSelect(index);
    rows.scrollTo(Math.max(0, index - ROWS / 2));
  }

  /** A list takes the keyboard when it is pressed, which is that of the text here. */
  private void pressed(MouseEvent event) {
    for (Node node = (Node) event.getTarget(); node != card && node != null; ) {
      if (node instanceof ScrollBar) {
        return;
      }
      if (node instanceof Row row
          && row.getItem() != null
          && event.getButton() == MouseButton.PRIMARY) {
        event.consume();
        onTaken.accept(row.getItem());
        return;
      }
      node = node.getParent();
    }
    event.consume();
  }

  @Override
  protected void layoutChildren() {
    Bounds line = overlay.sceneToLocal(caret.localToScene(caret.getLayoutBounds()));
    Bounds page = overlay.sceneToLocal(text.localToScene(text.getLayoutBounds()));
    // Scrolled out of sight, it is not over something else.
    card.setVisible(line.getMaxY() > page.getMinY() && line.getMinY() < page.getMaxY());
    double first = Math.max(0, page.getMinX()) + MARGIN;
    double last = Math.min(getWidth(), page.getMaxX()) - MARGIN;
    if (Double.isNaN(left)) {
      left = line.getMinX();
    }
    double width = Math.min(WIDTH, Math.max(0, last - first));
    double height =
        rows.getFixedCellSize() * Math.min(ROWS, rows.getItems().size())
            + card.snappedTopInset()
            + card.snappedBottomInset();
    double y = line.getMaxY() + GAP;
    if (y + height > getHeight() - MARGIN) {
      y = line.getMinY() - GAP - height;
    }
    card.resizeRelocate(
        Math.round(Math.clamp(left, first, Math.max(first, last - width))),
        Math.round(Math.max(MARGIN, y)),
        width,
        Math.ceil(height));
  }

  /** Keeps its room beside a long name, up to its greatest width. */
  private static final class Where extends Label {
    @Override
    protected double computeMinWidth(double height) {
      return Math.min(computePrefWidth(height), getMaxWidth());
    }
  }

  private static final class Row extends ListCell<Suggestion> {
    private final Label name = new Label();
    private final Label where = new Where();
    private final HBox line = new HBox(name, where);

    Row() {
      getStyleClass().add("palette-row");
      line.getStyleClass().add("palette-line");
      name.getStyleClass().add("palette-title");
      name.setMaxWidth(Double.MAX_VALUE);
      name.setMinWidth(0);
      HBox.setHgrow(name, Priority.ALWAYS);
      where.getStyleClass().add("palette-keys");
      where.maxWidthProperty().bind(widthProperty().multiply(0.4));
      setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
      setPrefWidth(0);
      setGraphic(line);
    }

    @Override
    protected void updateItem(Suggestion item, boolean empty) {
      super.updateItem(item, empty);
      boolean there = !empty && item != null;
      line.setVisible(there);
      name.setText(there ? item.label() : "");
      where.setText(there ? item.detail() : "");
      setAccessibleText(there ? item.spoken() : null);
    }
  }
}
