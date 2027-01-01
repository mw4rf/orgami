package orgami.app.journal;

import java.lang.ref.WeakReference;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import orgami.app.i18n.Messages;
import orgami.app.journal.DayColumn.EventNode;
import orgami.app.journal.DayColumn.ReminderNode;
import orgami.app.journal.DayColumn.SystemNode;
import orgami.app.journal.JournalDay.EntryLine;
import orgami.app.journal.JournalDay.EventLine;
import orgami.app.journal.JournalDay.Group;
import orgami.app.journal.JournalDay.Line;
import orgami.app.journal.JournalDay.ReminderLine;
import orgami.app.model.DateWords;
import orgami.app.model.Filter;
import orgami.app.model.SignWords;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.journal.DayJournal.DayName;
import orgami.engine.preferences.JournalPreferences.Part;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * A day of the Journal as the Agenda lists it: the parts and the lines of the column of that day,
 * in a small size and without what the column does with them. A line goes to the Journal; its box
 * is checked here. The day is made in the background, and only the last one that was asked for is
 * shown. Used on the JavaFX Application Thread.
 *
 * <p>The lines are one stop for the Tab key: Up, Down, Home and End choose one, Enter goes to it
 * and Space marks it done or open again. Where parts fold, Left goes to the head of the part, which
 * has the keys that it has in the Journal.
 */
final class DayGlance extends VBox {
  private static final Log LOG = Log.of(DayGlance.class);
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");

  /** What the user asks for. */
  interface Owner {
    /** Goes to the Journal on the day, with the line of an entry selected. */
    void goTo(EntryInfo entry, LocalDate day);

    /** Marks a task done, or opens it again. */
    void toggle(EntryInfo entry);

    void showEvent(SystemEvent event, Node place);

    /** Shows what there is to know of a reminder of the system, as of an event. */
    default void showReminder(SystemReminder reminder, Node place) {}
  }

  /** What the lines are made of. */
  private record Asked(LocalDate day, Filter filter, SessionState state) {
    @Override
    public String toString() {
      return "Asked[" + day + "]";
    }
  }

  private final Messages messages;
  private final Supplier<LocalDateTime> clock;
  private final JournalPage journal;

  /** Null if the parts do not fold. */
  private final PartFolds folds;

  private final Owner owner;
  private final Runnable elsewhere;
  private final Background.Slot slot;

  /** The names of the day, such as its holidays. */
  private final Label names = new Label();

  private final Label summary = new Label();
  private final Lines list = new Lines();
  private final ScrollPane scroll = new ScrollPane(list);
  private final LineOwner lineOwner = new LineOwner();
  private final PartOwner partOwner = new PartOwner();

  /** The parts that were shown once, which stay what they were. */
  private final Map<Part, DayPartNode> known = new HashMap<>();

  private List<DayPartNode> parts = List.of();
  private Optional<JournalDay> shown = Optional.empty();
  private Asked asked;

  /** That of the lines that are in sight. */
  private LocalDate today = LocalDate.EPOCH;

  private Runnable then = () -> {};

  /** The line or the head that has the keyboard among them; null for none. */
  private Node current;

  private boolean busy;
  private boolean failed;

  /** Whether the next minute is waited for. */
  private boolean waiting;

