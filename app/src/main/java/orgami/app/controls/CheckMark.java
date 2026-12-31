package orgami.app.controls;

import javafx.scene.layout.StackPane;
import orgami.app.theme.Icon;
import orgami.orgcore.tree.CheckboxState;

/** How the box of an item is drawn, on a page to read and in one that is written. */
public final class CheckMark {
  private CheckMark() {}

  /** Draws a box in a state, in place of what it had. */
  public static void draw(StackPane box, CheckboxState state) {
    box.getStyleClass().removeAll("page-box", "page-box-checked", "page-box-partial");
    box.getStyleClass().add("page-box");
    switch (state) {
      case EMPTY -> box.getChildren().clear();
      case CHECKED -> {
        box.getStyleClass().add("page-box-checked");
        box.getChildren().setAll(Icon.CHECK.node());
      }
      case PARTIAL -> {
        box.getStyleClass().add("page-box-partial");
        box.getChildren().setAll(Icon.REMOVE.node());
      }
    }
  }
}
