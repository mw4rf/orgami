package orgami.app.controls;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import javafx.beans.value.ChangeListener;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.TraversalDirection;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.CalendarLines;
import orgami.app.model.CalendarLines.Group;
import orgami.app.model.CalendarLines.Id;
import orgami.app.model.CalendarLines.Source;

/**
 * The panel Calendars over the window (plan/UI.md §16): the calendars of every source with their
 * boxes, and what can be asked of the sources; while none is on, what can be connected. It decides
 * nothing and follows what {@link #show} gives it, while it is open too.
 *
 * <p>Keys: Tab stays inside, the arrows go from box to box, the space bar changes one; Escape
 * closes it, as a press beside it does.
 */
public final class CalendarsPopover extends Region {
  private static final double GAP = 4;
  private static final double MARGIN = 8;
  private static final double WIDTH = 380;
  private static final double LEAST = 240;

  /** What is asked for here. */
  public interface Owner {
    /** Shows a calendar that is hidden, or hides one that is shown. */
    void toggle(Id calendar);

    /** Reads every source again. */
    void refresh();

    /** Has the system ask for the access to a source, or tries it again. */
    void ask(Group source);

    /** Opens the page of the reminders of the system. */
    void showReminders();

    /** Opens the page of the preferences. */
    void openPreferences();
  }

  private final Messages messages;
  private final StackPane overlay;
  private final Owner owner;
  private final VBox card = new VBox();
  private final VBox list = new VBox();
  private final ScrollPane scroll = new ScrollPane(list);
  private final FlowPane foot = new FlowPane();
  private final Button refresh = new Button();
  private final Button reminders = new Button();
  private final Button preferences = new Button();
  private final Map<Group, Part> parts = new TreeMap<>();
  private final ChangeListener<Node> focus = (_, _, now) -> focusMoved(now);

  private CalendarLines shown;
  private Optional<Node> place = Optional.empty();
  private Node before;

  /** Whether nodes are on their way out: the keyboard is given back to one that stays. */
  private boolean changing;