  /**
   * @param title over the lines, which it does not scroll with
   * @param clock says what is under way
   * @param journal says what a day is made of, and which parts are folded
   * @param folding whether the parts fold, together with those of the Journal; else all are open
   * @param elsewhere gives the keyboard to something else, once the last line that had it is gone
   */
  DayGlance(
      Background background,
      Messages messages,
      Node title,
      Supplier<LocalDateTime> clock,
      JournalPage journal,
      boolean folding,
      Owner owner,
      Runnable elsewhere) {
    this.messages = messages;
    this.clock = clock;
    this.journal = journal;
    this.folds = folding ? journal.folds() : null;
    this.owner = owner;
    this.elsewhere = elsewhere;
    this.slot = background.slot();
    getStyleClass().add("day-glance");
    setMinSize(0, 0);
    names.getStyleClass().add("day-glance-names");
    names.setWrapText(true);
    // The lines scroll, and leave the room to what is over them.
    names.setMinHeight(USE_PREF_SIZE);
    summary.getStyleClass().add("day-glance-summary");
    summary.setWrapText(true);
    summary.setMinHeight(USE_PREF_SIZE);
    list.setAccessibleHelp(messages.text(folding ? "agenda.panel.help" : "agenda.band.help"));
    scroll.setFitToWidth(true);
    scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    scroll.setFocusTraversable(false);
    scroll.getStyleClass().add("part-list-scroll");
    // It takes the keyboard whenever it is pressed, and has no use for it.
    scroll
        .focusedProperty()
        .subscribe(focused -> {
          if (focused) {
            list.requestFocus();
          }
        });
    VBox.setVgrow(scroll, Priority.ALWAYS);
    getChildren().addAll(title, names, summary, scroll);
    if (folding) {
      folds.toggledProperty().subscribe(this::openParts);
    }
    sceneProperty()
        .subscribe(scene -> {
          if (scene != null) {
            tick();
          }
        });
    clear();
  }

  // --- What is shown ---------------------------------------------------------

  /**
   * Shows a day in a state of the session, once it is made.
   *
   * @param ready is run each time that the lines are there, or could not be made
   */
  void show(LocalDate day, Filter filter, SessionState state, Runnable ready) {
    Asked wanted = new Asked(day, filter, state);
    then = ready;
    if (wanted.equals(asked)) {
      return;
    }
    if (asked == null || !asked.day().equals(day)) {
      // Those of another day are not left there.
      clear();
      scroll.setVvalue(0);
      list.setAccessibleText(
          messages.text("journal.lines", new DateWords(messages, state.today()).title(day)));
    }
    asked = wanted;
    load();
  }

  /** The events or the reminders of the system have changed. */
  void showEvents() {
    if (asked != null) {
      load();
    }
  }

  private void load() {
    busy = true;
    JournalDay.Request request = journal.request(asked.day(), asked.filter(), asked.state());
    slot.submit(
        () -> JournalDay.of(request, messages),
        found -> {
          busy = false;
          failed = false;
          show(found);
          then.run();
        },
        failure -> {
          busy = false;
          failed = true;
          // The message of an exception may hold a text of a file.
          LOG.error("A day could not be listed: {0}", LogValue.type(failure));
          clear();
          then.run();
        });
  }

  /** Drops what is on its way. */
  void cancel() {
    slot.cancel();
    if (busy) {
      busy = false;
      asked = null;
    }
  }

  private void clear() {
    shown = Optional.empty();
    parts = List.of();
    names.setText("");
    names.setVisible(false);
    names.setManaged(false);
    DaySummary.NONE.showIn(summary);
    list.getChildren().clear();
    list.setCurrent(null);
  }

  private void show(JournalDay day) {
    if (shown.equals(Optional.of(day))) {
      return;
    }
    int place = list.rows().indexOf(current);
    Optional<Part> head = list.headOf(current).map(DayPartNode::part);
    shown = Optional.of(day);
    today = asked.state().today();
    SignWords words = new SignWords(messages, asked.state().preferences(), today);
    DaySummary.of(day.journal().summary(), words, messages).showIn(summary);
    String text =
        day.journal().dates().stream().map(DayName::text).collect(Collectors.joining(" · "));
    names.setText(text);
    names.setVisible(!text.isEmpty());
    names.setManaged(!text.isEmpty());

    List<String> times =
        day.groups().stream()
            .flatMap(group -> group.lines().stream())
            .map(line -> line instanceof EntryLine entry ? entry.time() : "")
            .filter(time -> !time.isEmpty())
            .distinct()
            .toList();
    List<DayPartNode> all = new ArrayList<>();
    int index = 0;
    for (Group group : day.groups()) {
      List<Node> rows = new ArrayList<>();
      List<DayLineNode> entries = new ArrayList<>();
      for (Line line : group.lines()) {
        switch (line) {
          case EntryLine entry -> {
            DayLineNode node = new DayLineNode(glance(entry), index++, messages, words, lineOwner);
            alignTime(node, times);
            entries.add(node);
            rows.add(node);
          }
          case EventLine event ->
              rows.add(
                  new EventNode(
                      event, messages, (row, beside) -> owner.showEvent(row.event(), beside)));
          case ReminderLine reminder ->
              rows.add(
                  new ReminderNode(
                      reminder,
                      messages,
                      (row, beside) -> owner.showReminder(row.reminder(), beside)));
        }
      }
      DayPartNode part =
          known.computeIfAbsent(
              group.part(), one -> new DayPartNode(one, messages, partOwner, folds != null));
      part.show(group.name(), rows, entries);
      all.add(part);
    }
    parts = List.copyOf(all);
    List<Node> content = new ArrayList<>();
    day.problems().forEach(problem -> content.add(DayColumn.words(problem, "day-column-problem")));
    content.addAll(parts);
    if (parts.isEmpty()) {
      content.add(TaskList.remark(messages.text("journal.nothing")));
    }
    list.getChildren().setAll(content);
    openParts();
    list.restore(place, head);
    tick();
  }

