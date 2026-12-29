package orgami.app.controls;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * Sidebar, content and inspector, side by side with a divider between two of them.
 *
 * <p>Not a {@code SplitPane}: that one places its dividers by fractions of its width, so side panes
 * that keep their width, disappear and come back would have to be computed against it.
 */
public final class ThreePanes extends Region {
  /** Width of the area that takes the pointer, around a line of one pixel. */
  private static final double GRIP = 7;

  private static final double KEY_STEP = 16;

  private final ObjectProperty<PaneLayout> layout =
      new SimpleObjectProperty<>(this, "layout", PaneLayout.DEFAULT);
  private final StackPane sidebar = pane("sidebar-pane");
  private final StackPane content = pane("content-pane");
  private final StackPane inspector = pane("inspector-pane");
  private final Divider sidebarDivider =
      new Divider(
          1,
          PaneLayout.SIDEBAR_MIN,
          PaneLayout.SIDEBAR_MAX,
          sidebar::getWidth,
          width -> layout.set(layout.get().withSidebarWidth(width)));
  private final Divider inspectorDivider =
      new Divider(
          -1,
          PaneLayout.INSPECTOR_MIN,
          PaneLayout.INSPECTOR_MAX,
          inspector::getWidth,
          width -> layout.set(layout.get().withInspectorWidth(width)));

  /** Makes empty panes; the names are those that a screen reader gives to the dividers. */
  public ThreePanes(String sidebarWidthName, String inspectorWidthName) {
    getStyleClass().add("three-panes");
    sidebarDivider.setAccessibleText(sidebarWidthName);
    inspectorDivider.setAccessibleText(inspectorWidthName);
    // In the order of the focus: a divider comes after the pane on its left.
    getChildren().setAll(sidebar, sidebarDivider, content, inspectorDivider, inspector);
    layout.addListener((_, _, _) -> requestLayout());
  }

  public void setSidebar(Node node) {
    sidebar.getChildren().setAll(node);
  }

  public void setContent(Node node) {
    content.getChildren().setAll(node);
  }

  public void setInspector(Node node) {
    inspector.getChildren().setAll(node);
  }

  /** What the user has chosen; to remember and to restore. */
  public ObjectProperty<PaneLayout> layoutProperty() {
    return layout;
  }

  public BooleanBinding sidebarVisible() {
    return Bindings.createBooleanBinding(
        () -> layout.get().in(getWidth()).sidebar() > 0, layout, widthProperty());
  }

  public BooleanBinding inspectorVisible() {
    return Bindings.createBooleanBinding(
        () -> layout.get().in(getWidth()).inspector() > 0, layout, widthProperty());
  }

  public void toggleSidebar() {
    layout.set(layout.get().toggleSidebar(getWidth()));
  }

  public void toggleInspector() {
    layout.set(layout.get().toggleInspector(getWidth()));
  }

  @Override
  protected void layoutChildren() {
    double height = getHeight();
    PaneLayout.Widths widths = layout.get().in(getWidth());
    double left = Math.round(widths.sidebar());
    double right = Math.round(getWidth() - widths.inspector());
    place(sidebar, sidebarDivider, 0, left, left);
    place(inspector, inspectorDivider, right, getWidth() - right, right);
    content.resizeRelocate(left, 0, right - left, height);
  }

  private void place(Region pane, Divider divider, double x, double width, double edge) {
    pane.setVisible(width > 0);
    divider.setVisible(width > 0);
    pane.resizeRelocate(x, 0, width, getHeight());
    divider.resizeRelocate(edge - Math.ceil(GRIP / 2), 0, GRIP, getHeight());
  }

  @Override
  protected double computePrefWidth(double height) {
    return PaneLayout.SIDEBAR_MIN + PaneLayout.CONTENT_MIN + PaneLayout.INSPECTOR_MIN;
  }

  private static StackPane pane(String styleClass) {
    StackPane pane = new StackPane();
    pane.getStyleClass().add(styleClass);
    pane.setMinSize(0, 0);
    return pane;
  }

  /** The edge of a side pane: dragged, or moved with the arrows when it has the focus. */
  private static final class Divider extends Region {
    private final int direction;
    private final double min;
    private final double max;
    private final DoubleSupplier width;
    private final DoubleConsumer resize;
    private double pressedAt;
    private double pressedWidth;

    /**
     * @param direction 1 if the pane grows when the divider goes to the right, else -1
     */
    Divider(int direction, double min, double max, DoubleSupplier width, DoubleConsumer resize) {
      this.direction = direction;
      this.min = min;
      this.max = max;
      this.width = width;
      this.resize = resize;
      getStyleClass().add("pane-divider");
      setFocusTraversable(true);
      // In front of the panes that it overlaps, without a change of the order of the focus.
      setViewOrder(-1);
      // JavaFX has no role for a splitter; a slider has the same attributes.
      setAccessibleRole(AccessibleRole.SLIDER);
      setOnMousePressed(event -> {
        pressedAt = event.getSceneX();
        pressedWidth = width.getAsDouble();
        event.consume();
      });
      setOnMouseDragged(event -> {
        resizeTo(pressedWidth + direction * (event.getSceneX() - pressedAt));
        event.consume();
      });
      setOnKeyPressed(this::keyPressed);
    }

    private void keyPressed(KeyEvent event) {
      switch (event.getCode()) {
        case LEFT -> resizeTo(width.getAsDouble() - direction * KEY_STEP);
        case RIGHT -> resizeTo(width.getAsDouble() + direction * KEY_STEP);
        default -> {
          return;
        }
      }
      event.consume();
    }

    private void resizeTo(double wanted) {
      resize.accept(Math.clamp(wanted, min, max));
      notifyAccessibleAttributeChanged(AccessibleAttribute.VALUE);
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
      return switch (attribute) {
        case VALUE -> width.getAsDouble();
        case MIN_VALUE -> min;
        case MAX_VALUE -> max;
        case ORIENTATION -> Orientation.HORIZONTAL;
        default -> super.queryAccessibleAttribute(attribute, parameters);
      };
    }
  }
}
