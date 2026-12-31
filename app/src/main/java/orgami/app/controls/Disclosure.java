package orgami.app.controls;

import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;
import orgami.app.theme.Icon;

/** The arrow that folds and unfolds an entry. It takes the whole height, to be easy to hit. */
public final class Disclosure extends StackPane {
  private final Node arrow = Icon.FORWARD.node();

  public Disclosure() {
    getStyleClass().add("disclosure");
    getChildren().add(arrow);
    setAccessibleRole(AccessibleRole.BUTTON);
    setPickOnBounds(true);
  }

  public void show(boolean open, String action) {
    arrow.setRotate(open ? 90 : 0);
    setAccessibleText(action);
  }
}
