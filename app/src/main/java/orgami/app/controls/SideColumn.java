package orgami.app.controls;

import java.util.List;
import java.util.OptionalDouble;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.css.CssMetaData;
import javafx.css.PseudoClass;
import javafx.css.Styleable;
import javafx.css.StyleableProperty;
import javafx.css.StyleablePropertyFactory;
import javafx.scene.Node;
import javafx.scene.layout.Region;

/**
 * Something with a column at its right, and a divider between them that the user moves with the
 * pointer or with the arrows. The column gives way when there is little room. Where the stylesheet
 * gives a width as {@code -og-fold-width}, the column of a narrower page is under the rest, as wide
 * as the page, and nothing can be moved.
 */
public final class SideColumn extends Region {
  private static final double GRIP = 7;
  private static final double MIN = 140;
  private static final double MAX = 560;

  /** What the column leaves as long as it is not at its least. */
  private static final double MAIN_MIN = 320;

  /** The width until the user chooses one: wide enough for the dates of a list if there is room. */
  private static final double INITIAL_MIN = 240;

  private static final double INITIAL_MAX = 440;
  private static final double MAIN_WANTED = 480;

  private static final StyleablePropertyFactory<SideColumn> FACTORY =
      new StyleablePropertyFactory<>(Region.getClassCssMetaData());

  private static final PseudoClass STACKED = PseudoClass.getPseudoClass("stacked");

  /** The part of the height that a column under the rest has. */
  private static final double STACKED_SHARE = 0.4;

  private final Region main;
  private final Region column;
  private final ThreePanes.Divider divider;

  private boolean stacked;

  /** In the stylesheet, so that it follows the size of the text. */
  private final StyleableProperty<Number> foldWidth =
      FACTORY.createStyleableNumberProperty(
          this, "foldWidth", "-og-fold-width", one -> one.foldWidth, 0);

  private final double share;
  private final ObjectProperty<OptionalDouble> chosenWidth =
      new SimpleObjectProperty<>(this, "chosenWidth", OptionalDouble.empty());

  /**
   * @param widthName what a screen reader says of the divider
   * @param share the largest part of the whole that the column takes by itself, if that leaves it
   *     its least width
   */
  public SideColumn(Region main, Region column, String widthName, double share) {
    this.main = main;
    this.column = column;
    this.share = share;
    getStyleClass().add("side-column");
    divider =
        new ThreePanes.Divider(
            -1,
            MIN,
            MAX,
            column::getWidth,
            width -> {
              chosenWidth.set(OptionalDouble.of(width));
              // Those who listen to the divider read the width at once.
              requestLayout();
              layout();
            });
    divider.setAccessibleText(widthName);
    for (Region side : new Region[] {main, column}) {
      side.setMinSize(0, 0);
    }
    // In the order of the focus.
    getChildren().setAll(main, divider, column);
    chosenWidth.subscribe(this::requestLayout);
    widthProperty().subscribe(this::fold);
    ((ObservableValue<?>) foldWidth).subscribe(this::fold);
  }

  /** The width that the user has given to the column; empty until then. */
  public ObjectProperty<OptionalDouble> chosenWidthProperty() {
    return chosenWidth;
  }

  /** Shows the column, or gives its room to what is beside it. */
  public void setColumnShown(boolean shown) {
    if (column.isVisible() != shown) {
      column.setVisible(shown);
      divider.setVisible(shown && !stacked);
      requestLayout();
    }
  }

  private void fold() {
    boolean narrow = getWidth() < foldWidth.getValue().doubleValue();
    if (stacked != narrow) {
      stacked = narrow;
      column.pseudoClassStateChanged(STACKED, stacked);
      divider.setVisible(column.isVisible() && !stacked);
      requestLayout();
    }
  }

  /** What the user moves to change the width of the column. */
  public Node divider() {
    return divider;
  }

  @Override
  protected void layoutChildren() {
    if (!column.isVisible()) {
      main.resizeRelocate(0, 0, getWidth(), getHeight());
      return;
    }
    if (stacked) {
      double under = Math.round(getHeight() * STACKED_SHARE);
      main.resizeRelocate(0, 0, getWidth(), getHeight() - under);
      column.resizeRelocate(0, getHeight() - under, getWidth(), under);
      return;
    }
    double most = chosenWidth.get().orElseGet(this::initialWidth);
    double width = Math.clamp(getWidth() - MAIN_MIN, MIN, Math.clamp(most, MIN, MAX));
    double edge = Math.round(getWidth() - width);
    main.resizeRelocate(0, 0, edge, getHeight());
    column.resizeRelocate(edge, 0, getWidth() - edge, getHeight());
    divider.resizeRelocate(edge - Math.ceil(GRIP / 2), 0, GRIP, getHeight());
  }

  private double initialWidth() {
    double room = Math.min(getWidth() - MAIN_WANTED, Math.floor(getWidth() * share));
    return Math.clamp(room, INITIAL_MIN, INITIAL_MAX);
  }

  @Override
  protected double computePrefWidth(double height) {
    return MAIN_WANTED + INITIAL_MIN;
  }

  @Override
  public List<CssMetaData<? extends Styleable, ?>> getCssMetaData() {
    return FACTORY.getCssMetaData();
  }
}
