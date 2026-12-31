package orgami.app.controls;

import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ListCell;
import javafx.scene.layout.Region;

/**
 * A line of a list that is as wide as the list and as high as its content needs at that width. A
 * plain cell measures its content without the width, and cuts a text that wraps.
 */
public abstract class WrappingCell<T> extends ListCell<T> {
  private final Region content;

  protected WrappingCell(Region content) {
    this.content = content;
    setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    setPrefWidth(0);
    setGraphic(content);
  }

  @Override
  protected double computePrefHeight(double width) {
    double edges = snappedLeftInset() + snappedRightInset();
    return snappedTopInset()
        + content.prefHeight(width < 0 ? -1 : Math.max(0, width - edges))
        + snappedBottomInset();
  }

  @Override
  protected double computeMinHeight(double width) {
    return computePrefHeight(width);
  }
}