  /**
   * Gives the time of a line the room of the widest one, whatever the typeface and the clock, and
   * no more: the lists are narrow. A width of the style sheet would follow the size only.
   */
  private static void alignTime(DayLineNode line, List<String> times) {
    if (line.lookup(".journal-row-time") instanceof Label time) {
      time.minWidthProperty()
          .bind(
              Bindings.createDoubleBinding(
                  () -> widest(times, time.getFont()), time.fontProperty()));
    }
  }

  /** In bold, as the time of what is under way. */
  private static double widest(List<String> times, Font font) {
    Font bold = Font.font(font.getFamily(), FontWeight.BOLD, font.getSize());
    double width = 0;
    for (String time : times) {
      Text text = new Text(time);
      text.setFont(bold);
      width = Math.max(width, text.getLayoutBounds().getWidth());
    }
    return Math.ceil(width) + 1;
  }

  /** The heading above an entry is for the Journal: a glance has the title. */
  private static EntryLine glance(EntryLine line) {
    return new EntryLine(
        line.part(),
        line.line(),
        line.row(),
        line.assumed(),
        line.time(),
        "",
        line.sign(),
        line.writable());
  }

  private boolean isPast() {
    return shown.filter(day -> day.day().isBefore(today)).isPresent();
  }

  private void openParts() {
    for (DayPartNode part : parts) {
      part.setOpen(folds == null || folds.isOpen(part.part(), isPast()));
    }
    if (list.headOf(current).isEmpty() && current != null && !list.rows().contains(current)) {
      parts.stream()
          .filter(part -> part.body().getChildren().contains(current))
          .findFirst()
          .ifPresentOrElse(part -> list.setCurrent(part.head()), () -> list.setCurrent(null));
    }
  }

  /** Has the lines as they are now, and again at each minute while they are there. */
  private void tick() {
    LocalDateTime time = clock.get();
    boolean isToday = shown.filter(day -> day.day().equals(time.toLocalDate())).isPresent();
    parts.forEach(part -> part.lines().forEach(line -> line.at(time, isToday)));
    if (!waiting && getScene() != null) {
      waiting = true;
      DayColumn.waitForNextMinute(
          new WeakReference<>(this),
          time,
          glance -> {
            glance.waiting = false;
            if (glance.getScene() != null) {
              glance.tick();
            }
          });
    }
  }

  /** The day that is in sight, once it is made. */
  Optional<JournalDay> day() {
    return shown;
  }

  /** Whether the lines that were asked for are there. */
  boolean isReady() {
    return !busy;
  }

  boolean hasFailed() {
    return failed;
  }

  // --- Layout ----------------------------------------------------------------

  @Override
  public Orientation getContentBias() {
    return Orientation.HORIZONTAL;
  }

