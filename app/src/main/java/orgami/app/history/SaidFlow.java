package orgami.app.history;

import java.util.ArrayList;
import java.util.List;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.layout.Region;

/**
 * What the bar says, one thing after the other in as many rows as it takes. What is longer than a
 * row has rows of its own and is wrapped: nothing is cut.
 */
final class SaidFlow extends Region {
  private static final double GAP = 8;

  /**
   * Where a part is, for a given width.
   *
   * @param y the top of its row
   * @param row how high that is
   */
  private record Place(Node node, double x, double y, double width, double height, double row) {
    Place inRow(double high) {
      return new Place(node, x, y, width, height, high);
    }

    double top() {
      return y + Math.floor((row - height) / 2);
    }
  }

  SaidFlow(Node... parts) {
    getStyleClass().add("time-below");
    setMinWidth(0);
    for (Node part : parts) {
      if (part instanceof Labeled words) {
        words.setWrapText(true);
      }
    }
    getChildren().addAll(parts);
  }

  @Override
  public Orientation getContentBias() {
    return Orientation.HORIZONTAL;
  }

  /** Places the parts; all in one row if the width is negative. */
  private List<Place> places(double width) {
    List<Place> all = new ArrayList<>();
    int first = 0;
    double x = 0;
    double y = 0;
    double row = 0;
    for (Node part : getManagedChildren()) {
      double wanted = Math.ceil(part.prefWidth(-1));
      if (x > 0 && width >= 0 && x + wanted > width) {
        close(all.subList(first, all.size()), row);
        first = all.size();
        x = 0;
        y += row;
        row = 0;
      }
      double given = width < 0 ? wanted : Math.min(wanted, width);
      double height = Math.ceil(part.prefHeight(given));
      all.add(new Place(part, x, y, given, height, height));
      x += given + GAP;
      row = Math.max(row, height);
    }
    close(all.subList(first, all.size()), row);
    return all;
  }

  private static void close(List<Place> row, double high) {
    row.replaceAll(place -> place.inRow(high));
  }

  @Override
  protected double computePrefWidth(double height) {
    return places(-1).stream().mapToDouble(place -> place.x() + place.width()).max().orElse(0);
  }

  @Override
  protected double computePrefHeight(double width) {
    return places(width).stream().mapToDouble(place -> place.y() + place.row()).max().orElse(0);
  }

  @Override
  protected double computeMinHeight(double width) {
    return computePrefHeight(width);
  }

  @Override
  protected void layoutChildren() {
    double width = getWidth();
    double above = Math.max(0, Math.floor((getHeight() - computePrefHeight(width)) / 2));
    for (Place place : places(width)) {
      place.node().resizeRelocate(place.x(), above + place.top(), place.width(), place.height());
    }
  }
}
