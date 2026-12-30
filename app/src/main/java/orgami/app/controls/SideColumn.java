package orgami.app.controls;

import javafx.scene.Node;
import javafx.scene.layout.Region;

/**
 * Something with a column at its right, and a divider between them that the user moves with the
 * pointer or with the arrows. The column gives way when there is little room.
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

  private final Region main;
  private final Region column;
  private final ThreePanes.Divider divider;

  /** What the user has chosen, or 0. */
  private double wanted;

  /**
   * @param widthName what a screen reader says of the divider
   */
  public SideColumn(Region main, Region column, String widthName) {
    this.main = main;
    this.column = column;
    divider =
        new ThreePanes.Divider(
            -1,
            MIN,
            MAX,
            column::getWidth,
            width -> {
              wanted = width;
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
  }

  /** Shows the column, or gives its room to what is beside it. */
  public void setColumnShown(boolean shown) {
    if (column.isVisible() != shown) {
      column.setVisible(shown);
      divider.setVisible(shown);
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
    double most =
        wanted > 0 ? wanted : Math.clamp(getWidth() - MAIN_WANTED, INITIAL_MIN, INITIAL_MAX);
    double width = Math.clamp(getWidth() - MAIN_MIN, MIN, most);
    double edge = Math.round(getWidth() - width);
    main.resizeRelocate(0, 0, edge, getHeight());
    column.resizeRelocate(edge, 0, getWidth() - edge, getHeight());
    divider.resizeRelocate(edge - Math.ceil(GRIP / 2), 0, GRIP, getHeight());
  }

  @Override
  protected double computePrefWidth(double height) {
    return MAIN_WANTED + INITIAL_MIN;
  }
}
