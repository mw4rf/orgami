package orgami.app.history;

import javafx.geometry.Orientation;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;

/**
 * What the bar says of a version, with its actions at the end of the same row or, if they leave no
 * room for all that is said, in a row of their own.
 */
final class TimeBelow extends Region {
  private static final double GAP = 8;

  private final FlowPane said;
  private final BarActions actions;

  TimeBelow(FlowPane said, BarActions actions) {
    this.said = said;
    this.actions = actions;
    // All in one row, if it is asked how much it would like.
    said.setPrefWrapLength(Double.MAX_VALUE);
    said.setMinWidth(0);
    getChildren().addAll(said, actions);
  }

  @Override
  public Orientation getContentBias() {
    return Orientation.HORIZONTAL;
  }

  private boolean isOneRow(double width) {
    return width < 0
        || !actions.isManaged()
        || actions.prefWidth(-1) <= 0
        || Math.ceil(said.prefWidth(-1)) + GAP + actions.minWidth(-1) <= width;
  }

  private double heightOfActions() {
    return actions.isManaged() ? actions.prefHeight(-1) : 0;
  }

  @Override
  protected double computePrefHeight(double width) {
    return isOneRow(width)
        ? Math.max(said.prefHeight(width), heightOfActions())
        : said.prefHeight(width) + GAP / 2 + heightOfActions();
  }

  @Override
  protected double computeMinHeight(double width) {
    return computePrefHeight(width);
  }

  @Override
  protected double computeMinWidth(double height) {
    return actions.isManaged() ? actions.minWidth(-1) : 0;
  }

  @Override
  protected double computePrefWidth(double height) {
    return said.prefWidth(-1) + (actions.isManaged() ? GAP + actions.prefWidth(-1) : 0);
  }

  @Override
  protected void layoutChildren() {
    double width = getWidth();
    boolean together = isOneRow(width);
    double first = together ? getHeight() : said.prefHeight(width);
    double beside = Math.ceil(said.prefWidth(-1)) + GAP;
    double most = Math.max(0, together ? width - beside : width);
    double own = actions.isManaged() ? Math.min(most, actions.maxWidth(-1)) : 0;
    said.resizeRelocate(0, 0, together && own > 0 ? width - own - GAP : width, first);
    actions.resizeRelocate(
        width - own,
        together ? 0 : Math.round(first + GAP / 2),
        own,
        together ? getHeight() : heightOfActions());
  }
}
