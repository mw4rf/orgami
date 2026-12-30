package orgami.app.controls;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.value.ObservableValue;
import javafx.css.CssMetaData;
import javafx.css.Styleable;
import javafx.css.StyleableProperty;
import javafx.css.StyleablePropertyFactory;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.geometry.VPos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.ZoomEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import orgami.app.links.MapPicture;
import orgami.engine.links.LinkMap.Edge;

/**
 * Draws a {@link MapPicture}: a point for each file, a line for the links between two, and the
 * names that have room. The colours are those of the theme. It is drawn at most once for each frame
 * of the window.
 *
 * <p>A click selects a point, a double click or Enter opens it. A drag, the wheel and Shift with an
 * arrow move the map; the wheel with the key of the shortcuts, two fingers, and that key with plus,
 * minus and zero change its scale. An arrow goes to the nearest point on that side.
 */
public final class LinkMapView extends Region {
  private static final StyleablePropertyFactory<LinkMapView> FACTORY =
      new StyleablePropertyFactory<>(Region.getClassCssMetaData());

  /** What is left free around the map when all of it is in sight. */
  private static final double MARGIN = 36;

  private static final double STEP = 1.25;
  private static final double CLOSEST = 400;
  private static final double SMALLEST = 2.5;
  private static final double LARGEST = 13;

  /** How far from a point a click still means it. */
  private static final double REACH = 7;

  private static final int LABELS = 80;

  /** How many names are tried for a picture. */
  private static final int TRIED = 400;

  private static final int CROWD = 300;
  private static final int MANY_LINES = 1_500;

  private final Canvas canvas = new Canvas();
  private final StyleableProperty<Font> font =
      FACTORY.createStyleableFontProperty(
          this, "font", "-fx-font", view -> view.font, Font.getDefault(), true);
  private final StyleableProperty<Paint> line = paint("line");
  private final StyleableProperty<Paint> lineOfSelected = paint("line-selected");
  private final StyleableProperty<Paint> point = paint("point");
  private final StyleableProperty<Paint> pointOfSelected = paint("point-selected");
  private final StyleableProperty<Paint> ring = paint("ring");
  private final StyleableProperty<Paint> label = paint("label");
  private final StyleableProperty<Paint> ground = paint("ground");

  private final ReadOnlyIntegerWrapper selected = new ReadOnlyIntegerWrapper(-1);
  private MapPicture picture = MapPicture.EMPTY;
  private int[][] neighbours = new int[0][];

  /** The points from the one with the most neighbours. */
  private int[] byWeight = new int[0];

  private final Map<String, Double> widths = new HashMap<>();
  private IntConsumer onOpen = _ -> {};

  /** Pixels for a unit of the layout, and where its middle is. */
  private double scale = 1;

  private double originX;
  private double originY;

  /** Whether all of the map is to be in sight, also when the size changes. */
  private boolean fitted = true;

  private boolean stale = true;
  private Point2D held = Point2D.ZERO;
  private boolean dragged;
  private int hovered = -1;

  /**
   * @param name what a screen reader calls the map
   */
  public LinkMapView(String name) {
    ((ObservableValue<?>) font)
        .addListener((_, _, _) -> {
          widths.clear();
          redraw();
        });
    getStyleClass().add("link-map");
    setAccessibleRole(AccessibleRole.IMAGE_VIEW);
    setAccessibleText(name);
    setFocusTraversable(true);
    setMinSize(0, 0);
    canvas.setManaged(false);
    getChildren().add(canvas);
    Rectangle clip = new Rectangle();
    clip.widthProperty().bind(widthProperty());
    clip.heightProperty().bind(heightProperty());
    setClip(clip);
    focusedProperty().addListener(_ -> redraw());
    selected.addListener(_ -> {
      notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
      redraw();
    });
    addEventHandler(KeyEvent.KEY_PRESSED, this::press);
    addEventHandler(
        MouseEvent.MOUSE_PRESSED,
        event -> {
          requestFocus();
          held = new Point2D(event.getX(), event.getY());
          dragged = false;
          event.consume();
        });
    addEventHandler(MouseEvent.MOUSE_DRAGGED, this::drag);
    addEventHandler(MouseEvent.MOUSE_CLICKED, this::click);
    addEventHandler(MouseEvent.MOUSE_MOVED, event -> hover(at(event.getX(), event.getY())));
    addEventHandler(MouseEvent.MOUSE_EXITED, _ -> hover(-1));
    addEventHandler(
        ScrollEvent.SCROLL,
        event -> {
          if (event.isShortcutDown()) {
            zoom(Math.pow(1.002, event.getDeltaY()), event.getX(), event.getY());
          } else {
            move(event.getDeltaX(), event.getDeltaY());
          }
          event.consume();
        });
    addEventHandler(
        ZoomEvent.ZOOM,
        event -> {
          zoom(event.getZoomFactor(), event.getX(), event.getY());
          event.consume();
        });
  }

