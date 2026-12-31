package orgami.app.controls;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.geometry.HPos;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.geometry.VPos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * Sidebar, content and inspector, side by side with a divider between two of them; or the content
 * alone, with the sidebar and the inspector as drawers that come over it from their edge. One
 * drawer is open at a time. It has the keyboard, and gives it back when it closes. Which one is
 * open is not a part of the {@link PaneLayout}, which stays as it was.
 *
 * <p>Not a {@code SplitPane}: that one places its dividers by fractions of its width, so side panes
 * that keep their width, disappear and come back would have to be computed against it.
 */
public final class ThreePanes extends Region {
  /** Width of the area that takes the pointer, around a line of one pixel. */
  private static final double GRIP = 7;

  private static final double KEY_STEP = 16;
  private static final PseudoClass COLUMN = PseudoClass.getPseudoClass("column");

  /** A pane that can be a drawer. */
  public enum Side {
    SIDEBAR,
    INSPECTOR
  }

  /** The keys that move the focus from one control to another. */
  private static final Set<KeyCode> MOVES =
      Set.of(KeyCode.TAB, KeyCode.UP, KeyCode.DOWN, KeyCode.LEFT, KeyCode.RIGHT);

  private final ObjectProperty<PaneLayout> layout =
      new SimpleObjectProperty<>(this, "layout", PaneLayout.DEFAULT);
  private final StackPane sidebar = pane("sidebar-pane");
  private final ContentPane content = new ContentPane();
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

  private final BooleanProperty drawers = new SimpleBooleanProperty(this, "drawers");

  /** Whether the sidebar is at the right, or comes from there when it is a drawer. */
  private boolean sidebarOnRight;

  /** What a drawer leaves in sight of the content; 0 if it takes the whole width. */
  private double drawerRest = PaneLayout.DRAWER_REST;

  /** The drawer that is open, or null. */
  private final ReadOnlyObjectWrapper<Side> drawer = new ReadOnlyObjectWrapper<>(this, "drawer");

  /** Dims what is behind a drawer. */
  private final Region veil = new Region();

  private final ObservableValue<Node> focusOwner =
      sceneProperty().flatMap(Scene::focusOwnerProperty);
  private final EventHandler<KeyEvent> keepInFront = this::keepInFront;

  /** What had the keyboard last in each pane. */
  private final Map<Node, Node> lastFocused = new HashMap<>();

  /** What had the keyboard before a drawer was opened; null if that is not known. */
  private Node before;

  private Runnable focusContent = () -> getScene().getRoot().requestFocus();

  /** Makes empty panes; the names are those that a screen reader gives to the dividers. */
  public ThreePanes(String sidebarWidthName, String inspectorWidthName) {
    getStyleClass().add("three-panes");
    sidebarDivider.setAccessibleText(sidebarWidthName);
    inspectorDivider.setAccessibleText(inspectorWidthName);
    // In the order of the focus: a divider comes after the pane on its left.
    getChildren().setAll(sidebar, sidebarDivider, content, inspectorDivider, inspector, veil);
    layout.addListener((_, _, _) -> requestLayout());
    veil.getStyleClass().add("drawer-veil");
    veil.setVisible(false);
    veil.setViewOrder(-2);
    // A help for the mouse alone: the keys and a screen reader have Escape and the command.
    veil.addEventHandler(MouseEvent.ANY, MouseEvent::consume);
    veil.addEventHandler(MouseEvent.MOUSE_CLICKED, _ -> closeDrawer());
    veil.addEventHandler(ScrollEvent.ANY, ScrollEvent::consume);
    // The list of the sidebar takes Escape and does nothing with it.
    sidebar.addEventFilter(KeyEvent.KEY_PRESSED, this::closeOnEscape);
    // Elsewhere an editor or a field may want it first.
    content.addEventHandler(KeyEvent.KEY_PRESSED, this::closeOnEscape);
    inspector.addEventHandler(KeyEvent.KEY_PRESSED, this::closeOnEscape);
    sidebarDivider.addEventHandler(KeyEvent.KEY_PRESSED, this::closeOnEscape);
    inspectorDivider.addEventHandler(KeyEvent.KEY_PRESSED, this::closeOnEscape);
    focusOwner.addListener((_, _, now) -> focused(now));
    sceneProperty()
        .subscribe((old, now) -> {
          if (old != null) {
            old.removeEventFilter(KeyEvent.KEY_PRESSED, keepInFront);
          }
          if (now != null) {
            now.addEventFilter(KeyEvent.KEY_PRESSED, keepInFront);
          }
        });
  }

  public void setSidebar(Node node) {
    show(sidebar, node);
  }

