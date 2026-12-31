package orgami.app.views.preferences;

import java.util.function.DoubleSupplier;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

/**
 * The place of a setting on a page: what is said of it at the left, its control at the right, and
 * the button that returns to the default at the far right. Where the control has no room beside the
 * words it stands below them.
 */
final class SettingRow extends Region {
  /** The part of the width that the words have. */
  private static final double WORDS = 0.45;

  private static final double GAP = 16;
  private static final double BELOW = 8;

  /** A narrower row, in sizes of the text, has its control below the words. */
  private static final double NARROW = 27;

  private static final PseudoClass FOUND = PseudoClass.getPseudoClass("found");
  private static final PseudoClass FIRST = PseudoClass.getPseudoClass("first");

  private final Label title;
  private final Region words;
  private final Region control;
  private final Region reset;
  private final DoubleSupplier least;

  /**
   * @param title whose size of the text is that of the row
   * @param words has the title and what is below it
   * @param least the width without which the control would cut a text
   */
  SettingRow(Label title, Region words, Region control, Region reset, DoubleSupplier least) {
    this.title = title;
    this.words = words;
    this.control = control;
    this.reset = reset;
    this.least = least;
    getStyleClass().add("preference-row");
    getChildren().setAll(words, control, reset);
  }

  /** Marks the setting that a search has led to. */
  void setFound(boolean found) {
    pseudoClassStateChanged(FOUND, found);
  }

  /** The first row in sight of a section has no line above it. */
  void setFirst(boolean first) {
    pseudoClassStateChanged(FIRST, first);
  }

  void setShown(boolean shown) {
    setVisible(shown);
    setManaged(shown);
  }

  /** Where the parts are in a width; the control is below the words if its place is at the left. */
  private record Places(double words, double x, double control, double reset) {
    boolean isBelow() {
      return x == 0;
    }
  }

  private Places places(double width) {
    double button = Math.ceil(reset.prefWidth(-1));
    double x = Math.round(width * WORDS);
    double room = width - x - button - BELOW;
    boolean below = width < NARROW * title.getFont().getSize() || room < least.getAsDouble();
    return below
        ? new Places(Math.max(0, width - button - BELOW), 0, width, button)
        : new Places(Math.max(0, x - GAP), x, Math.max(0, room), button);
  }

  private double inside(double width) {
    return Math.max(0, width - snappedLeftInset() - snappedRightInset());
  }

  @Override
  public Orientation getContentBias() {
    return Orientation.HORIZONTAL;
  }

  @Override
  protected double computeMinWidth(double height) {
    return 0;
  }

  @Override
  protected double computePrefWidth(double height) {
    return 2 * NARROW * title.getFont().getSize();
  }

  @Override
  protected double computeMinHeight(double width) {
    return computePrefHeight(width);
  }

  @Override
  protected double computePrefHeight(double width) {
    Places places = places(inside(width < 0 ? computePrefWidth(-1) : width));
    double text = height(words, places.words());
    double value = height(control, places.control());
    return snappedTopInset()
        + (places.isBelow() ? text + BELOW + value : Math.max(text, value))
        + snappedBottomInset();
  }

  private static double height(Node node, double width) {
    return Math.ceil(node.prefHeight(width));
  }

  @Override
  protected void layoutChildren() {
    double left = snappedLeftInset();
    double top = snappedTopInset();
    double width = inside(getWidth());
    Places places = places(width);
    double text = height(words, places.words());
    words.resizeRelocate(left, top, places.words(), text);
    control.resizeRelocate(
        left + places.x(),
        places.isBelow() ? top + text + BELOW : top,
        places.control(),
        height(control, places.control()));
    reset.resizeRelocate(
        left + width - places.reset(), top, places.reset(), Math.ceil(reset.prefHeight(-1)));
  }
}