  /** The lines may be of several rows, which the part that scrolls does not say of them. */
  @Override
  protected double computePrefHeight(double width) {
    double room = width < 0 ? -1 : Math.max(0, width - snappedLeftInset() - snappedRightInset());
    double height = snappedTopInset() + snappedBottomInset();
    for (Node node : getManagedChildren()) {
      height += Math.ceil((node == scroll ? list : node).prefHeight(room));
    }
    return height;
  }

  // --- Heads and lines -------------------------------------------------------

  private final class LineOwner implements DayLineNode.Owner {
    @Override
    public void select(DayLineNode line) {
      owner.goTo(line.line().entry(), shown.orElseThrow().day());
    }

    @Override
    public void focus(DayLineNode line) {
      list.go(line);
    }

    @Override
    public void open(DayLineNode line) {
      select(line);
    }

    @Override
    public void unfold(DayLineNode line, boolean open) {
      // No line is opened in its place here: a click on its title goes to the Journal too.
      select(line);
    }

    @Override
    public void toggle(EntryLine line) {
      if (line.row().keyword().isPresent()) {
        owner.toggle(line.entry());
      }
    }

    @Override
    public void menu(DayLineNode line) {
      // It is in the Journal.
    }

    @Override
    public int indexOf(Node node) {
      return list.items().indexOf(node);
    }
  }

  private final class PartOwner implements DayPartNode.Owner {
    @Override
    public void fold(DayPartNode part) {
      folds.toggle(part.part(), isPast());
    }

    @Override
    public void go(DayPartNode part) {
      list.go(part.head());
    }

    @Override
    public int indexOf(Node node) {
      return list.items().indexOf(node);
    }
  }

  private final class Lines extends VBox {
    Lines() {
      getStyleClass().add("day-glance-lines");
      setAccessibleRole(AccessibleRole.LIST_VIEW);
      setOnKeyPressed(this::pressed);
      addEventFilter(MouseEvent.MOUSE_PRESSED, this::pointed);
      // A line would go to the Journal, as it does by a click.
      addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, ContextMenuEvent::consume);
      focusedProperty()
          .subscribe(focused -> {
            if (focused && current == null) {
              restore(0, Optional.empty());
            }
          });
    }

    /** The lines that are in sight, those of other calendars included. */
    List<Node> rows() {
      return parts.stream()
          .filter(DayPartNode::isOpen)
          .flatMap(part -> part.body().getChildren().stream())
          .toList();
    }

    /** All that can have the keyboard, from the top. */
    List<Node> items() {
      return parts.stream()
          .flatMap(part ->
              Stream.concat(
                  folds == null ? Stream.empty() : Stream.of(part.head()),
                  part.isOpen() ? part.body().getChildren().stream() : Stream.empty()))
          .toList();
    }

    Optional<DayPartNode> headOf(Node node) {
      return parts.stream().filter(part -> part.head() == node).findFirst();
    }