  public void setContent(Node node) {
    show(content, node);
  }

  public void setInspector(Node node) {
    show(inspector, node);
  }

  /** A node that is put back would lose the keyboard. */
  private static void show(StackPane pane, Node node) {
    if (!pane.getChildren().equals(List.of(node))) {
      pane.getChildren().setAll(node);
    }
  }

  /**
   * Limits the width of the content, which is then in the middle.
   *
   * @param measure infinite for no limit
   */
  public void setMeasure(double measure) {
    content.measure = measure;
    content.pseudoClassStateChanged(COLUMN, Double.isFinite(measure));
    content.requestLayout();
  }

  /**
   * Limits the width of a drawer.
   *
   * @param rest what it leaves in sight of the content; 0 to have it take the whole width
   */
  public void setDrawerRest(double rest) {
    drawerRest = rest;
    requestLayout();
  }

  /**
   * Has the sidebar at the right, or at the left. Beside the content the inspector is then on the
   * other side; as a drawer it always comes from the right.
   */
  public void setSidebarOnRight(boolean value) {
    sidebarOnRight = value;
    orderParts();
    requestLayout();
  }

  /** The focus goes from the left to the right. */
  private void orderParts() {
    List<Node> parts = List.of(sidebar, sidebarDivider, content, inspectorDivider, inspector);
    List<Node> all = new ArrayList<>(isSwapped() ? parts.reversed() : parts);
    all.add(veil);
    if (!getChildren().equals(all)) {
      // None of them leaves the window, so that the keyboard stays where it is.
      all.forEach(Node::toFront);
    }
  }

  private boolean isSwapped() {
    return sidebarOnRight && !drawers.get();
  }

  /** Has the side panes beside the content, or as drawers over it, closed at first. */
  public void setDrawers(boolean value) {
    if (drawers.get() == value) {
      return;
    }
    closeDrawer();
    drawers.set(value);
    orderParts();
    requestLayout();
    Node owner = focusOwner.getValue();
    boolean hides =
        value && isInside(owner, this) && !isInside(owner, content)
            || owner != null && !isInSight(owner);
    if (getScene() != null && getWidth() > 0) {
      if (hides) {
        focusContent.run();
      }
      layout();
    }
  }

  /** The drawer that is open; null if none is. */
  public ReadOnlyObjectProperty<Side> drawerProperty() {
    return drawer.getReadOnlyProperty();
  }

  /** Sets what gives the keyboard to the content, when nothing there had it before a drawer. */
  public void setOnFocusContent(Runnable action) {
    focusContent = action;
  }

  /** What the user has chosen; to remember and to restore. */
  public ObjectProperty<PaneLayout> layoutProperty() {
    return layout;
  }

  public BooleanBinding sidebarVisible() {
    return Bindings.createBooleanBinding(
        () ->
            drawers.get()
                ? drawer.get() == Side.SIDEBAR
                : layout.get().in(getWidth()).sidebar() > 0,
        layout,
        widthProperty(),
        drawers,
        drawer);
  }

  public BooleanBinding inspectorVisible() {
    return Bindings.createBooleanBinding(
        () ->
            drawers.get()
                ? drawer.get() == Side.INSPECTOR
                : layout.get().in(getWidth()).inspector() > 0,
        layout,
        widthProperty(),
        drawers,
        drawer);
  }

  public void toggleSidebar() {
    if (drawers.get()) {
      toggle(Side.SIDEBAR);
    } else {
      layout.set(layout.get().toggleSidebar(getWidth()));
    }
  }

  public void toggleInspector() {
    if (drawers.get()) {
      toggle(Side.INSPECTOR);
    } else {
      layout.set(layout.get().toggleInspector(getWidth()));
    }
  }

  // --- Drawers ---------------------------------------------------------------

  private void toggle(Side side) {
    if (drawer.get() == side) {
      closeDrawer();
      return;
    }
    if (drawer.get() == null) {
      before = placeToComeBackTo();
    }
    drawer.set(side);
    // What is not in sight yet cannot have the keyboard.
    requestLayout();
    layout();
    StackPane pane = side == Side.SIDEBAR ? sidebar : inspector;
    enter(
        Optional.ofNullable(lastFocused.get(pane))
            .filter(node -> isInside(node, pane) && canHaveFocus(node))
            .or(() -> firstStop(pane))
            .orElse(pane));
  }

  /** A field selects its text when it gets the keyboard, and the next key would replace it. */
  private static void enter(Node node) {
    node.requestFocus();
    if (node instanceof TextInputControl field) {
      field.end();
    }
  }

