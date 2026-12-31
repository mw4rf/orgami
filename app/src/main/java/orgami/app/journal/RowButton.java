package orgami.app.journal;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/**
 * A button that is a row of a list: a sign, and lines beside it that have the rest of the width.
 */
final class RowButton extends Button {
  private final HBox content;

  RowButton(Node sign, Region lines) {
    content = new HBox(sign, lines);
    content.getStyleClass().add("row-button-content");
    lines.setMinWidth(0);
    HBox.setHgrow(lines, Priority.ALWAYS);
    setGraphic(content);
    setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    getStyleClass().addAll("quiet-button", "row-button");
    setMinWidth(0);
    setMaxWidth(Double.MAX_VALUE);
  }

  /** The skin gives what is in a button no more than it wants. */
  @Override
  protected void layoutChildren() {
    content.setPrefWidth(Math.max(0, getWidth() - snappedLeftInset() - snappedRightInset()));
    super.layoutChildren();
  }

  @Override
  protected double computePrefWidth(double height) {
    return snappedLeftInset() + snappedRightInset();
  }
}
