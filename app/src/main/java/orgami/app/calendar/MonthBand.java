package orgami.app.calendar;

import java.time.LocalDate;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;

/**
 * What is under the week of an opened day: a node of the owner of the grid, on a surface of its
 * own, with a mark that goes up into the day.
 */
final class MonthBand extends Region {
  /** How far the mark goes into the day. */
  static final double MARK = 7;

  private static final double MARK_WIDTH = 16;

  private final Messages messages;
  private final Region mark = new Region();
  private Node content;
  private double markCenter;

  MonthBand(Messages messages) {
    this.messages = messages;
    getStyleClass().add("month-band");
    setAccessibleRole(AccessibleRole.PARENT);
    mark.getStyleClass().add("month-band-mark");
    mark.setManaged(false);
    mark.setMouseTransparent(true);
    getChildren().add(mark);
    setVisible(false);
  }

  /** Shows a node, or nothing if it is null. Returns whether it was another one so far. */
  boolean show(Node node) {
    boolean other = content != node;
    if (other) {
      content = node;
      if (node == null) {
        getChildren().setAll(mark);
      } else {
        getChildren().setAll(node, mark);
      }
    }
    setVisible(node != null);
    return other;
  }

  Node content() {
    return content;
  }

  void describe(LocalDate day, LocalDate today) {
    setAccessibleText(messages.text("month.band.name", new DateWords(messages, today).title(day)));
  }

  /** Puts the mark under the middle of a day. */
  void pointTo(double center) {
    if (markCenter != center) {
      markCenter = center;
      requestLayout();
    }
  }

  /** The node has the height that is there: it scrolls by itself if it wants more. */
  @Override
  protected void layoutChildren() {
    // Its last row of pixels is over the line at the top of the band.
    mark.resizeRelocate(Math.round(markCenter - MARK_WIDTH / 2), -MARK, MARK_WIDTH, MARK + 1);
    if (content != null) {
      double left = snappedLeftInset();
      double top = snappedTopInset();
      content.resizeRelocate(
          left,
          top,
          Math.max(0, getWidth() - left - snappedRightInset()),
          Math.max(0, getHeight() - top - snappedBottomInset()));
    }
  }

  @Override
  protected double computePrefHeight(double width) {
    double insets = snappedTopInset() + snappedBottomInset();
    if (content == null) {
      return insets;
    }
    double room =
        width >= 0 && content.getContentBias() == Orientation.HORIZONTAL
            ? Math.max(0, width - snappedLeftInset() - snappedRightInset())
            : -1;
    return insets + content.prefHeight(room);
  }

  @Override
  public Orientation getContentBias() {
    return Orientation.HORIZONTAL;
  }
}