  private StyleableProperty<Paint> paint(String name) {
    StyleableProperty<Paint> paint =
        FACTORY.createStyleablePaintProperty(
            this, name, "-og-map-" + name, view -> view.styled(name), Color.GRAY);
    ((ObservableValue<?>) paint).addListener((_, _, _) -> redraw());
    return paint;
  }

  private StyleableProperty<Paint> styled(String name) {
    return switch (name) {
      case "line" -> line;
      case "line-selected" -> lineOfSelected;
      case "point" -> point;
      case "point-selected" -> pointOfSelected;
      case "ring" -> ring;
      case "label" -> label;
      default -> ground;
    };
  }

  @Override
  public List<CssMetaData<? extends Styleable, ?>> getCssMetaData() {
    return FACTORY.getCssMetaData();
  }

  // --- What is shown ---------------------------------------------------------

  /** Receives the place of the point that is to be opened. */
  public void setOnOpen(IntConsumer action) {
    onOpen = action;
  }

  /**
   * Shows a picture. The point that was selected still is, if it is there.
   *
   * @param whole whether all of it is brought into sight; else what is in sight stays
   */
  public void show(MapPicture shown, boolean whole) {
    int before = selected.get();
    int now = before < 0 ? -1 : shown.indexOf(picture.points().get(before).file());
    // Nobody who hears of the selection may look for it in the other picture.
    selected.set(-1);
    picture = shown;
    int[] count = new int[shown.points().size()];
    for (Edge edge : shown.map().edges()) {
      count[edge.from()]++;
      count[edge.to()]++;
    }
    neighbours = new int[count.length][];
    for (int i = 0; i < count.length; i++) {
      neighbours[i] = new int[count[i]];
    }
    for (Edge edge : shown.map().edges()) {
      neighbours[edge.from()][--count[edge.from()]] = edge.to();
      neighbours[edge.to()][--count[edge.to()]] = edge.from();
    }
    byWeight =
        IntStream.range(0, count.length)
            .boxed()
            .sorted(Comparator.comparingInt(i -> -neighbours[i].length))
            .mapToInt(Integer::intValue)
            .toArray();
    hovered = -1;
    widths.clear();
    fitted |= whole;
    selected.set(now);
    redraw();
  }

  public MapPicture picture() {
    return picture;
  }

  /** The place of the point that is selected, or -1. */
  public ReadOnlyIntegerProperty selectedProperty() {
    return selected.getReadOnlyProperty();
  }

  /** Selects a point, or none with -1, and brings it into sight. */
  public void select(int index) {
    selected.set(index < picture.points().size() ? index : -1);
    reveal();
  }

  private void reveal() {
    int index = selected.get();
    if (index < 0 || fitted) {
      return;
    }
    double x = x(index);
    double y = y(index);
    double edge = Math.min(MARGIN, Math.min(getWidth(), getHeight()) / 4);
    originX += Math.clamp(x, edge, Math.max(edge, getWidth() - edge)) - x;
    originY += Math.clamp(y, edge, Math.max(edge, getHeight() - edge)) - y;
    redraw();
  }

  // --- Scale and place -------------------------------------------------------

  private double x(int index) {
    return originX + picture.layout().x(index) * scale;
  }

  private double y(int index) {
    return originY + picture.layout().y(index) * scale;
  }

  /** Where a point is in this view. */
  public Point2D place(int index) {
    if (stale) {
      layoutChildren();
    }
    return new Point2D(x(index), y(index));
  }

  /** Makes the map larger around its middle. */
  public void zoomIn() {
    zoom(STEP, getWidth() / 2, getHeight() / 2);
  }

