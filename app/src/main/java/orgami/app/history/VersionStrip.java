package orgami.app.history;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.function.IntConsumer;
import javafx.collections.FXCollections;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import orgami.app.i18n.Messages;
import orgami.engine.history.Version;

/**
 * The line of time: a mark for each version, the newest at the right, those of a day after its
 * name, and at the end the note as it is now. Only the marks and names in sight are nodes.
 *
 * <p>A version is known here by its place in the list, 0 for the newest one; {@link #NOW} is the
 * note as it is. Everything is placed by its distance from the right end, so that older versions
 * that come later move nothing.
 */
final class VersionStrip extends Region {
  /** The place of the note as it is now. */
  static final int NOW = -1;

  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");

  /** Each mark has this width, in which the pointer finds it. */
  private static final double MARK = 16;

  /** Before the first mark of a day, and after its name. */
  private static final double GAP = 6;

  /** Between the last mark of a day and the name of the next one. */
  private static final double BETWEEN = 12;

  private static final double HEIGHT = 24;

  /** Left free at both ends, for the frame of the focus. */
  private static final double EDGE = 6;

  /**
   * A name on the line.
   *
   * @param right the distance of its right end from that of the line
   */
  private record Day(String name, double right, double width) {}

  /** What stands for one version. */
  static final class Mark extends Region {
    private int index;

    private Mark(String role) {
      getStyleClass().add("version-mark");
      setAccessibleRole(AccessibleRole.LIST_ITEM);
      setAccessibleRoleDescription(role);
      setManaged(false);
    }

    int index() {
      return index;
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
      return switch (attribute) {
        case SELECTED -> getPseudoClassStates().contains(SELECTED);
        case INDEX -> index + 1;
        default -> super.queryAccessibleAttribute(attribute, parameters);
      };
    }
  }

  private final Messages messages;

  /** Gives the font of the names; transparent, so that JavaFX styles it. */
  private final Label ruler = new Label();

  private final Region line = new Region();
  private final List<Mark> marks = new ArrayList<>();
  private final List<Label> names = new ArrayList<>();

  /** The one of the version that is shown, which a screen reader is told of; always there. */
  private final Mark chosen;

  private final Tooltip tooltip = new Tooltip();
  private final Text measure = new Text();
  private final Map<String, Double> widths = new HashMap<>();

  private List<Version> versions = List.of();
  private VersionWords words;

  /** The distance of each mark's right side from the right end; ascending. */
  private double[] places = new double[0];

  private List<Day> days = List.of();
  private double whole = MARK;
  private Font measured;
  private boolean stale = true;
  private int selected = NOW;

  /** How far the right end is beyond the right side. */
  private double scrolled;

  private boolean toReveal = true;

  /**
   * @param choose is asked for a version by its place; {@link #select} then says which one it is
   */
  VersionStrip(Messages messages, IntConsumer choose) {
    this.messages = messages;
    getStyleClass().add("version-strip");
    setFocusTraversable(true);
    setAccessibleRole(AccessibleRole.LIST_VIEW);
    setAccessibleText(messages.text("history.versions"));
    setAccessibleHelp(messages.text("history.versions.help"));
    line.getStyleClass().add("version-line");
    line.setManaged(false);
    line.setMouseTransparent(true);
    ruler.getStyleClass().add("version-day");
    ruler.setOpacity(0);
    ruler.setManaged(false);
    ruler.setMouseTransparent(true);
    chosen = mark();
    chosen.pseudoClassStateChanged(SELECTED, true);
    name(chosen, NOW);
    getChildren().addAll(ruler, line, chosen);
    Rectangle clip = new Rectangle();
    clip.widthProperty().bind(widthProperty());
    clip.heightProperty().bind(heightProperty());
    setClip(clip);
    addEventHandler(
        MouseEvent.MOUSE_PRESSED,
        event -> {
          requestFocus();
          if (event.getButton() == MouseButton.PRIMARY && event.getTarget() instanceof Mark mark) {
            choose.accept(mark.index);
          }
          event.consume();
        });
    addEventHandler(ScrollEvent.SCROLL, this::scrolled);
  }

