package orgami.app.controls;

import java.time.LocalDate;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.EventWords;
import orgami.app.platform.SystemEvent;

/**
 * What there is to know of an event of the calendar of the system, beside the event. There is
 * nothing to change in it. Escape, Enter or a click elsewhere closes it.
 */
public final class EventPopover extends Pane {
  private static final double GAP = 4;
  private static final double MARGIN = 8;
  private static final double WIDEST = 380;

  private final StackPane overlay;
  private final VBox card = new VBox();
  private final Button close = new Button();
  private final ChangeListener<Node> focus = (_, _, owner) -> focusMoved(owner);
  private Node before;
  private Bounds anchor;

  /**
   * @param overlay what lies over the content of the window
   */
  public EventPopover(Messages messages, StackPane overlay, SystemEvent event, LocalDate today) {
    this.overlay = overlay;
    getStyleClass().add("event-popover");
    EventWords words = new EventWords(messages, today);
    card.getStyleClass().add("date-card");
    card.getChildren()
        .addAll(
            line(words.title(event), "date-popover-title"),
            line(words.when(event), "event-detail"));
    event
        .place()
        .map(place -> messages.text("calendar.event.place", place))
        .ifPresent(text -> card.getChildren().add(line(text, "event-detail")));
    if (!event.holiday()) {
      card.getChildren()
          .add(line(messages.text("calendar.event.calendar", event.calendar()), "event-detail"));
    }
    card.getChildren()
        .add(
            line(
                messages.text(
                    event.holiday() ? "calendar.holiday.read-only" : "calendar.event.read-only"),
                "date-popover-about"));
    close.setText(messages.text("calendar.event.close"));
    close.setOnAction(_ -> close());
    card.getChildren().add(close);
    card.setAccessibleRole(AccessibleRole.PARENT);
    card.setAccessibleText(words.description(event));
    // The keyboard is on the button: what is said there is all that the card has.
    close.setAccessibleHelp(words.description(event));
    getChildren().add(card);
    card.addEventHandler(MouseEvent.MOUSE_PRESSED, MouseEvent::consume);
    addEventHandler(
        MouseEvent.MOUSE_PRESSED,
        press -> {
          // The second half of a double click on the event is not meant for this.
          if (press.getClickCount() == 1) {
            close();
          }
          press.consume();
        });
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        key -> {
          if (key.getCode() == KeyCode.ESCAPE || key.getCode() == KeyCode.ENTER) {
            close();
          }
          // There is nowhere else to go, and no command applies to what is shown.
          if (!key.isShortcutDown()) {
            key.consume();
          }
        });
  }

  private static Label line(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMaxWidth(WIDEST);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }

  /** Opens it beside a node, which gets the focus back. */
  public void show(Node beside) {
    anchor = overlay.sceneToLocal(beside.localToScene(beside.getLayoutBounds()));
    Scene scene = overlay.getScene();
    before = scene.getFocusOwner();
    overlay.getChildren().add(this);
    close.requestFocus();
    scene.focusOwnerProperty().addListener(focus);
  }

  public boolean isOpen() {
    return getParent() != null;
  }

  /** Closes it and gives the focus back. */
  public void close() {
    if (!isOpen()) {
      return;
    }
    Node back = before;
    remove();
    if (back != null && back.getScene() == overlay.getScene()) {
      back.requestFocus();
    } else {
      overlay.getScene().getRoot().requestFocus();
    }
  }

  private void remove() {
    overlay.getScene().focusOwnerProperty().removeListener(focus);
    overlay.getChildren().remove(this);
    before = null;
  }

  private void focusMoved(Node owner) {
    // Nothing has the focus for a moment when a node goes.
    if (owner != null && owner != close && isOpen()) {
      remove();
    }
  }

  @Override
  protected void layoutChildren() {
    double width = Math.min(Math.min(card.prefWidth(-1), WIDEST), getWidth() - 2 * MARGIN);
    double height = Math.min(card.prefHeight(width), getHeight() - 2 * MARGIN);
    double x = anchor.getMinX();
    double y = anchor.getMaxY() + GAP;
    if (y + height > getHeight() - MARGIN) {
      y = anchor.getMinY() - GAP - height;
    }
    card.resizeRelocate(
        Math.round(Math.clamp(x, MARGIN, Math.max(MARGIN, getWidth() - MARGIN - width))),
        Math.round(Math.clamp(y, MARGIN, Math.max(MARGIN, getHeight() - MARGIN - height))),
        width,
        height);
  }
}
