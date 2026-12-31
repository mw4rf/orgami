package orgami.app.journal;

import java.util.function.Consumer;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import orgami.app.i18n.Messages;
import orgami.app.theme.Icon;

/**
 * The head of a list under the note, which folds it: it has the arrow of the head of a part in the
 * column of the day ({@link DayPartNode}), and its keys, but is a button of its own.
 */
final class FoldHead extends RowButton {
  private final Node arrow;
  private final Messages messages;
  private final String name;
  private final String size;
  private boolean open = true;

  /**
   * @param title what is in sight beside the arrow
   * @param size how many lines the list has, in words
   * @param fold is told whether the list is to be open
   */
  FoldHead(Messages messages, String name, String size, HBox title, Consumer<Boolean> fold) {
    this(Icon.FORWARD.node(), messages, name, size, title, fold);
  }

  private FoldHead(
      Node arrow, Messages messages, String name, String size, HBox title, Consumer<Boolean> fold) {
    super(arrow, title);
    this.arrow = arrow;
    this.messages = messages;
    this.name = name;
    this.size = size;
    getStyleClass().add("fold-head");
    setOnAction(_ -> fold.accept(!open));
    // Before the button itself, which goes to its neighbours with the arrows.
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          KeyCode key = event.getCode();
          if (key == KeyCode.ENTER || key == KeyCode.LEFT || key == KeyCode.RIGHT) {
            event.consume();
            boolean wanted = key == KeyCode.ENTER ? !open : key == KeyCode.RIGHT;
            if (wanted != open) {
              fold.accept(wanted);
            }
          }
        });
    show(true);
  }

  /** Shows whether the list is open. */
  void show(boolean value) {
    open = value;
    arrow.setRotate(open ? 90 : 0);
    setAccessibleText(
        messages.text(open ? "journal.part.open" : "journal.part.folded", name, size));
    notifyAccessibleAttributeChanged(AccessibleAttribute.EXPANDED);
  }

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return attribute == AccessibleAttribute.EXPANDED
        ? open
        : super.queryAccessibleAttribute(attribute, parameters);
  }

  @Override
  public void executeAccessibleAction(AccessibleAction kind, Object... parameters) {
    switch (kind) {
      case EXPAND, COLLAPSE -> {
        if (open != (kind == AccessibleAction.EXPAND)) {
          fire();
        }
      }
      default -> super.executeAccessibleAction(kind, parameters);
    }
  }
}