  /**
   * Closes the drawer that is open and gives the keyboard back to what had it before.
   *
   * @return whether one was open
   */
  public boolean closeDrawer() {
    if (drawer.get() == null) {
      return false;
    }
    Node owner = focusOwner.getValue();
    // Somebody who has gone elsewhere, such as to the search field, stays there.
    boolean gives =
        !isInside(owner, content)
            && (!isInSight(owner)
                || owner == getScene().getRoot()
                || owner instanceof ButtonBase
                || isInside(owner, this));
    Node back = before;
    before = null;
    drawer.set(null);
    if (gives && getScene() != null) {
      if (canHaveFocus(back)) {
        back.requestFocus();
      } else {
        focusContent.run();
      }
    }
    requestLayout();
    layout();
    return true;
  }

  /** A click on the button of a drawer gives it the keyboard, which nobody wants back there. */
  private Node placeToComeBackTo() {
    Node owner = focusOwner.getValue();
    return owner instanceof ButtonBase && !owner.isFocusVisible() && !isInside(owner, content)
        ? lastFocused.get(content)
        : owner;
  }

  private void focused(Node now) {
    for (StackPane pane : List.of(sidebar, content, inspector)) {
      if (isInside(now, pane)) {
        lastFocused.put(pane, now);
      }
    }
    boolean hides = drawer.get() != null && drawerRest == 0;
    if ((drawer.get() == Side.SIDEBAR || hides) && isInside(now, content)) {
      // A command has gone to a page: a place is chosen, or nothing of the page would be seen.
      closeDrawer();
    }
  }

  private void closeOnEscape(KeyEvent event) {
    if (event.getCode() == KeyCode.ESCAPE && closeDrawer()) {
      event.consume();
    }
  }

  /** The keys do not go to what is behind a drawer. */
  private void keepInFront(KeyEvent event) {
    if (drawer.get() == null
        || !MOVES.contains(event.getCode())
        || event.isShortcutDown()
        || event.isAltDown()) {
      return;
    }
    if (!isInside(focusOwner.getValue(), content)) {
      // Only while this key is handled: what is disabled looks so.
      content.setDisable(true);
      Platform.runLater(() -> content.setDisable(false));
    } else if (event.getCode() == KeyCode.TAB) {
      StackPane pane = drawer.get() == Side.SIDEBAR ? sidebar : inspector;
      enter(firstStop(pane).orElse(pane));
      event.consume();
    }
  }

  private static Optional<Node> firstStop(Node node) {
    if (!node.isVisible() || node.isDisabled()) {
      return Optional.empty();
    }
    if (node.isFocusTraversable()) {
      return Optional.of(node);
    }
    return node instanceof Parent parent
        ? parent.getChildrenUnmodifiable().stream()
            .flatMap(child -> firstStop(child).stream())
            .findFirst()
        : Optional.empty();
  }

  private boolean canHaveFocus(Node node) {
    return node != null && node.getScene() == getScene() && !node.isDisabled() && isInSight(node);
  }

  /** Whether a node and all that it is in are visible. */
  static boolean isInSight(Node node) {
    for (Node one = node; one != null; one = one.getParent()) {
      if (!one.isVisible()) {
        return false;
      }
    }
    return node != null;
  }

  private static boolean isInside(Node node, Node one) {
    for (Node at = node; at != null; at = at.getParent()) {
      if (at == one) {
        return true;
      }
    }
    return false;
  }

  // --- Layout ----------------------------------------------------------------

  @Override
  protected void layoutChildren() {
    veil.setVisible(drawer.get() != null);
    if (drawers.get()) {
      placeDrawers();
      return;
    }
    double height = getHeight();
    PaneLayout.Widths widths = layout.get().in(getWidth());
    boolean swapped = isSwapped();
    double left = Math.round(swapped ? widths.inspector() : widths.sidebar());
    double right = Math.round(getWidth() - (swapped ? widths.sidebar() : widths.inspector()));
    sidebarDivider.direction = swapped ? -1 : 1;
    inspectorDivider.direction = swapped ? 1 : -1;
    place(
        swapped ? inspector : sidebar, swapped ? inspectorDivider : sidebarDivider, 0, left, left);
    place(
        swapped ? sidebar : inspector,
        swapped ? sidebarDivider : inspectorDivider,
        right,
        getWidth() - right,
        right);
    content.resizeRelocate(left, 0, right - left, height);
  }

