package orgami.app.controls;

import javafx.scene.layout.Region;

/**
 * A page with a column at its left, and a divider between them that the user moves with the pointer
 * or with the arrows. The column gives way when there is little room for the page, but never below
 * its least width.
 */
public final class NavigationColumn extends Region {
  private static final double GRIP = 7;
  private static final double MIN = 180;
  private static final double MAX = 380;

  /** What the column leaves to the page as long as it is not at its least. */
  private static final double MAIN_MIN = 420;

  private final Region column;
  private final Region main;
  private final ThreePanes.Divider divider;
  private double chosen;

  /**
   * @param width that of the column at first
   * @param widthName what a screen reader says of the divider
   */
  public NavigationColumn(Region column, Region main, double width, String widthName) {
    this.column = column;
    this.main = main;
    this.chosen = width;
    divider = new ThreePanes.Divider(1, MIN, MAX, column::getWidth, this::choose);
    divider.setAccessibleText(widthName);
    column.setMinHeight(0);
    main.setMinSize(0, 0);
    // In the order of the focus.
    getChildren().setAll(column, divider, main);
  }

  private void choose(double width) {
    chosen = width;
    // Those who listen to the divider read the width at once.
    requestLayout();
    layout();
  }

  @Override
  protected void layoutChildren() {
    double least = Math.clamp(Math.ceil(column.minWidth(-1)), MIN, MAX);
    double width =
        Math.round(Math.clamp(getWidth() - MAIN_MIN, least, Math.clamp(chosen, least, MAX)));
    column.resizeRelocate(0, 0, width, getHeight());
    main.resizeRelocate(width, 0, Math.max(0, getWidth() - width), getHeight());
    divider.resizeRelocate(width - Math.ceil(GRIP / 2), 0, GRIP, getHeight());
  }
}