  /** Makes the map smaller around its middle. */
  public void zoomOut() {
    zoom(1 / STEP, getWidth() / 2, getHeight() / 2);
  }

  /** Brings all of the map into sight. */
  public void fit() {
    fitted = true;
    redraw();
  }

  private void zoom(double factor, double x, double y) {
    double wanted = Math.clamp(scale * factor, Math.min(scale, 1), CLOSEST);
    double part = wanted / scale;
    originX = x - (x - originX) * part;
    originY = y - (y - originY) * part;
    scale = wanted;
    fitted = false;
    redraw();
  }

  private void move(double x, double y) {
    originX += x;
    originY += y;
    fitted = false;
    redraw();
  }

  private void fitNow() {
    double left = 0;
    double right = 0;
    double top = 0;
    double bottom = 0;
    for (int i = 0; i < picture.points().size(); i++) {
      double x = picture.layout().x(i);
      double y = picture.layout().y(i);
      left = i == 0 ? x : Math.min(left, x);
      right = i == 0 ? x : Math.max(right, x);
      top = i == 0 ? y : Math.min(top, y);
      bottom = i == 0 ? y : Math.max(bottom, y);
    }
    double width = Math.max(1, getWidth() - 2 * MARGIN);
    double height = Math.max(1, getHeight() - 2 * MARGIN);
    // A few points do not need all of the room.
    scale = Math.min(110, Math.min(width / (right - left), height / (bottom - top)));
    originX = getWidth() / 2 - (left + right) / 2 * scale;
    originY = getHeight() / 2 - (top + bottom) / 2 * scale;
  }

  // --- Pointer and keyboard --------------------------------------------------

  private int at(double x, double y) {
    int nearest = -1;
    double best = Double.MAX_VALUE;
    for (int i = 0; i < picture.points().size(); i++) {
      double distance = Math.hypot(x(i) - x, y(i) - y) - radius(i);
      if (distance < REACH && distance < best) {
        best = distance;
        nearest = i;
      }
    }
    return nearest;
  }

  private void hover(int index) {
    if (index != hovered) {
      hovered = index;
      redraw();
    }
  }

  private void drag(MouseEvent event) {
    if (!dragged && held.distance(event.getX(), event.getY()) < 4) {
      return;
    }
    dragged = true;
    move(event.getX() - held.getX(), event.getY() - held.getY());
    held = new Point2D(event.getX(), event.getY());
    event.consume();
  }

