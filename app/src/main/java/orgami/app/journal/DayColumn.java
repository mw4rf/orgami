package orgami.app.journal;

import java.lang.ref.WeakReference;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import orgami.app.i18n.Messages;
import orgami.app.journal.DayLines.EntryLine;
import orgami.app.journal.DayLines.EventLine;
import orgami.app.journal.DayLines.Line;
import orgami.app.model.DateMark;
import orgami.app.model.DateWords;
import orgami.app.model.ListItem.EventRow;
import orgami.app.theme.Icon;

/**
 * The column of a day in the Journal: its number, what has a time with the line of now, and what is
 * to do. It decides nothing: whoever has it is asked, and says which line is selected.
 *
 * <p>The lines are one stop for the Tab key. Up, Down, Home and End select one; Space marks it done
 * or open again, Enter asks to edit it, Escape selects none.
 */
final class DayColumn extends VBox {
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
  private static final PseudoClass DONE = PseudoClass.getPseudoClass("done");
  private static final PseudoClass UNDER_WAY = PseudoClass.getPseudoClass("under-way");
  private static final PseudoClass NONE_SELECTED = PseudoClass.getPseudoClass("none-selected");
  private static final PseudoClass SOON = PseudoClass.getPseudoClass("soon");
  private static final PseudoClass OVERDUE = PseudoClass.getPseudoClass("overdue");

  /** What the user asks for. */
  interface Requests {
    /**
     * @param line among the entries of the lines; nothing for none
     */
    void select(OptionalInt line);

    void toggle(EntryLine line);

    void edit(EntryLine line);

    void menu(EntryLine line, Node place);

    void show(EventRow event, Node place);
  }

  private final Messages messages;
  private final Supplier<LocalDateTime> clock;
  private final Requests requests;
  private final Label number = new Label();
  private final Label weekday = new Label();
  private final Label month = new Label();
  private final Lines list;
  private final ScrollPane scroll;
  private final List<EntryNode> nodes = new ArrayList<>();
  private final NowLine now = new NowLine();
  private DayLines lines;
  private int selected = -1;

  /** Whether the next minute is waited for. */
  private boolean waiting;

  /**
   * @param clock the time of the line of now
   */
  DayColumn(Messages messages, Supplier<LocalDateTime> clock, Requests requests) {
    this.messages = messages;
    this.clock = clock;
    this.requests = requests;
    this.list = new Lines();
    this.scroll = new ScrollPane(list);
    getStyleClass().add("day-column");
    number.getStyleClass().add("day-column-number");
    number.setMinWidth(USE_PREF_SIZE);
    weekday.getStyleClass().add("day-column-weekday");
    month.getStyleClass().add("day-column-month");
    VBox names = new VBox(weekday, month);
    names.getStyleClass().add("day-column-names");
    names.setMinWidth(0);
    HBox.setHgrow(names, Priority.ALWAYS);
    HBox head = new HBox(number, names);
    head.getStyleClass().add("day-column-head");
    scroll.setFitToWidth(true);
    scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    scroll.setFocusTraversable(false);
    scroll.getStyleClass().add("day-column-scroll");
    // It takes the keyboard whenever it is pressed, and has no use for it.
    scroll
        .focusedProperty()
        .subscribe(focused -> {
          if (focused) {
            list.requestFocus();
          }
        });
    VBox.setVgrow(scroll, Priority.ALWAYS);
    getChildren().addAll(head, rule(), scroll);
    sceneProperty()
        .subscribe(scene -> {
          if (scene != null) {
            tick();
          }
        });
  }

  private static Region rule() {
    Region rule = new Region();
    rule.getStyleClass().add("day-column-rule");
    return rule;
  }

  // --- Content ---------------------------------------------------------------

  /**
   * Shows which day it is. Its lines may come later.
   *
   * @param filters what the lines are limited to
   */
  void showDay(LocalDate day, LocalDate now, List<String> filters) {
    number.setText(Integer.toString(day.getDayOfMonth()));
    DateWords words = new DateWords(messages, now);
    String name = messages.text("day." + day.getDayOfWeek().getValue());
    weekday.setText(Character.toUpperCase(name.charAt(0)) + name.substring(1));
    month.setText(
        Stream.concat(Stream.of(words.month(YearMonth.from(day))), filters.stream())
            .collect(Collectors.joining(" · ")));
    list.setAccessibleText(messages.text("journal.lines", words.title(day)));
  }

