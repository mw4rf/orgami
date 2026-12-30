package orgami.app.controls;

import java.util.ArrayDeque;
import java.util.Deque;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.TraversalDirection;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * The content of the window with, in front of it, a sheet that the user must answer first. It is no
 * window of its own. Sheets asked for meanwhile wait.
 */
public final class SheetPane extends StackPane {
  private static final double MARGIN = 8;

  private final Region veil = new Region();
  private final Deque<Node> sheets = new ArrayDeque<>();
  private final ReadOnlyBooleanWrapper open = new ReadOnlyBooleanWrapper(this, "open");
  private final ChangeListener<Node> keepFocus = (_, _, now) -> keepFocus(now);
  private Node focusedBefore;
  private Scene watched;

  /** Whether it is the Tab key that moves the focus. */
  private boolean tabbing;

  public SheetPane(Node content) {
    getChildren().add(content);
    veil.getStyleClass().add("sheet-veil");
    veil.addEventHandler(MouseEvent.ANY, MouseEvent::consume);
    addEventFilter(KeyEvent.KEY_PRESSED, event -> tabbing = event.getCode() == KeyCode.TAB);
    addEventFilter(KeyEvent.KEY_RELEASED, _ -> tabbing = false);
  }

  /** Whether there is a sheet. */
  public ReadOnlyBooleanProperty openProperty() {
    return open.getReadOnlyProperty();
  }

  /** Shows a sheet, or keeps it for after the one that is open. */
  public void open(Node sheet) {
    sheets.addLast(sheet);
    if (sheets.size() == 1) {
      watched = getScene();
      focusedBefore = watched.getFocusOwner();
      open.set(true);
      showFirst();
      watched.focusOwnerProperty().addListener(keepFocus);
    }
  }

  /** Closes the sheet that is shown. */
  public void close(Node sheet) {
    if (sheets.peekFirst() != sheet) {
      sheets.remove(sheet);
      return;
    }
    sheets.removeFirst();
    if (!sheets.isEmpty()) {
      showFirst();
      return;
    }
    watched.focusOwnerProperty().removeListener(keepFocus);
    getChildren().remove(1, getChildren().size());
    open.set(false);
    if (focusedBefore != null) {
      focusedBefore.requestFocus();
      focusedBefore = null;
    }
  }

  private void showFirst() {
    getChildren().remove(1, getChildren().size());
    // Its edge is seen, however narrow the window is.
    setMargin(sheets.getFirst(), new Insets(MARGIN));
    getChildren().addAll(veil, sheets.getFirst());
    sheets.getFirst().requestFocus();
  }

  /** The keyboard stays in the sheet, or in the popover of one of its fields. */
  private void keepFocus(Node now) {
    Node sheet = sheets.getFirst();
    for (Node node = now;
        node != null;
        node = node instanceof DateTimePopover popover ? popover.place() : node.getParent()) {
      if (node == sheet) {
        return;
      }
    }
    // The key goes round, and what has the focus then shows it, unlike after requestFocus.
    if (!tabbing || !sheet.requestFocusTraversal(TraversalDirection.NEXT)) {
      sheet.requestFocus();
    }
  }
}