  private void click(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY || dragged) {
      return;
    }
    int index = at(event.getX(), event.getY());
    selected.set(index);
    if (event.getClickCount() == 2 && index >= 0) {
      onOpen.accept(index);
    }
    event.consume();
  }

  private void press(KeyEvent event) {
    if (event.isShortcutDown()) {
      switch (event.getCode()) {
        case PLUS, ADD, EQUALS -> zoomIn();
        case MINUS, SUBTRACT -> zoomOut();
        case DIGIT0, NUMPAD0 -> fit();
        default -> {
          // Where plus and minus are with another key.
          switch (event.getText()) {
            case "+", "=" -> zoomIn();
            case "-" -> zoomOut();
            default -> {
              return;
            }
          }
        }
      }
      event.consume();
      return;
    }
    if (event.isAltDown() || event.isControlDown() || event.isMetaDown()) {
      return;
    }
    int right = event.getCode() == KeyCode.RIGHT ? 1 : event.getCode() == KeyCode.LEFT ? -1 : 0;
    int down = event.getCode() == KeyCode.DOWN ? 1 : event.getCode() == KeyCode.UP ? -1 : 0;
    if (right != 0 || down != 0) {
      if (event.isShiftDown()) {
        // As the edge of a window that moves over the map.
        move(-right * getWidth() / 8, -down * getHeight() / 8);
      } else {
        next(right, down).ifPresent(this::select);
      }
      event.consume();
    } else if (event.getCode() == KeyCode.ENTER && selected.get() >= 0) {
      event.consume();
      onOpen.accept(selected.get());
    }
  }

  /**
   * Returns the nearest point on a side of the one that is selected: before all others, one that is
   * more on that side than on another. Without a selection it is the one in the middle.
   */
  private OptionalInt next(int right, int down) {
    int start = selected.get();
    double fromX = start < 0 ? getWidth() / 2 : x(start);
    double fromY = start < 0 ? getHeight() / 2 : y(start);
    int found = -1;
    double best = Double.MAX_VALUE;
    for (int i = 0; i < picture.points().size(); i++) {
      double dx = x(i) - fromX;
      double dy = y(i) - fromY;
      double along = dx * right + dy * down;
      double beside = Math.abs(dx * down) + Math.abs(dy * right);
      if (start >= 0 && (i == start || along <= 0)) {
        continue;
      }
      double distance = Math.hypot(dx, dy) + (start >= 0 && beside > along ? 1e6 : 0);
      if (distance < best) {
        best = distance;
        found = i;
      }
    }
    return found < 0 ? OptionalInt.empty() : OptionalInt.of(found);
  }

  // --- Drawing ---------------------------------------------------------------

  private void redraw() {
    stale = true;
    requestLayout();
  }

  @Override
  protected double computePrefWidth(double height) {
    return 400;
  }

  @Override
  protected double computePrefHeight(double width) {
    return 400;
  }

  @Override
  protected void layoutChildren() {
    double width = Math.max(1, Math.ceil(getWidth()));
    double height = Math.max(1, Math.ceil(getHeight()));
    if (canvas.getWidth() != width || canvas.getHeight() != height) {
      canvas.setWidth(width);
      canvas.setHeight(height);
      stale = true;
    }
    if (stale) {
      stale = false;
      if (fitted) {
        fitNow();
      }
      draw(canvas.getGraphicsContext2D(), width, height);
    }
  }

  /** The more room there is between the points, the larger they are. */
  private double radius(int index) {
    double size = SMALLEST + 1.6 * Math.sqrt(neighbours[index].length);
    // In a crowd they are dots, so that not all of them are one.
    double smallest = Math.clamp(scale / 4, 1, SMALLEST);
    return Math.clamp(size * Math.clamp(scale / 30, 0.1, 1.3), smallest, LARGEST);
  }

  private void draw(GraphicsContext pen, double width, double height) {
    pen.clearRect(0, 0, width, height);
    int count = picture.points().size();
    double[] x = new double[count];
    double[] y = new double[count];
    for (int i = 0; i < count; i++) {
      x[i] = x(i);
      y[i] = y(i);
    }
    int chosen = selected.get();
    List<Edge> edges = picture.map().edges();
    pen.setStroke(line.getValue());
    pen.setLineWidth(1);
    pen.setGlobalAlpha(edges.size() > MANY_LINES ? 0.45 : 1);
    for (Edge edge : edges) {
      if (edge.from() != chosen && edge.to() != chosen) {
        draw(pen, edge, x, y, width, height);
      }
    }
    pen.setGlobalAlpha(1);
    pen.setStroke(lineOfSelected.getValue());
    pen.setLineWidth(1.5);
    boolean[] near = new boolean[count];
    if (chosen >= 0) {
      for (int other : neighbours[chosen]) {
        near[other] = true;
      }
      for (Edge edge : edges) {
        if (edge.from() == chosen || edge.to() == chosen) {
          draw(pen, edge, x, y, width, height);
        }
      }
    }
    int center = picture.scope().center().map(picture::indexOf).orElse(-1);
    List<Name> names = names(x, y, near, center, width, height);
    drawGround(pen, names, false);
    for (int i = 0; i < count; i++) {
      double radius = radius(i);
      if (x[i] + radius < 0
          || y[i] + radius < 0
          || x[i] - radius > width
          || y[i] - radius > height) {
        continue;
      }
      pen.setFill((i == chosen ? pointOfSelected : point).getValue());
      pen.fillOval(x[i] - radius, y[i] - radius, 2 * radius, 2 * radius);
      if (i == center || i == chosen && isFocused()) {
        double around = radius + 3;
        pen.setStroke((i == chosen ? ring : point).getValue());
        pen.setLineWidth(2);
        pen.strokeOval(x[i] - around, y[i] - around, 2 * around, 2 * around);
      }
    }
    drawGround(pen, names, true);
    pen.setFont(font.getValue());
    pen.setTextBaseline(VPos.CENTER);
    pen.setFill(label.getValue());
    for (Name name : names) {
      pen.fillText(name.text(), name.room().getMinX() + 2, name.room().getCenterY());
    }
  }

  /** Lines that are wholly on one side of what is in sight are left out. */
  private static void draw(
      GraphicsContext pen, Edge edge, double[] x, double[] y, double width, double height) {
    double x1 = x[edge.from()];
    double y1 = y[edge.from()];
    double x2 = x[edge.to()];
    double y2 = y[edge.to()];
    if (Math.max(x1, x2) >= 0
        && Math.max(y1, y2) >= 0
        && Math.min(x1, x2) <= width
        && Math.min(y1, y2) <= height) {
      pen.strokeLine(x1, y1, x2, y2);
    }
  }

  /** Makes what is under some of the names pale. */
  private void drawGround(GraphicsContext pen, List<Name> names, boolean overPoints) {
    pen.setGlobalAlpha(0.8);
    pen.setFill(ground.getValue());
    for (Name name : names) {
      if (name.overPoints() == overPoints) {
        Bounds room = name.room();
        pen.fillRect(room.getMinX(), room.getMinY(), room.getWidth(), room.getHeight());
      }
    }
    pen.setGlobalAlpha(1);
  }

  /**
   * A name in the picture.
   *
   * @param overPoints whether there are points under it
   */
  private record Name(String text, Bounds room, boolean overPoints) {
    /** Says no name: it may reach a log. */
    @Override
    public String toString() {
      return "Name[" + room + "]";
    }
  }

  /**
   * Chooses the names that have room: those about the selection come first, and only that of the
   * selection, the pointer, the middle or, in a crowd, a weighty one may cover a point.
   */
  private List<Name> names(
      double[] x, double[] y, boolean[] near, int center, double width, double height) {
    int chosen = selected.get();
    double high = font.getValue().getSize() * 1.35;
    List<Name> names = new ArrayList<>();
    int[] order =
        Stream.of(
                IntStream.of(chosen, hovered, center),
                IntStream.of(byWeight).filter(i -> near[i]),
                IntStream.of(byWeight))
            .flatMapToInt(some -> some)
            .filter(i -> i >= 0 && x[i] >= 0 && y[i] >= 0 && x[i] <= width && y[i] <= height)
            .distinct()
            .limit(TRIED)
            .toArray();
    for (int i : order) {
      if (names.size() == LABELS) {
        break;
      }
      String text = cut(picture.points().get(i).name());
      double wide = widths.computeIfAbsent(text, this::widthOf);
      double right = x[i] + radius(i) + 5;
      double left = x[i] - radius(i) - 5 - wide;
      boolean first =
          i == chosen || i == hovered || i == center || x.length > CROWD && weightiest(i);
      for (double side : new double[] {right, left}) {
        if (side < 0 || side + wide > width) {
          continue;
        }
        Bounds room = new BoundingBox(side - 2, y[i] - high / 2, wide + 4, high);
        if (names.stream().anyMatch(name -> name.room().intersects(room))) {
          continue;
        }
        boolean free = coversNothing(room, x, y);
        if (first || free) {
          names.add(new Name(text, room, !free));
          break;
        }
      }
    }
    return names;
  }

  /**
   * In a crowd no name has room of its own, and those of the points with the most lines tell most.
   */
  private boolean weightiest(int index) {
    return IntStream.of(byWeight).limit(8).anyMatch(i -> i == index);
  }

  private static boolean coversNothing(Bounds room, double[] x, double[] y) {
    for (int i = 0; i < x.length; i++) {
      if (room.contains(x[i], y[i])) {
        return false;
      }
    }
    return true;
  }

  private double widthOf(String name) {
    Text text = new Text(name);
    text.setFont(font.getValue());
    return text.getLayoutBounds().getWidth();
  }

  private static String cut(String name) {
    if (name.codePointCount(0, name.length()) <= 32) {
      return name;
    }
    return name.substring(0, name.offsetByCodePoints(0, 31)) + "…";
  }

  /** What is selected, which the list beside the map says too. */
  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    if (attribute == AccessibleAttribute.TEXT && selected.get() >= 0) {
      return getAccessibleText() + ", " + picture.points().get(selected.get()).name();
    }
    return super.queryAccessibleAttribute(attribute, parameters);
  }
}
