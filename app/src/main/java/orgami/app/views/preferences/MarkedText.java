package orgami.app.views.preferences;

import java.util.List;
import javafx.geometry.Orientation;
import javafx.scene.layout.Region;
import javafx.scene.shape.Path;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

/** A text that wraps, with a soft colour behind some of its letters. */
final class MarkedText extends Region {
  private final Text text = new Text();
  private final TextFlow flow = new TextFlow(text);
  private final Path mark = new Path();
  private List<FoldedText.Range> ranges = List.of();

  MarkedText(String style) {
    getStyleClass().addAll("marked-text", style);
    text.getStyleClass().add("marked-letters");
    mark.getStyleClass().add("mark");
    mark.setManaged(false);
    getChildren().setAll(mark, flow);
  }

  /** Shows a text with the words that it has. */
  void show(FoldedText shown, List<String> words) {
    text.setText(shown.text());
    ranges = shown.ranges(words);
    requestLayout();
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
    return snappedLeftInset() + Math.ceil(flow.prefWidth(-1)) + snappedRightInset();
  }

  @Override
  protected double computeMinHeight(double width) {
    return computePrefHeight(width);
  }

  @Override
  protected double computePrefHeight(double width) {
    double edges = snappedLeftInset() + snappedRightInset();
    return snappedTopInset()
        + Math.ceil(flow.prefHeight(width < 0 ? -1 : Math.max(0, width - edges)))
        + snappedBottomInset();
  }

  @Override
  protected void layoutChildren() {
    double x = snappedLeftInset();
    double y = snappedTopInset();
    flow.resizeRelocate(
        x,
        y,
        Math.max(0, getWidth() - x - snappedRightInset()),
        Math.max(0, getHeight() - y - snappedBottomInset()));
    flow.layout();
    mark.getElements().clear();
    for (FoldedText.Range range : ranges) {
      mark.getElements().addAll(flow.getRangeShape(range.start(), range.end(), false));
    }
    mark.setLayoutX(x);
    mark.setLayoutY(y);
  }
}