  private Mark mark() {
    Mark mark = new Mark(messages.text("history.version.role"));
    Tooltip.install(mark, tooltip);
    mark.addEventHandler(MouseEvent.MOUSE_ENTERED, _ -> tooltip.setText(mark.getAccessibleText()));
    return mark;
  }

  /** Takes a list that has grown or is another one. */
  void show(List<Version> wanted, VersionWords said) {
    versions = wanted;
    words = said;
    stale = true;
    requestLayout();
    notifyAccessibleAttributeChanged(AccessibleAttribute.ITEM_COUNT);
  }

  /** Marks the version that is shown, brings it into sight and tells a screen reader of it. */
  void select(int index) {
    boolean other = selected != index;
    selected = index;
    toReveal = true;
    name(chosen, index);
    requestLayout();
    if (other) {
      notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
      notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED_ITEMS);
    }
  }

  private void name(Mark mark, int index) {
    mark.index = index;
    boolean now = index == NOW;
    if (now != mark.getStyleClass().contains("version-now")) {
      if (now) {
        mark.getStyleClass().add("version-now");
      } else {
        mark.getStyleClass().remove("version-now");
      }
    }
    mark.setAccessibleText(
        now
            ? messages.text("history.now.mark")
            : index < versions.size() ? words.whole(versions.get(index)) : "");
  }

  // --- Places ----------------------------------------------------------------

  private double width(String name) {
    return widths.computeIfAbsent(
        name,
        text -> {
          measure.setText(text);
          return Math.ceil(measure.getLayoutBounds().getWidth());
        });
  }

  private void arrange() {
    Font font = ruler.getFont();
    if (!font.equals(measured)) {
      measured = font;
      measure.setFont(font);
      widths.clear();
      stale = true;
    }
    if (!stale) {
      return;
    }
    stale = false;
    places = new double[versions.size()];
    List<Day> found = new ArrayList<>();
    double at = MARK + BETWEEN;
    for (int i = 0; i < places.length; ) {
      LocalDate day = words.day(versions.get(i));
      for (; i < places.length && words.day(versions.get(i)).equals(day); i++) {
        places[i] = at;
        at += MARK;
      }
      String name = words.day(day);
      double width = width(name);
      found.add(new Day(name, at + GAP, width));
      at += GAP + width + BETWEEN;
    }
    days = found;
    whole = versions.isEmpty() ? MARK : at - BETWEEN;
  }

  private double placeOf(int index) {
    return index == NOW ? 0 : places[index];
  }

  private double room() {
    return Math.max(0, getWidth() - 2 * EDGE);
  }

  private double farthest() {
    return Math.max(0, whole - room());
  }

  /** Scrolls as little as it takes to have a mark in sight, with some of its neighbours. */
  private void reveal(int index) {
    double place = placeOf(index);
    double around = Math.min(3 * MARK, Math.max(0, (room() - MARK) / 2));
    scrolled = Math.max(Math.min(scrolled, place - around), place + MARK + around - room());
  }

  @Override
  protected void layoutChildren() {
    ruler.resizeRelocate(0, 0, 1, HEIGHT);
    arrange();
    if (toReveal && room() > 0 && selected < places.length) {
      toReveal = false;
      reveal(selected);
    }
    scrolled = Math.clamp(scrolled, 0, farthest());
    double top = Math.round((getHeight() - HEIGHT) / 2);
    line.resizeRelocate(
        Math.max(EDGE, x(whole)),
        top + HEIGHT / 2 - 0.5,
        Math.max(0, x(0) - Math.max(EDGE, x(whole))),
        1);
    int used = 0;
    // The first one whose left side is in sight, from the right.
    int first = Arrays.binarySearch(places, scrolled - MARK);
    first = first < 0 ? -first - 1 : first;
    if (selected != NOW && scrolled < MARK) {
      place(used++, NOW, top);
    }
    for (int i = first; i < places.length && places[i] < scrolled + room(); i++) {
      if (i != selected) {
        place(used++, i, top);
      }
    }
    if (selected < places.length) {
      name(chosen, selected);
      chosen.resizeRelocate(x(placeOf(selected) + MARK), top, MARK, HEIGHT);
    }
    chosen.setVisible(selected < places.length);
    for (int i = used; i < marks.size(); i++) {
      marks.get(i).setVisible(false);
    }
    placeNames(top);
  }

  private void place(int node, int index, double top) {
    if (node == marks.size()) {
      Mark made = mark();
      marks.add(made);
      getChildren().add(made);
    }
    Mark mark = marks.get(node);
    name(mark, index);
    mark.setVisible(true);
    mark.resizeRelocate(x(placeOf(index) + MARK), top, MARK, HEIGHT);
  }

  private void placeNames(double top) {
    int low = 0;
    int high = days.size();
    while (low < high) {
      int middle = (low + high) / 2;
      if (days.get(middle).right() + days.get(middle).width() <= scrolled) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    int used = 0;
    for (int i = low; i < days.size() && days.get(i).right() < scrolled + room(); i++) {
      if (used == names.size()) {
        Label label = new Label();
        label.getStyleClass().add("version-day");
        label.setManaged(false);
        label.setMouseTransparent(true);
        names.add(label);
        getChildren().add(label);
      }
      Day day = days.get(i);
      Label label = names.get(used++);
      label.setText(day.name());
      label.setVisible(true);
      label.resizeRelocate(x(day.right() + day.width()), top, day.width(), HEIGHT);
    }
    for (int i = used; i < names.size(); i++) {
      names.get(i).setVisible(false);
    }
  }

  /** Where something is on the screen by its distance from the right end. */
  private double x(double distance) {
    return Math.round(EDGE + room() - distance + scrolled);
  }

  private void scrolled(ScrollEvent event) {
    double by = event.getDeltaX() != 0 ? event.getDeltaX() : event.getDeltaY();
    if (by != 0 && farthest() > 0) {
      scrolled = Math.clamp(scrolled + by, 0, farthest());
      requestLayout();
      event.consume();
    }
  }

  // --- For the tests and for screen readers ----------------------------------

  /** The marks that are drawn, that of the version shown included. */
  List<Mark> marks() {
    List<Mark> all = new ArrayList<>(marks.stream().filter(Node::isVisible).toList());
    if (chosen.isVisible()) {
      all.add(chosen);
    }
    return all;
  }

  /** The mark of the version that is shown. */
  Mark chosen() {
    return chosen;
  }

  /** The names of the days that are drawn. */
  List<String> days() {
    return names.stream().filter(Node::isVisible).map(Label::getText).toList();
  }

  /** The place of the version that is shown; empty while the list does not have it. */
  OptionalInt selected() {
    return selected < versions.size() ? OptionalInt.of(selected) : OptionalInt.empty();
  }

  private Node nodeOf(int index) {
    return marks().stream().filter(mark -> mark.index == index).findFirst().orElse(null);
  }

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case ITEM_COUNT -> versions.size() + 1;
      case ITEM_AT_INDEX -> parameters[0] instanceof Integer index ? nodeOf(index - 1) : null;
      case FOCUS_ITEM -> chosen;
      case SELECTED_ITEMS -> FXCollections.observableArrayList(chosen);
      case MULTIPLE_SELECTION -> false;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }

  @Override
  protected double computeMinWidth(double height) {
    return snappedLeftInset() + 6 * MARK + snappedRightInset();
  }

  @Override
  protected double computePrefWidth(double height) {
    return 200;
  }

  @Override
  protected double computeMinHeight(double width) {
    return HEIGHT;
  }

  @Override
  protected double computePrefHeight(double width) {
    return HEIGHT;
  }

  @Override
  protected double computeMaxWidth(double height) {
    return Double.MAX_VALUE;
  }
}