  private void placeDrawers() {
    double total = getWidth();
    PaneLayout widths = layout.get();
    double chosen =
        drawer.get() == Side.SIDEBAR ? Math.round(widths.sidebarDrawer(total, drawerRest)) : 0;
    double right =
        drawer.get() == Side.INSPECTOR ? Math.round(widths.inspectorDrawer(total, drawerRest)) : 0;
    content.resizeRelocate(0, 0, total, getHeight());
    veil.resizeRelocate(0, 0, total, getHeight());
    double from = sidebarOnRight ? total - chosen : 0;
    sidebarDivider.direction = sidebarOnRight ? -1 : 1;
    place(sidebar, sidebarDivider, from, chosen, sidebarOnRight ? from : chosen);
    inspectorDivider.direction = -1;
    place(inspector, inspectorDivider, total - right, right, total - right);
  }

  private void place(Region pane, Divider divider, double x, double width, double edge) {
    // A drawer is in front of the veil, which is in front of the content and its divider.
    pane.setViewOrder(drawers.get() ? -3 : 0);
    divider.setViewOrder(drawers.get() ? -4 : -1);
    pane.setVisible(width > 0);
    // One that takes the whole width has no edge to move.
    divider.setVisible(width > 0 && width < getWidth());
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

  /** The page that is shown, in the middle of the pane when it is narrower. */
  private static final class ContentPane extends StackPane {
    private double measure = Double.POSITIVE_INFINITY;

    ContentPane() {
      getStyleClass().add("content-pane");
      setMinSize(0, 0);
      setOnScroll(this::scrolled);
    }

    @Override
    protected void layoutChildren() {
      Column column = Column.in(getWidth(), measure);
      for (Node child : getManagedChildren()) {
        layoutInArea(
            child, column.x(), 0, column.width(), getHeight(), 0, HPos.CENTER, VPos.CENTER);
      }
    }

    /** The wheel beside the column moves what is in it. */
    private void scrolled(ScrollEvent event) {
      Column column = Column.in(getWidth(), measure);
      if (event.getTarget() != this || column.x() == 0) {
        return;
      }
      Point2D middle = localToScene(getWidth() / 2, event.getY());
      Node under = at(this, middle);
      if (under != this) {
        Event.fireEvent(under, event.copyFor(this, under));
        event.consume();
      }
    }

    private static Node at(Node node, Point2D place) {
      if (node instanceof Parent parent) {
        for (Node child : parent.getChildrenUnmodifiable().reversed()) {
          if (child.isVisible()
              && !child.isMouseTransparent()
              && child.contains(child.sceneToLocal(place))) {
            return at(child, place);
          }
        }
      }
      return node;
    }
  }

  /** Where a page of text is in a wider pane. */
  record Column(double x, double width) {
    static Column in(double total, double measure) {
      double width = Math.min(total, measure);
      return new Column(Math.round((total - width) / 2), width);
    }
  }

  /**
   * The edge of a side pane, or of one below the rest: dragged, or moved with the arrows when it
   * has the focus. The width of a pane below is its height.
   */
  static final class Divider extends Region {
    /** 1 if the pane grows when the divider goes to the right, else -1. */
    private int direction;

    /** The way in which the divider goes. */
    private final Orientation orientation;

    private final double min;
    private final double max;
    private final DoubleSupplier width;
    private final DoubleConsumer resize;
    private double pressedAt;
    private double pressedWidth;

    Divider(int direction, double min, double max, DoubleSupplier width, DoubleConsumer resize) {
      this(Orientation.HORIZONTAL, direction, min, max, width, resize);
    }

    Divider(
        Orientation orientation,
        int direction,
        double min,
        double max,
        DoubleSupplier width,
        DoubleConsumer resize) {
      this.orientation = orientation;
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
        pressedAt = place(event);
        pressedWidth = width.getAsDouble();
        event.consume();
      });
      setOnMouseDragged(event -> {
        resizeTo(pressedWidth + this.direction * (place(event) - pressedAt));
        event.consume();
      });
      setOnKeyPressed(this::keyPressed);
    }

    private double place(MouseEvent event) {
      return orientation == Orientation.HORIZONTAL ? event.getSceneX() : event.getSceneY();
    }

    private void keyPressed(KeyEvent event) {
      boolean across = orientation == Orientation.HORIZONTAL;
      if (event.getCode() == (across ? KeyCode.LEFT : KeyCode.UP)) {
        resizeTo(width.getAsDouble() - direction * KEY_STEP);
      } else if (event.getCode() == (across ? KeyCode.RIGHT : KeyCode.DOWN)) {
        resizeTo(width.getAsDouble() + direction * KEY_STEP);
      } else {
        return;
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
        case ORIENTATION -> orientation;
        default -> super.queryAccessibleAttribute(attribute, parameters);
      };
    }
  }
}
