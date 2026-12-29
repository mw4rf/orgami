package orgami.app.controls;

import javafx.css.PseudoClass;
import javafx.scene.AccessibleRole;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import orgami.app.theme.Icon;

/** The round mark of a task, empty while it is open and checked once it is done. */
final class StateMark extends StackPane {
  private static final PseudoClass DONE = PseudoClass.getPseudoClass("done");

  StateMark() {
    getStyleClass().add("state-mark");
    Region circle = new Region();
    circle.getStyleClass().add("state-circle");
    getChildren().addAll(circle, Icon.CHECK.node());
    setAccessibleRole(AccessibleRole.CHECK_BOX);
  }

  void show(boolean done, String action) {
    pseudoClassStateChanged(DONE, done);
    setAccessibleText(action);
  }
}