  /**
   * @param overlay what lies over the content of the window
   */
  public CalendarsPopover(Messages messages, StackPane overlay, Owner owner) {
    this.messages = messages;
    this.overlay = overlay;
    this.owner = owner;
    getStyleClass().add("calendars-popover");
    Label title = new Label(messages.text("calendars.title"));
    title.getStyleClass().add("date-popover-title");
    list.getStyleClass().add("calendars-list");
    scroll.getStyleClass().add("date-scroll");
    scroll.setFitToWidth(true);
    scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    scroll.setFocusTraversable(false);
    scroll.setMinHeight(0);
    VBox.setVgrow(scroll, Priority.ALWAYS);
    refresh.setText(messages.text("calendars.refresh"));
    refresh.setOnAction(_ -> owner.refresh());
    preferences.setText(messages.text("calendars.preferences"));
    preferences.setOnAction(_ -> {
      close();
      owner.openPreferences();
    });
    reminders.setText(messages.text("system-reminders.title"));
    reminders.setOnAction(_ -> {
      close();
      owner.showReminders();
    });
    foot.getChildren().addAll(refresh, reminders, preferences);
    foot.getStyleClass().add("calendars-foot");
    foot.setMinHeight(USE_PREF_SIZE);
    card.getStyleClass().add("date-card");
    card.setAccessibleRole(AccessibleRole.PARENT);
    card.setAccessibleText(messages.text("calendars.title"));
    card.getChildren().addAll(title, scroll, foot);
    getChildren().add(card);
    // What is pressed around the card is not meant for what lies under the popover.
    card.addEventHandler(MouseEvent.MOUSE_PRESSED, MouseEvent::consume);
    addEventHandler(
        MouseEvent.MOUSE_PRESSED,
        event -> {
          close();
          event.consume();
        });
    addEventFilter(KeyEvent.KEY_PRESSED, this::filterKey);
    addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);
  }

  // --- What is shown -----------------------------------------------------------

  /** Shows the calendars as they are now. */
  public void show(CalendarLines now) {
    if (now.equals(shown)) {
      return;
    }
    shown = now;
    Node focused = getScene() == null ? null : getScene().getFocusOwner();
    changing = true;
    if (now.isEmpty()) {
      parts.clear();
      list.getChildren().setAll(nothing());
    } else {
      parts.keySet().removeIf(group -> now.source(group).isEmpty());
      for (Source source : now.sources()) {
        parts.computeIfAbsent(source.group(), Part::new).show(source);
      }
      List<Node> wanted = List.copyOf(parts.values());
      if (!list.getChildren().equals(wanted)) {
        list.getChildren().setAll(wanted);
      }
    }
    // As their commands, they are there while a source is on.
    for (Button one : List.of(refresh, reminders)) {
      one.setVisible(!now.isEmpty());
      one.setManaged(!now.isEmpty());
    }
    changing = false;
    if (focused != null && isOpen() && !isIn(this, getScene().getFocusOwner())) {
      // What had the keyboard is gone, such as the button that has asked.
      stops().getFirst().requestFocus();
    }
    requestLayout();
  }

  private List<Node> nothing() {
    List<Node> lines = new ArrayList<>();
    lines.add(text("calendars.empty", "date-popover-about"));
    for (String one :
        List.of(
            messages.text("calendars.empty.system"),
            messages.text("calendars.empty.reminders"),
            messages.text("calendars.empty.address"),
            messages.text("calendars.empty.files"))) {
      Label label = new Label("•  " + one);
      label.getStyleClass().add("calendars-choice");
      label.setWrapText(true);
      label.setMinHeight(USE_PREF_SIZE);
      lines.add(label);
    }
    return lines;
  }

  private Label text(String key, String styleClass) {
    return wrapped(messages.text(key), styleClass);
  }

  private static Label wrapped(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }

  /** A source with its title, its boxes and what is to be said of it. */
  private final class Part extends VBox {
    private final Label title = new Label();
    private final Label word = new Label();
    private final CalendarBoxes boxes = new CalendarBoxes(messages, owner::toggle);
    private final Label why = wrapped("", "calendar-why");
    private final Button ask = new Button();

    Part(Group group) {
      getStyleClass().add("calendar-source");
      title.getStyleClass().add("calendar-source-title");
      title.setMaxWidth(Double.MAX_VALUE);
      HBox.setHgrow(title, Priority.ALWAYS);
      word.getStyleClass().add("calendar-word");
      word.setMinWidth(USE_PREF_SIZE);
      HBox head = new HBox(title, word);
      head.getStyleClass().add("calendar-source-head");
      ask.setOnAction(_ -> owner.ask(group));
      getChildren().addAll(head, boxes, why, ask);
    }

    void show(Source source) {
      title.setText(source.title());
      word.setText(source.word());
      boxes.show(source.accounts());
      there(boxes, !source.accounts().isEmpty());
      why.setText(source.why().orElse(""));
      there(why, source.why().isPresent());
      Optional<String> question = source.ask(messages);
      ask.setText(question.orElse(""));
      // Two sources may have the same button.
      ask.setAccessibleHelp(source.title());
      there(ask, question.isPresent());
    }

    private static void there(Node node, boolean value) {
      node.setVisible(value);
      node.setManaged(value);
    }
  }

  // --- The keyboard ------------------------------------------------------------

  /** What the keyboard goes to, in order. */
  private List<Node> stops() {
    return all(card)
        .filter(node -> node instanceof Button || node.getStyleClass().contains("calendar-line"))
        .filter(CalendarsPopover::isThere)
        .toList();
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(CalendarsPopover::all))
        : Stream.of(node);
  }

  private static boolean isThere(Node node) {
    for (Node one = node; one != null; one = one.getParent()) {
      if (!one.isVisible()) {
        return false;
      }
    }
    return true;
  }

  private void filterKey(KeyEvent event) {
    if (event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
      return;
    }
    List<Node> stops = stops();
    int at = stops.indexOf(getScene().getFocusOwner());
    if (event.getCode() == KeyCode.ESCAPE) {
      close();
    } else if (event.getCode() == KeyCode.ENTER && at >= 0 && stops.get(at) instanceof Button now) {
      now.fire();
    } else if (event.getCode() == KeyCode.TAB) {
      // The keyboard goes round and does not leave.
      int size = stops.size();
      go(stops, event.isShiftDown() ? (at + size - 1) % size : (at + 1) % size);
    } else {
      return;
    }
    event.consume();
  }

  /** What no box has taken: the arrows go on to the next source. */
  private void keyPressed(KeyEvent event) {
    List<Node> stops = stops();
    int at = stops.indexOf(getScene().getFocusOwner());
    int to =
        switch (event.getCode()) {
          case DOWN -> at + 1;
          case UP -> at - 1;
          default -> -1;
        };
    if (to >= 0 && to < stops.size()) {
      go(stops, to);
    }
    // No command applies to what is under it.
    if (!event.isShortcutDown()) {
      event.consume();
    }
  }

  /** Goes there as the Tab key does, so that it is seen where the keyboard is. */
  private void go(List<Node> stops, int to) {
    if (to > 0) {
      stops.get(to - 1).requestFocusTraversal(TraversalDirection.NEXT);
    } else {
      card.requestFocusTraversal(TraversalDirection.NEXT);
    }
    reveal(stops.get(to));
  }

  /** Scrolls so that a line that has the keyboard is in sight. */
  private void reveal(Node node) {
    if (!isIn(list, node)) {
      return;
    }
    Bounds line = list.sceneToLocal(node.localToScene(node.getLayoutBounds()));
    double height = scroll.getViewportBounds().getHeight();
    double rest = list.getHeight() - height;
    if (rest <= 0) {
      return;
    }
    double top = scroll.getVvalue() * rest;
    if (line.getMinY() < top) {
      scroll.setVvalue(Math.max(0, line.getMinY() / rest));
    } else if (line.getMaxY() > top + height) {
      scroll.setVvalue(Math.min(1, (line.getMaxY() - height) / rest));
    }
  }

  // --- Opening and closing -----------------------------------------------------

  /** Opens beside a node of the window, or in the middle of the window without one. */
  public void open(Optional<Node> beside) {
    place = beside;
    Scene scene = overlay.getScene();
    before = scene.getFocusOwner();
    overlay.getChildren().add(this);
    applyCss();
    stops().getFirst().requestFocus();
    scene.focusOwnerProperty().addListener(focus);
  }

  public boolean isOpen() {
    return getParent() != null;
  }

  /** Closes it and gives the focus back. */
  public void close() {
    if (!isOpen()) {
      return;
    }
    Node back = before;
    remove();
    if (back != null && back.getScene() == overlay.getScene()) {
      back.requestFocus();
    } else {
      overlay.getScene().getRoot().requestFocus();
    }
  }

  private void remove() {
    overlay.getScene().focusOwnerProperty().removeListener(focus);
    overlay.getChildren().remove(this);
    before = null;
  }

  private void focusMoved(Node now) {
    // Nothing has the focus for a moment when a node goes.
    if (!changing && now != null && !isIn(this, now) && isOpen()) {
      remove();
    }
  }

  private static boolean isIn(Node ancestor, Node node) {
    Node one = node;
    while (one != null && one != ancestor) {
      one = one.getParent();
    }
    return one != null;
  }

  /** Below what it is for; always inside the window. */
  @Override
  protected void layoutChildren() {
    double width = Math.min(WIDTH, getWidth() - 2 * MARGIN);
    // What a scroll pane asks for by itself leaves out the lines of the texts that are wrapped.
    double inside = width - card.snappedLeftInset() - card.snappedRightInset();
    scroll.setPrefViewportHeight(Math.ceil(list.prefHeight(inside)));
    double wanted = Math.min(card.prefHeight(width), getHeight() - 2 * MARGIN);
    Bounds anchor =
        place
            .filter(node -> node.getScene() == getScene())
            .map(node -> sceneToLocal(node.localToScene(node.getLayoutBounds())))
            .orElseGet(
                () -> new BoundingBox((getWidth() - width) / 2, (getHeight() - wanted) / 4, 0, 0));
    double y = anchor.getMaxY() + GAP;
    // Long lists scroll in what is left under the button, unless that is next to nothing.
    double height = Math.max(Math.min(wanted, LEAST), Math.min(wanted, getHeight() - MARGIN - y));
    card.resizeRelocate(
        Math.round(
            Math.clamp(anchor.getMinX(), MARGIN, Math.max(MARGIN, getWidth() - MARGIN - width))),
        Math.round(Math.clamp(y, MARGIN, Math.max(MARGIN, getHeight() - MARGIN - height))),
        width,
        height);
  }
}
