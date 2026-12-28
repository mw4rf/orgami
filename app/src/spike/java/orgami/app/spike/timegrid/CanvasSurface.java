package orgami.app.spike.timegrid;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.IntStream;
import javafx.beans.Observable;
import javafx.css.CssMetaData;
import javafx.css.Styleable;
import javafx.css.StyleableProperty;
import javafx.css.StyleablePropertyFactory;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import orgami.app.spike.timegrid.layout.GridGeometry;
import orgami.app.spike.timegrid.layout.SampleWeek;

/**
 * A canvas that covers the viewport and follows it when the grid scrolls: its size, and so its
 * texture, does not depend on the height of the grid. It paints the grid lines, then what its owner
 * adds, in the coordinates of the whole grid.
 *
 * <p>A canvas takes no style from CSS. The colours are styleable properties of this region, set by
 * the stylesheet like any other. The painting runs in the layout pass, after the CSS pass, so a
 * change of theme is painted in the pulse that applies it.
 */
final class CanvasSurface extends Region {
  private static final StyleablePropertyFactory<CanvasSurface> FACTORY =
      new StyleablePropertyFactory<>(Region.getClassCssMetaData());
  private static final Font HOUR_FONT = Font.font(10);

  private final GridState state;
  private final Consumer<GraphicsContext> painter;
  private final Canvas canvas = new Canvas();
  private final StyleableProperty<Color> line = color("line", surface -> surface.line);
  private final StyleableProperty<Color> hour = color("hour", surface -> surface.hour);
  private final StyleableProperty<Color> now = color("now", surface -> surface.now);
  private final List<StyleableProperty<Color>> categories =
      IntStream.range(0, SampleWeek.CATEGORIES)
          .mapToObj(i -> color("category-" + i, surface -> surface.categories.get(i)))
          .toList();

  CanvasSurface(GridState state, Consumer<GraphicsContext> painter) {
    this.state = state;
    this.painter = painter;
    getStyleClass().add("canvas-surface");
    getChildren().add(canvas);
    setManaged(false);
  }

  /** Declares the CSS property {@code -grid-NAME-color}; a new value repaints the canvas. */
  private StyleableProperty<Color> color(
      String name, Function<CanvasSurface, StyleableProperty<Color>> property) {
    StyleableProperty<Color> color =
        FACTORY.createStyleableColorProperty(
            this, name + "Color", "-grid-" + name + "-color", property, Color.GRAY);
    ((Observable) color).addListener(observable -> repaint());
    return color;
  }

  @Override
  public List<CssMetaData<? extends Styleable, ?>> getCssMetaData() {
    return FACTORY.getCssMetaData();
  }

  Color nowColor() {
    return now.getValue();
  }

  Color categoryColor(int category) {
    return categories.get(category).getValue();
  }

  /** Paints the canvas again in the next layout pass. */
  void repaint() {
    // One pixel more than the viewport: the scroll pane rounds the position to a pixel.
    resizeRelocate(
        0, Math.floor(state.top), state.geometry.width() + 1, Math.ceil(state.viewportHeight) + 1);
    requestLayout();
  }

  @Override
  protected void layoutChildren() {
    canvas.setWidth(getWidth());
    canvas.setHeight(getHeight());
    GraphicsContext graphics = canvas.getGraphicsContext2D();
    graphics.setTransform(1, 0, 0, 1, 0, 0);
    graphics.clearRect(0, 0, getWidth(), getHeight());
    graphics.translate(0, -getLayoutY());
    paintLines(graphics);
    painter.accept(graphics);
  }

  private void paintLines(GraphicsContext graphics) {
    GridGeometry geometry = state.geometry;
    graphics.setTextBaseline(VPos.TOP);
    graphics.setFont(HOUR_FONT);
    int firstHour = Math.max(0, (int) (state.firstMinute() / 60) - 1);
    int lastHour = Math.min(23, (int) (state.lastMinute() / 60));
    for (int i = firstHour; i <= lastHour; i++) {
      double y = Math.floor(geometry.yOf(i * 60));
      graphics.setFill(line.getValue());
      graphics.fillRect(geometry.gutter(), y, geometry.width() - geometry.gutter(), 1);
      graphics.setFill(hour.getValue());
      graphics.fillText(HourLabel.text(i), 4, y);
    }
    graphics.setFill(line.getValue());
    for (int day = 0; day <= geometry.days(); day++) {
      graphics.fillRect(geometry.xOf(day), getLayoutY(), 1, getHeight());
    }
  }
}
