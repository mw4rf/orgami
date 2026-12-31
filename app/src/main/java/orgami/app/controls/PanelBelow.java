package orgami.app.controls;

import java.util.OptionalDouble;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.layout.Region;

/**
 * Something with a panel under it, and a divider between them that the user moves with the pointer
 * or with Up and Down. The panel gives way when there is little room.
 */
public final class PanelBelow extends Region {
  private static final double GRIP = 7;

  /** The least height of the panel. */
  private static final double MIN = 120;

  private static final double MAX = 2000;

  /** What the panel leaves as long as it is not at its least. */
  private static final double MAIN_MIN = 160;

  private final Region main;
  private final Region panel;
  private final ThreePanes.Divider divider;
  private final double share;
  private final ObjectProperty<OptionalDouble> chosenHeight =
      new SimpleObjectProperty<>(this, "chosenHeight", OptionalDouble.empty());

  /**
   * @param heightName what a screen reader says of the divider
   * @param share the part of the whole that the panel takes until the user chooses its height; it
   *     takes its least height, as a stylesheet may give it one, where that is more
   */
  public PanelBelow(Region main, Region panel, String heightName, double share) {
    this.main = main;
    this.panel = panel;
    this.share = share;
    getStyleClass().add("panel-below");
    divider =
        new ThreePanes.Divider(
            Orientation.VERTICAL,
            -1,
            MIN,
            MAX,
            panel::getHeight,
            height -> {
              // No more than there is: else the way back would be a long one.
              chosenHeight.set(OptionalDouble.of(Math.min(height, most())));
              // Those who listen to the divider read the height at once.
              requestLayout();
              layout();
            });
    divider.getStyleClass().add("panel-divider");
    divider.setAccessibleText(heightName);
    for (Region part : new Region[] {main, panel}) {
      part.setMinSize(0, 0);
    }
    // In the order of the focus.
    getChildren().setAll(main, divider, panel);
    chosenHeight.subscribe(this::requestLayout);
  }

  /** The height that the user has given to the panel; empty until then. */
  public ObjectProperty<OptionalDouble> chosenHeightProperty() {
    return chosenHeight;
  }

  /** Shows the panel, or gives its room to what is over it. */
  public void setPanelShown(boolean shown) {
    if (panel.isVisible() != shown) {
      panel.setVisible(shown);
      divider.setVisible(shown);
      requestLayout();
    }
  }

  public boolean isPanelShown() {
    return panel.isVisible();
  }

  /** What the user moves to change the height of the panel. */
  public Node divider() {
    return divider;
  }

  private double firstHeight() {
    return Math.max(getHeight() * share, panel.minHeight(-1));
  }

  private double most() {
    return Math.max(MIN, getHeight() - MAIN_MIN);
  }

  @Override
  protected void layoutChildren() {
    if (!panel.isVisible()) {
      main.resizeRelocate(0, 0, getWidth(), getHeight());
      return;
    }
    double wanted = chosenHeight.get().orElseGet(this::firstHeight);
    double edge = Math.max(0, Math.round(getHeight() - Math.clamp(wanted, MIN, most())));
    main.resizeRelocate(0, 0, getWidth(), edge);
    panel.resizeRelocate(0, edge, getWidth(), getHeight() - edge);
    divider.resizeRelocate(0, edge - Math.ceil(GRIP / 2), getWidth(), GRIP);
  }

  @Override
  protected double computePrefWidth(double height) {
    return main.prefWidth(-1);
  }

  @Override
  protected double computePrefHeight(double width) {
    return main.prefHeight(width);
  }

  @Override
  protected double computeMinWidth(double height) {
    return 0;
  }

  @Override
  protected double computeMinHeight(double width) {
    return 0;
  }
}
