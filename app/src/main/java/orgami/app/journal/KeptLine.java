package orgami.app.journal;

import java.util.Optional;
import java.util.stream.Stream;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.layout.Region;

/**
 * Words on one line of which the ones that matter stay in sight: what is before them loses its
 * start, and what is after them its end.
 */
final class KeptLine extends Region {
  /** What is cut shorter than this is left out, in heights of a line. */
  private static final double LEAST = 3;

  private final Optional<Label> before;
  private final Label kept;
  private final Optional<Label> after;

  KeptLine(Optional<Label> before, Label kept, Optional<Label> after) {
    this.before = before;
    this.kept = kept;
    this.after = after;
    getStyleClass().add("kept-line");
    before.ifPresent(label -> {
      label.setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
      // It ends where the next words start, whatever the room that its cut leaves.
      label.setAlignment(Pos.CENTER_RIGHT);
    });
    all().forEach(getChildren()::add);
  }

  private Stream<Label> all() {
    return Stream.of(before, Optional.of(kept), after).flatMap(Optional::stream);
  }

  private static double width(Optional<Label> label) {
    return label.filter(one -> !one.getText().isEmpty()).map(one -> one.prefWidth(-1)).orElse(0.0);
  }

  @Override
  protected void layoutChildren() {
    double room = getWidth();
    double middle = Math.min(room, kept.prefWidth(-1));
    double rest = room - middle;
    double first = width(before);
    double last = width(after);
    if (first + last > rest) {
      // The shorter one is whole if it takes less than its half.
      double half = rest / 2;
      double left = Math.min(first, Math.max(half, rest - last));
      last = Math.min(last, rest - left);
      first = left;
      // A few letters say nothing.
      if (last < Math.min(width(after), LEAST * kept.prefHeight(-1))) {
        last = 0;
      }
    }
    double base = all().mapToDouble(Label::getBaselineOffset).max().orElse(0);
    double at = 0;
    at = place(before, at, first, base);
    at = place(Optional.of(kept), at, middle, base);
    place(after, at, last, base);
  }

  private double place(Optional<Label> label, double at, double width, double base) {
    label.ifPresent(
        one -> one.resizeRelocate(at, base - one.getBaselineOffset(), width, one.prefHeight(-1)));
    return at + width;
  }

  @Override
  public double getBaselineOffset() {
    return all().mapToDouble(Label::getBaselineOffset).max().orElse(0);
  }

  @Override
  protected double computeMinWidth(double height) {
    return 0;
  }

  @Override
  protected double computePrefWidth(double height) {
    return width(before) + kept.prefWidth(-1) + width(after);
  }

  @Override
  protected double computePrefHeight(double width) {
    return all().mapToDouble(label -> label.prefHeight(-1)).max().orElse(0);
  }

  @Override
  protected double computeMinHeight(double width) {
    return computePrefHeight(width);
  }
}