  /** Shows no lines until there are others. */
  void clear() {
    lines = null;
    selected = -1;
    nodes.clear();
    list.getChildren().clear();
    scroll.setVvalue(0);
  }

  /** Shows the lines of the day, with none selected. */
  void show(DayLines value) {
    lines = value;
    selected = -1;
    nodes.clear();
    List<Node> all = new ArrayList<>();
    for (Line line : value.timed()) {
      switch (line) {
        case EntryLine entry -> all.add(node(entry));
        case EventLine event -> all.add(new EventNode(event));
      }
    }
    if (!value.others().isEmpty()) {
      if (!all.isEmpty()) {
        all.add(rule());
      }
      Label title = new Label(messages.text("journal.to-do"));
      title.getStyleClass().add("day-column-title");
      all.add(title);
      value.others().forEach(line -> all.add(node(line)));
    }
    if (all.isEmpty()) {
      Label nothing = new Label(messages.text("journal.nothing"));
      nothing.getStyleClass().add("day-column-nothing");
      nothing.setWrapText(true);
      all.add(nothing);
    }
    list.getChildren().setAll(all);
    list.pseudoClassStateChanged(NONE_SELECTED, true);
    placeNow();
    tick();
  }

  private EntryNode node(EntryLine line) {
    EntryNode node = new EntryNode(line, nodes.size());
    nodes.add(node);
    return node;
  }

