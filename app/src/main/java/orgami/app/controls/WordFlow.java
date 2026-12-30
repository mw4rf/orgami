package orgami.app.controls;

import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;

/**
 * Buttons or tags one after the other, on as many lines as they need. One that is wider than the
 * pane takes the width of the pane, and its text takes several lines, so that it makes nothing
 * wider that it is in.
 */
public final class WordFlow extends FlowPane {
  public WordFlow(Node... words) {
    super(words);
  }

  @Override
  protected double computeMinWidth(double height) {
    return snappedLeftInset() + snappedRightInset();
  }

  @Override
  protected double computePrefHeight(double width) {
    if (width >= 0) {
      limit(width);
    }
    return super.computePrefHeight(width);
  }

  @Override
  protected void layoutChildren() {
    limit(getWidth());
    super.layoutChildren();
  }

  private void limit(double width) {
    double most = Math.max(0, width - snappedLeftInset() - snappedRightInset());
    for (Node word : getChildren()) {
      if (word instanceof Region region) {
        region.setMaxWidth(most);
      }
      if (word instanceof Labeled labeled) {
        labeled.setWrapText(true);
      }
    }
  }
}