    void setCurrent(Node value) {
      current = value;
      for (DayPartNode part : parts) {
        part.setCurrent(part.head() == value);
        for (Node row : part.body().getChildren()) {
          if (row instanceof DayLineNode line) {
            line.setSelected(row == value);
          } else {
            row.pseudoClassStateChanged(SELECTED, row == value);
          }
        }
      }
      notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
      notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED_ITEMS);
    }

    void go(Node node) {
      setCurrent(node);
      requestFocus();
      reveal(node);
    }

    /** Has the keyboard where it was before the lines were made again, or as near as it can be. */
    void restore(int place, Optional<Part> head) {
      setFocusTraversable(!items().isEmpty());
      Optional<Node> same =
          head.flatMap(part -> parts.stream().filter(one -> one.part().equals(part)).findFirst())
              .map(DayPartNode::head);
      List<Node> rows = rows();
      if (same.isPresent()) {
        setCurrent(same.get());
      } else if (place < 0 && !isFocused()) {
        setCurrent(null);
      } else if (!rows.isEmpty()) {
        setCurrent(rows.get(Math.clamp(place, 0, rows.size() - 1)));
      } else {
        setCurrent(items().stream().findFirst().orElse(null));
      }
      if (isFocused()) {
        if (current == null) {
          elsewhere.run();
        } else {
          reveal(current);
        }
      }
    }

    /** What is pressed has the keyboard from then on. */
    private void pointed(MouseEvent event) {
      for (Node node = (Node) event.getTarget();
          node != null && node != this;
          node = node.getParent()) {
        if (items().contains(node)) {
          setCurrent(node);
          break;
        }
      }
      requestFocus();
    }

    private void pressed(KeyEvent event) {
      if (event.isShortcutDown()
          || event.isAltDown()
          || event.isShiftDown()
          || event.isControlDown()) {
        return;
      }
      Optional<DayPartNode> part = headOf(current);
      if (part.isPresent() ? atHead(event.getCode(), part.get()) : atRow(event.getCode())) {
        event.consume();
      }
    }

    private boolean atHead(KeyCode key, DayPartNode part) {
      int at = parts.indexOf(part);
      switch (key) {
        case UP -> go(parts.get(Math.max(0, at - 1)).head());
        case DOWN -> go(parts.get(Math.min(parts.size() - 1, at + 1)).head());
        case RIGHT -> {
          if (part.isOpen()) {
            go(part.body().getChildren().getFirst());
          } else {
            partOwner.fold(part);
          }
        }
        case LEFT -> {
          if (part.isOpen()) {
            partOwner.fold(part);
          }
        }
        case SPACE, ENTER -> partOwner.fold(part);
        case HOME -> goToRow(0);
        case END -> goToRow(Integer.MAX_VALUE);
        default -> {
          return false;
        }
      }
      return true;
    }

    private boolean atRow(KeyCode key) {
      int at = rows().indexOf(current);
      switch (key) {
        case UP -> goToRow(at - 1);
        case DOWN -> goToRow(at + 1);
        case HOME -> goToRow(0);
        case END -> goToRow(Integer.MAX_VALUE);
        case LEFT -> {
          if (folds == null) {
            return false;
          }
          parts.stream()
              .filter(part -> part.body().getChildren().contains(current))
              .findFirst()
              .ifPresent(part -> go(part.head()));
        }
        case SPACE -> {
          if (current instanceof DayLineNode line) {
            lineOwner.toggle(line.line());
          } else if (current instanceof SystemNode shownOnly) {
            shownOnly.act();
          }
        }
        case ENTER -> {
          if (current instanceof DayLineNode line) {
            lineOwner.select(line);
          } else if (current instanceof SystemNode shownOnly) {
            shownOnly.act();
          }
        }
        default -> {
          return false;
        }
      }
      return true;
    }

    private void goToRow(int wanted) {
      List<Node> rows = rows();
      if (!rows.isEmpty()) {
        go(rows.get(Math.clamp(wanted, 0, rows.size() - 1)));
      }
    }

    /** The first line of a part comes with the name of the part. */
    private void reveal(Node node) {
      if (getScene() == null) {
        return;
      }
      applyCss();
      scroll.layout();
      double view = scroll.getViewportBounds().getHeight();
      double most = getHeight() - view;
      if (most <= 0 || view <= 0) {
        return;
      }
      Node from =
          parts.stream()
              .filter(
                  part -> part.body().getChildren().stream().findFirst().equals(Optional.of(node)))
              .map(DayPartNode::head)
              .findFirst()
              .orElse(node);
      double first = bounds(from).getMinY();
      double last = bounds(node).getMaxY();
      double top = scroll.getVvalue() * most;
      double wanted = Math.min(Math.max(top, last - view), first);
      scroll.setVvalue(Math.clamp(wanted, 0, most) / most);
    }

    private Bounds bounds(Node node) {
      return sceneToLocal(node.localToScene(node.getLayoutBounds()));
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
      return switch (attribute) {
        case ITEM_COUNT -> items().size();
        case ITEM_AT_INDEX ->
            parameters[0] instanceof Integer index && index >= 0 && index < items().size()
                ? items().get(index)
                : null;
        case FOCUS_ITEM -> current;
        case SELECTED_ITEMS ->
            FXCollections.<Node>observableArrayList(Stream.ofNullable(current).toList());
        default -> super.queryAccessibleAttribute(attribute, parameters);
      };
    }
  }
}