  /** Marks the line that the page is of. */
  void select(OptionalInt wanted) {
    int value = wanted.orElse(-1);
    if (value == selected) {
      return;
    }
    selected = value;
    for (EntryNode node : nodes) {
      node.pseudoClassStateChanged(SELECTED, node.index == selected);
    }
    list.pseudoClassStateChanged(NONE_SELECTED, selected < 0);
    list.notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
    list.notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED_ITEMS);
    if (selected >= 0) {
      reveal(nodes.get(selected));
    }
  }

  private void reveal(Node node) {
    if (getScene() == null) {
      return;
    }
    list.applyCss();
    scroll.layout();
    Bounds bounds = node.getBoundsInParent();
    double view = scroll.getViewportBounds().getHeight();
    double most = list.getHeight() - view;
    if (most <= 0 || view <= 0) {
      return;
    }
    double top = scroll.getVvalue() * most;
    if (bounds.getMinY() < top) {
      scroll.setVvalue(Math.max(0, bounds.getMinY()) / most);
    } else if (bounds.getMaxY() > top + view) {
      scroll.setVvalue(Math.min(most, bounds.getMaxY() - view) / most);
    }
  }

  /** The node of the selected line, or the lines if there is none. */
  Node selectedNode() {
    return selected >= 0 ? nodes.get(selected) : list;
  }

  Node list() {
    return list;
  }

  // --- The line of now -------------------------------------------------------

  /** Puts the line of now between what has started and what has not. */
  private void placeNow() {
    LocalDateTime time = clock.get();
    boolean there =
        lines != null && lines.day().equals(time.toLocalDate()) && !lines.timed().isEmpty();
    int minute = DayLines.minute(time.toLocalTime());
    for (EntryNode node : nodes) {
      node.underWay(there && node.line.isUnderWay(minute));
    }
    int place = 0;
    if (there) {
      while (place < lines.timed().size()
          && lines.timed().get(place).start().orElse(-1) <= minute) {
        place++;
      }
      now.show(time);
    }
    int before = list.getChildren().indexOf(now);
    if (there ? before == place : before < 0) {
      return;
    }
    if (before >= 0) {
      list.getChildren().remove(before);
    }
    if (there) {
      list.getChildren().add(place, now);
    }
  }

  void tick() {
    placeNow();
    if (!waiting && getScene() != null) {
      waiting = true;
      waitForNextMinute(new WeakReference<>(this), clock.get());
    }
  }

  /** What waits must not keep the column, and with it a window that was closed. */
  private static void waitForNextMinute(WeakReference<DayColumn> column, LocalDateTime time) {
    CompletableFuture.delayedExecutor(
            60_000 - 1000L * time.getSecond() - time.getNano() / 1_000_000,
            TimeUnit.MILLISECONDS,
            Platform::runLater)
        .execute(() -> {
          DayColumn known = column.get();
          if (known != null) {
            known.waiting = false;
            if (known.getScene() != null) {
              known.tick();
            }
          }
        });
  }

  /** The dashed line with the time. */
  private final class NowLine extends HBox {
    private final Label time = new Label();

    NowLine() {
      getStyleClass().add("day-now");
      time.getStyleClass().add("day-now-time");
      time.setMinWidth(USE_PREF_SIZE);
      Region line = new Region();
      line.getStyleClass().add("day-now-line");
      HBox.setHgrow(line, Priority.ALWAYS);
      getChildren().addAll(time, line);
    }

    void show(LocalDateTime when) {
      String minute = String.format(Locale.ROOT, "%02d", when.getMinute());
      String text = messages.text("time.clock", when.getHour(), minute);
      time.setText(text);
      time.setAccessibleText(messages.text("journal.now", text));
    }
  }

  // --- Lines -----------------------------------------------------------------

  /** All lines, one stop for the Tab key. */
  private final class Lines extends VBox {
    Lines() {
      getStyleClass().add("journal-rows");
      setFocusTraversable(true);
      setAccessibleRole(AccessibleRole.LIST_VIEW);
      setAccessibleHelp(messages.text("journal.lines.help"));
      setOnKeyPressed(this::pressed);
      setOnMousePressed(_ -> requestFocus());
    }

    private void pressed(KeyEvent event) {
      if (event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
        return;
      }
      if (event.getCode() == KeyCode.CONTEXT_MENU
          || event.getCode() == KeyCode.F10 && event.isShiftDown()) {
        if (selected >= 0) {
          event.consume();
          requests.menu(nodes.get(selected).line, nodes.get(selected));
        }
        return;
      }
      if (event.isShiftDown()) {
        return;
      }
      int last = nodes.size() - 1;
      switch (event.getCode()) {
        case UP -> go(selected < 0 ? last : Math.max(0, selected - 1));
        case DOWN -> go(Math.min(last, selected + 1));
        case HOME -> go(0);
        case END -> go(last);
        case SPACE -> {
          if (selected >= 0) {
            requests.toggle(nodes.get(selected).line);
          }
        }
        case ENTER -> {
          if (selected >= 0) {
            requests.edit(nodes.get(selected).line);
          }
        }
        case ESCAPE -> {
          if (selected < 0) {
            return;
          }
          requests.select(OptionalInt.empty());
        }
        default -> {
          return;
        }
      }
      event.consume();
    }

    private void go(int line) {
      if (line >= 0 && line < nodes.size() && line != selected) {
        requests.select(OptionalInt.of(line));
      }
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
      return switch (attribute) {
        case ITEM_COUNT -> nodes.size();
        case ITEM_AT_INDEX ->
            parameters[0] instanceof Integer index && index >= 0 && index < nodes.size()
                ? nodes.get(index)
                : null;
        case FOCUS_ITEM -> selected < 0 ? null : nodes.get(selected);
        case SELECTED_ITEMS ->
            FXCollections.<Node>observableArrayList(
                selected < 0 ? List.of() : List.of(nodes.get(selected)));
        default -> super.queryAccessibleAttribute(attribute, parameters);
      };
    }
  }

  private static TextFlow words(String text, String type) {
    Text words = new Text(text);
    words.getStyleClass().add(type);
    TextFlow flow = new TextFlow(words);
    flow.setMinWidth(0);
    return flow;
  }

  /** An entry. */
  private final class EntryNode extends HBox {
    private final EntryLine line;
    private final int index;
    private final Mark mark;

    EntryNode(EntryLine line, int index) {
      this.line = line;
      this.index = index;
      getStyleClass().add("journal-row");
      setAccessibleRole(AccessibleRole.LIST_ITEM);
      boolean timed = line.start().isPresent();
      if (timed) {
        getChildren().add(time(line.time()));
      }
      boolean task = line.row().keyword().isPresent();
      mark = new Mark(timed, task, line.row().done(), () -> requests.toggle(line));
      getChildren().add(mark);
      VBox texts = new VBox(words(line.row().plainTitle(), "journal-row-title"));
      texts.setMinWidth(0);
      if (timed) {
        texts.getChildren().add(words(line.place(), "journal-row-place"));
      }
      HBox.setHgrow(texts, Priority.ALWAYS);
      getChildren().add(texts);
      line.deadline()
          .ifPresent(date -> {
            Label label = new Label(date.text(), Icon.DEADLINE.node());
            label.getStyleClass().add("journal-row-deadline");
            label.setMinWidth(USE_PREF_SIZE);
            label.pseudoClassStateChanged(SOON, date.tone() == DateMark.Tone.SOON);
            label.pseudoClassStateChanged(OVERDUE, date.tone() == DateMark.Tone.OVERDUE);
            getChildren().add(label);
          });
      pseudoClassStateChanged(DONE, line.row().done());
      say(false);
      setOnMouseClicked(this::clicked);
      setOnContextMenuRequested(event -> {
        event.consume();
        requests.select(OptionalInt.of(index));
        requests.menu(line, this);
      });
    }

    void underWay(boolean value) {
      pseudoClassStateChanged(UNDER_WAY, value);
      say(value);
    }

    private void say(boolean isUnderWay) {
      setAccessibleText(
          Stream.of(
                  line.time(),
                  isUnderWay ? messages.text("journal.under-way") : "",
                  line.row().description(),
                  line.start().isPresent() ? line.place() : "")
              .filter(text -> !text.isEmpty())
              .collect(Collectors.joining(", ")));
    }

    private void clicked(MouseEvent event) {
      if (event.getButton() != MouseButton.PRIMARY) {
        return;
      }
      if (event.getClickCount() == 2) {
        requests.edit(line);
      } else if (event.getClickCount() == 1) {
        requests.select(OptionalInt.of(index));
      }
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
      return switch (attribute) {
        case INDEX -> index;
        case SELECTED -> index == selected;
        default -> super.queryAccessibleAttribute(attribute, parameters);
      };
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
      switch (action) {
        case FIRE, REQUEST_FOCUS -> requests.select(OptionalInt.of(index));
        default -> super.executeAccessibleAction(action, parameters);
      }
    }
  }

  private static Label time(String text) {
    Label time = new Label(text);
    time.getStyleClass().add("journal-row-time");
    time.setMinWidth(USE_PREF_SIZE);
    return time;
  }

  /** The state of a task, round beside a time and square under To do; else only a place. */
  private final class Mark extends StackPane {
    private final Runnable act;
    private final boolean task;
    private final boolean done;

    Mark(boolean timed, boolean task, boolean done, Runnable act) {
      this.act = act;
      this.task = task;
      this.done = done;
      getStyleClass()
          .addAll("day-mark", !task ? "day-mark-none" : timed ? "day-mark-round" : "day-mark-box");
      if (!task) {
        Region dot = new Region();
        dot.getStyleClass().add("day-mark-dot");
        getChildren().add(dot);
        return;
      }
      if (done) {
        getStyleClass().add("day-mark-done");
        getChildren().add(Icon.CHECK.node());
      }
      setPickOnBounds(true);
      setAccessibleRole(AccessibleRole.CHECK_BOX);
      setAccessibleText(messages.text(done ? "row.done.unmark" : "row.done.mark"));
      setOnMouseClicked(event -> {
        event.consume();
        if (event.getButton() == MouseButton.PRIMARY) {
          act.run();
        }
      });
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
      return attribute == AccessibleAttribute.SELECTED
          ? done
          : super.queryAccessibleAttribute(attribute, parameters);
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
      if (task && action == AccessibleAction.FIRE) {
        act.run();
      } else {
        super.executeAccessibleAction(action, parameters);
      }
    }
  }

  /** An event of the calendar of the system, on the surface that such events have everywhere. */
  private final class EventNode extends StackPane {
    EventNode(EventLine line) {
      EventRow row = line.row();
      getStyleClass().addAll("event-line", "day-event");
      row.tint().apply(this);
      setAccessibleRole(AccessibleRole.BUTTON);
      setAccessibleRoleDescription(messages.text("calendar.item.event"));
      setAccessibleText(row.description());
      Region surface = new Region();
      surface.getStyleClass().add("event-surface");
      Label time = new Label(row.time());
      time.getStyleClass().add("event-time");
      time.setMinWidth(USE_PREF_SIZE);
      HBox texts = new HBox(time, words(row.title(), "day-event-title"));
      HBox.setHgrow(texts.getChildren().getLast(), Priority.ALWAYS);
      texts.getStyleClass().add("day-event-texts");
      getChildren().addAll(surface, texts);
      setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY) {
          requests.show(row, this);
        }
      });
    }
  }
}
