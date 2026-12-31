package orgami.app.journal;

import java.util.List;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.layout.Region;

/**
 * Three parts side by side, each with its share of the width and a line before it. The first one
 * can have the whole width for itself. Each has the height that there is, and scrolls by itself.
 */
class PartsRow extends Region {
  /** The room at each side of a line. */
  private static final double GAP = 14;

  private final List<Region> parts;
  private final double[] shares;
  private final List<Region> lines = List.of(line(), line());
  private boolean alone;

  /**
   * @param shares of the width, which are 1 together
   */
  PartsRow(List<Region> parts, double... shares) {
    this.parts = List.copyOf(parts);
    this.shares = shares.clone();
    for (Region part : parts) {
      part.setMinSize(0, 0);
    }
    getChildren().addAll(parts);
    getChildren().addAll(lines);
  }

  private static Region line() {
    Region line = new Region();
    line.getStyleClass().add("parts-line");
    return line;
  }

  /** Gives the whole width to the first part, or has all three again. */
  void setAlone(boolean value) {
    if (alone != value) {
      alone = value;
      for (Node node : getChildren()) {
        node.setVisible(!alone || node == parts.getFirst());
      }
      requestLayout();
    }
  }

  /** The width of a part when the row has a width inside its insets. */
  private double width(int part, double width) {
    return alone
        ? part == 0 ? width : 0
        : Math.max(0, Math.floor((width - 2 * (2 * GAP + 1)) * shares[part]));
  }

  @Override
  protected void layoutChildren() {
    double left = snappedLeftInset();
    double top = snappedTopInset();
    double width = Math.max(0, getWidth() - left - snappedRightInset());
    double height = Math.max(0, getHeight() - top - snappedBottomInset());
    double x = left;
    for (int i = 0; i < parts.size(); i++) {
      if (i > 0) {
        lines.get(i - 1).resizeRelocate(x + GAP, top, 1, height);
        x += 2 * GAP + 1;
      }
      double wide = width(i, width);
      parts.get(i).resizeRelocate(x, top, wide, height);
      x += wide;
    }
  }

  @Override
  public Orientation getContentBias() {
    return Orientation.HORIZONTAL;
  }

  /** The highest part has all that it wants. */
  @Override
  protected double computePrefHeight(double width) {
    double inside = Math.max(0, width - snappedLeftInset() - snappedRightInset());
    double most = 0;
    for (int i = 0; i < parts.size(); i++) {
      most = Math.max(most, parts.get(i).prefHeight(width < 0 ? -1 : width(i, inside)));
    }
    return snappedTopInset() + snappedBottomInset() + Math.ceil(most);
  }

  @Override
  protected double computePrefWidth(double height) {
    return 640;
  }

  @Override
  protected double computeMinWidth(double height) {
    return 0;
  }

  @Override
  protected double computeMinHeight(double width) {
    return 0;
  }
}
