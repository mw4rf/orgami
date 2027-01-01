package orgami.app.journal;

import java.lang.ref.WeakReference;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.TraversalDirection;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import orgami.app.controls.CalendarLabels;
import orgami.app.controls.ReminderMark;
import orgami.app.controls.RowDrag;
import orgami.app.controls.ShorterLabel;
import orgami.app.i18n.Messages;
import orgami.app.journal.JournalDay.EntryLine;
import orgami.app.journal.JournalDay.EventLine;
import orgami.app.journal.JournalDay.Group;
import orgami.app.journal.JournalDay.Line;
import orgami.app.journal.JournalDay.ReminderLine;
import orgami.app.model.ClockWords;
import orgami.app.model.DateWords;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.EventRow;
import orgami.app.model.ListItem.ReminderRow;
import orgami.app.model.SignWords;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.preferences.JournalPreferences.Part;
import orgami.engine.preferences.Preferences;

/**
 * The column of a day in the Journal: its number, what was done of it, and its parts, each with a
 * head that folds it. It decides nothing of the entries: whoever has it is asked, and says which
 * line is selected.
 *
 * <p>Heads and lines are one stop for the Tab key. Up, Down, Home and End select a line, whatever
 * the part, and pass over the folded ones; Left goes to the head of the part. On a head, Up and
 * Down go to the other heads, Right unfolds the part or goes into it, Left folds it and Space does
 * either. On a line, Space marks it done or open again, Enter opens its page, Escape goes back.
 *
 * <p>The selected line can be open, with something under it: Right opens it, then goes into what is
 * there, as Tab does; Left closes it before it goes to the head.
 */
final class DayColumn extends VBox {
  private static final PseudoClass STACKED = PseudoClass.getPseudoClass("stacked");
  private static final PseudoClass NONE_SELECTED = PseudoClass.getPseudoClass("none-selected");

  /** What the user asks for. */
  interface Requests {
    /** Selects a line, by its place among the entries of the day. */
    void select(int line);

    /** Selects a line and shows what is under it, or takes that away. */
    void unfold(int line, boolean open);

    /** Shows the page of an entry. */
    void open(EntryLine line);

    /**
     * Goes back a step: closes the line that is open, else leaves the page of an entry, else the
     * selected line.
     *
     * @return whether there was one
     */
    boolean back();

    /** The keyboard has left the lines for the head of a part. */
    void leaveLines();

    void toggle(EntryLine line);

    void menu(EntryLine line, Node place);

    void show(EventRow event, Node place);

    void show(ReminderRow reminder, Node place);
  }

  private final Messages messages;
  private final Supplier<LocalDateTime> clock;
  private final Requests requests;
  private final Label number = new Label();
  private final ShorterLabel weekday = new ShorterLabel("day-column-weekday");
  private final ShorterLabel month = new ShorterLabel("day-column-month");
  private final Label summary = new Label();
  private final HBox top = new HBox();
  private final VBox names = new VBox();
  private final Lines list;
  private final ScrollPane scroll;
  private final NowLine now = new NowLine();

  /** The parts that were shown once, so that a part and its action stay what they were. */
  private final Map<Part, DayPartNode> known = new HashMap<>();

  private final Map<Part, Node> actions = new HashMap<>();
  private final LineOwner lineOwner = new LineOwner();
  private final PartOwner partOwner = new PartOwner();

  /** The parts in sight, in their order. */
  private List<DayPartNode> parts = List.of();

  /** All entries, those of the folded parts too. */
  private List<DayLineNode> nodes = List.of();

  private JournalDay day;
  private LocalDate today = LocalDate.EPOCH;
  private boolean showsNow = true;
  private int selected = -1;

  /** Whether the selected line is open. */
  private boolean unfolded;

  /** What had the keyboard in the lines while they are made again; null for nothing. */
  private Node keeper;

  /** Whether that was seen. */
  private boolean showsFocus;

  /** The part whose head has the keyboard; null if it is a line, or nothing. */
  private Part head;

  /** Where the selected line was among those in sight, for one that is gone. */
  private int place = -1;

  private final PartFolds folds;

  /** Whether some parts are open now against what is kept; not kept. */
  private final Map<Part, Boolean> forNow = new HashMap<>();

  /** Whether the page is narrow, with the note under the lines. */
  private boolean stacked;

  private Function<EntryLine, Optional<Node>> underLine = _ -> Optional.empty();

  private final LineDrag drag = new LineDrag();

  /** Schedule as hours, in the place of its lines while that is wanted. */
  private final DayHours hours;

  /** Whether the hours have just come, and are to be in sight with the head of their part. */
  private boolean hoursCame;

  /** Whether they came with another day, and not to the day that was there. */
  private boolean dayCame;

  /** Whether they were there before the lines were made again, for the same day. */
  private boolean hoursStay;

  /** Whether the next minute is waited for. */
  private boolean waiting;

  /**
   * @param clock the time of the line of now
   * @param hours what Schedule is shown as while they are on
   */
  DayColumn(
      Messages messages,
      Supplier<LocalDateTime> clock,
      PartFolds folds,
      DayHours hours,
      Requests requests) {
    this.hours = hours;
    this.messages = messages;
    this.clock = clock;
    this.requests = requests;
    this.folds = folds;
    this.list = new Lines();
    this.scroll = new ScrollPane(list);
    getStyleClass().add("day-column");
    number.getStyleClass().add("day-column-number");
    number.setMinWidth(USE_PREF_SIZE);
    summary.getStyleClass().add("day-column-summary");
    summary.setWrapText(true);
    names.getStyleClass().add("day-column-names");
    names.setMinWidth(0);
    HBox.setHgrow(names, Priority.ALWAYS);
    top.getStyleClass().add("day-column-head");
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
    scroll
        .viewportBoundsProperty()
        .subscribe(view -> {
          hours.setRoom(view.getHeight());
          if (hoursCame && view.getHeight() > 0) {
            // They came before the lines had a height.
            Platform.runLater(this::revealNewHours);
          }
        });
    VBox.setVgrow(scroll, Priority.ALWAYS);
    getChildren().addAll(top, rule(), scroll);
    placeHead();
    // They may be changed where the day is listed elsewhere.
    folds
        .toggledProperty()
        .subscribe(_ -> {
          openParts();
          showCurrent();
        });
    sceneProperty()
        .subscribe(scene -> {
          if (scene != null) {
            tick();
          }
        });
  }

  /** One above the other, or on one row where height is what is missing. */
  private void placeHead() {
    getChildren().remove(summary);
    if (stacked) {
      names.getChildren().clear();
      top.getChildren().setAll(number, weekday, month, summary);
    } else {
      top.getChildren().setAll(number, names);
      names.getChildren().setAll(weekday, month);
      getChildren().add(1, summary);
    }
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
  void showDay(LocalDate shown, LocalDate now, List<String> filters) {
    today = now;
    number.setText(Integer.toString(shown.getDayOfMonth()));
    DateWords words = new DateWords(messages, now);
    weekday.setForms(List.of(words.dayName(shown), words.shortDayName(shown)));
    YearMonth of = YearMonth.from(shown);
    month.setForms(
        Stream.concat(Stream.of(words.month(of)), words.shorterMonths(of).stream())
            .map(one ->
                Stream.concat(Stream.of(one), filters.stream()).collect(Collectors.joining(" · ")))
            .toList());
    list.setAccessibleText(messages.text("journal.lines", words.title(shown)));
    // The lines may stay the same while the time is said in another way.
    placeNow();
  }

  /** Shows no lines until there are others. */
  void clear() {
    drag.cancel();
    if (hours.grid().isFocused()) {
      // They are not there for a moment, and the lines are.
      list.requestFocus();
    }
    hours.clear();
    day = null;
    selected = -1;
    head = null;
    place = -1;
    forNow.clear();
    nodes = List.of();
    parts = List.of();
    DaySummary.NONE.showIn(summary);
    list.getChildren().clear();
    scroll.setVvalue(0);
  }

  /** Shows the lines of the day, with none selected. The head that has the keyboard keeps it. */
  void show(JournalDay value, Preferences preferences) {
    drag.cancel();
    Node owner = getScene() == null ? null : getScene().getFocusOwner();
    keeper = owner != list && isInLines(owner) ? owner : null;
    showsFocus = keeper != null && keeper.isFocusVisible();
    boolean had = day != null && hours.getParent() != null;
    hoursStay = had && hours.isShown() && selected >= 0;
    dayCame = day == null || dayCame && hoursCame;
    hoursCame = hours.isShown() && (!had || hoursCame);
    day = value;
    selected = -1;
    SignWords words = new SignWords(messages, preferences, today);
    DaySummary.of(value.journal().summary(), words, messages).showIn(summary);
    List<DayLineNode> all = new ArrayList<>();
    List<DayPartNode> shown = new ArrayList<>();
    for (Group group : groups(value)) {
      List<Node> inPart = new ArrayList<>();
      List<Node> under = new ArrayList<>();
      List<DayLineNode> entries = new ArrayList<>();
      for (Line line : group.lines()) {
        switch (line) {
          case EntryLine entry -> {
            DayLineNode node = new DayLineNode(entry, all.size(), messages, words, lineOwner);
            drag.follow(node);
            all.add(node);
            entries.add(node);
            inPart.add(node);
          }
          case EventLine event -> inPart.add(new EventNode(event, messages, requests::show));
          case ReminderLine reminder ->
              inPart.add(new ReminderNode(reminder, messages, requests::show));
        }
        if (!hours.has(line)) {
          under.add(inPart.getLast());
        }
      }
      DayPartNode part = known.computeIfAbsent(group.part(), this::part);
      if (isHours(group.part())) {
        part.showInstead(group.name(), inPart.size(), hours, under, entries);
      } else {
        part.show(group.name(), inPart, entries);
      }
      shown.add(part);
    }
    nodes = List.copyOf(all);
    parts = List.copyOf(shown);
    if (head != null && parts.stream().noneMatch(part -> part.part().equals(head))) {
      head = null;
    }
    List<Node> content = new ArrayList<>();
    value.problems().forEach(problem -> content.add(words(problem, "day-column-problem")));
    content.addAll(parts);
    if (parts.isEmpty()) {
      Label nothing = new Label(messages.text("journal.nothing"));
      nothing.getStyleClass().add("day-column-nothing");
      nothing.setWrapText(true);
      content.add(nothing);
    }
    if (!list.getChildren().equals(content)) {
      list.getChildren().setAll(content);
    }
    openParts();
    showCurrent();
    placeNow();
    tick();
  }

  /** The parts with a line, and Schedule without one if it is shown as hours. */
  private List<Group> groups(JournalDay value) {
    if (!hours.isShown()) {
      return value.groups();
    }
    return value.groupsWith(NamedPart.SCHEDULE, messages);
  }

  /** Whether a part has hours above its lines. */
  private boolean isHours(Part part) {
    return part == NamedPart.SCHEDULE && hours.isShown();
  }

  /** Whether an entry stands in the hours, where the keys of the lines do not go. */
  private boolean isInHours(DayLineNode node) {
    return isHours(node.line().part()) && hours.has(node.line());
  }

  private DayPartNode part(Part part) {
    DayPartNode node = new DayPartNode(part, messages, partOwner);
    node.setAction(Optional.ofNullable(actions.get(part)));
    return node;
  }

  /** Puts the action of a part at the right of its head; null for none. */
  void setAction(Part part, Node action) {
    if (action == null) {
      actions.remove(part);
    } else {
      actions.put(part, action);
    }
    if (known.containsKey(part)) {
      known.get(part).setAction(Optional.ofNullable(action));
    }
  }

  /**
   * Sets what gives the node under the line that is open. It is asked when a line is opened and
   * when the lines are made again.
   */
  void setUnderLine(Function<EntryLine, Optional<Node>> value) {
    underLine = value;
    showUnderLine();
  }

  void showUnderLine() {
    for (DayLineNode node : nodes) {
      boolean open = node.index() == selected && unfolded;
      node.setOpen(open);
      node.setUnder(open ? underLine.apply(node.line()) : Optional.empty());
    }
  }

  /** Sets where the lines can be dragged to: see {@link JournalPage#setRowDrag}. */
  void setRowDrag(RowDrag places, Function<EntryLine, Optional<String>> stays) {
    drag.set(places, stays);
  }

  private boolean isInLines(Node node) {
    for (Node one = node; one != null; one = one.getParent()) {
      if (one == list) {
        return true;
      }
    }
    return false;
  }

  /** What had the keyboard has it again, or the lines if it is gone. */
  private void giveBack() {
    Node before = keeper;
    keeper = null;
    if (before == null) {
      return;
    }
    if (!isInLines(before) || before.isDisabled()) {
      focusLines();
    } else if (!before.isFocused() && (!showsFocus || !isUnderLine(before))) {
      before.requestFocus();
    }
  }

  /** Whether it was under the open line, where it has the keyboard again as the keys give it. */
  private boolean isUnderLine(Node control) {
    return selected >= 0
        && nodes
            .get(selected)
            .under()
            .filter(OpenLine.class::isInstance)
            .filter(under -> ((OpenLine) under).focus(control))
            .isPresent();
  }

  /** Gives the lines the keyboard as the Tab key does, so that the frame is there. */
  void focusLines() {
    top.requestFocusTraversal(TraversalDirection.NEXT);
    if (!list.isFocused()) {
      list.requestFocus();
    }
  }

  // --- The selected line -----------------------------------------------------

  /**
   * Marks the line that is selected.
   *
   * @param open whether it is open
   */
  void select(OptionalInt wanted, boolean open) {
    boolean came = day != null && hoursCame;
    mark(wanted, open);
    hoursStay = false;
    if (came) {
      revealNewHours();
    }
    giveBack();
  }

  private void mark(OptionalInt wanted, boolean open) {
    int value = wanted.orElse(-1);
    if (value >= 0) {
      head = null;
    }
    if (value == selected && value < 0) {
      showCurrent();
      return;
    }
    boolean other = value != selected || open != unfolded;
    selected = value;
    unfolded = open;
    showCurrent();
    if (other) {
      showUnderLine();
    }
    if (selected >= 0) {
      place = inSight().indexOf(nodes.get(selected));
      DayLineNode node = nodes.get(selected);
      if (isInHours(node)) {
        // Where the user has scrolled to since they came is not left for them.
        if (!hours.grid().isFocused() && !hoursStay) {
          revealHours();
        }
        return;
      }
      if (isInSight(selected) && partOf(node).lines().getFirst() == node) {
        reveal(partOf(node).head());
      }
      reveal(node);
    }
  }

  private void showCurrent() {
    nodes.forEach(node -> node.setSelected(node.index() == selected));
    parts.forEach(part -> part.setCurrent(part.part().equals(head)));
    list.pseudoClassStateChanged(NONE_SELECTED, current() == null);
    list.notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
    list.notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED_ITEMS);
  }

  /** The head or the line that has the keyboard; null for none. */
  private Node current() {
    Optional<DayPartNode> part = partOfHead();
    return part.isPresent()
        ? part.get().head()
        : selected >= 0 && isLine(selected) ? nodes.get(selected) : null;
  }

  private Optional<DayPartNode> partOfHead() {
    return head == null
        ? Optional.empty()
        : parts.stream().filter(part -> part.part().equals(head)).findFirst();
  }

  private void goToHead(DayPartNode part) {
    head = part.part();
    requests.leaveLines();
    showCurrent();
    reveal(part.head());
  }

  /** The lines whose part is open. */
  private List<DayLineNode> inSight() {
    return parts.stream()
        .filter(DayPartNode::isOpen)
        .flatMap(part -> part.lines().stream())
        .filter(node -> !isInHours(node))
        .toList();
  }

  /** Whether the part of an entry is open. */
  boolean isInSight(int line) {
    return partOf(nodes.get(line)).isOpen();
  }

  /** Whether an entry is a line in sight, and not in the hours. */
  private boolean isLine(int line) {
    return inSight().contains(nodes.get(line));
  }

  private DayPartNode partOf(DayLineNode line) {
    return parts.stream().filter(part -> part.lines().contains(line)).findFirst().orElseThrow();
  }

  /** Has the hours in sight with the head of their part, once they are there and have a height. */
  private void revealNewHours() {
    if (hoursCame && scroll.getViewportBounds().getHeight() > 0) {
      hoursCame = false;
      if (hours.isShown()) {
        revealHours();
        if (dayCame && selected >= 0 && isLine(selected)) {
          // Whoever goes to a line of another day wants to see it.
          reveal(nodes.get(selected));
        }
      }
    }
  }

  /** The head is what is in sight if there is no room for both. */
  private void revealHours() {
    parts.stream()
        .filter(part -> isHours(part.part()))
        .findFirst()
        .ifPresent(part -> {
          if (part.isOpen()) {
            reveal(hours);
          }
          reveal(part.head());
        });
  }

  /** Has a line, a head or something in them in sight. */
  void reveal(Node node) {
    if (getScene() == null || !isInLines(node)) {
      return;
    }
    list.applyCss();
    scroll.layout();
    Bounds bounds = list.sceneToLocal(node.localToScene(node.getLayoutBounds()));
    double view = scroll.getViewportBounds().getHeight();
    double most = list.getHeight() - view;
    if (most <= 0 || view <= 0) {
      return;
    }
    double top = scroll.getVvalue() * most;
    if (bounds.getMinY() < top) {
      scroll.setVvalue(Math.max(0, bounds.getMinY()) / most);
    } else if (bounds.getMaxY() > top + view) {
      // The top of one that is higher than the view.
      double wanted = Math.min(bounds.getMinY(), bounds.getMaxY() - view);
      scroll.setVvalue(Math.min(most, wanted) / most);
    }
  }

  /**
   * Leaves what is under the open line for the next line in sight.
   *
   * @return whether there is one
   */
  boolean goToNextLine() {
    List<DayLineNode> all = inSight();
    int next = selected < 0 ? -1 : all.indexOf(nodes.get(selected)) + 1;
    if (next <= 0 || next >= all.size()) {
      return false;
    }
    focusLines();
    requests.select(all.get(next).index());
    return true;
  }

  /** The node of the selected line, or the lines if there is none in sight. */
  Node selectedNode() {
    return selected < 0 || !isInSight(selected)
        ? list
        : isLine(selected) ? nodes.get(selected) : hours.selectedNode();
  }

  Node list() {
    return list;
  }

  /**
   * Shows where rows would be in the hours if the user let go of them now. Only what is in sight of
   * the hours is a place. At the edge of the lines, the hours come into sight.
   */
  void bringToHours(List<EntryRow> rows, double sceneX, double sceneY, boolean fine) {
    Point2D at = scroll.sceneToLocal(sceneX, sceneY);
    if (!hours.isShown() || !isInLines(hours) || !scroll.contains(at)) {
      hours.sendAway();
      return;
    }
    double edge = 1.5 * summary.getFont().getSize();
    if (at.getY() < edge || at.getY() > scroll.getHeight() - edge) {
      reveal(hours);
      scroll.layout();
    }
    hours.bring(rows, sceneX, sceneY, fine);
  }

  // --- Folds -----------------------------------------------------------------

  /** Has only the two first parts of orgami open at first, and keeps nothing of what follows. */
  void setStacked(boolean value) {
    if (value == stacked) {
      return;
    }
    stacked = value;
    pseudoClassStateChanged(STACKED, stacked);
    placeHead();
    forNow.clear();
    if (selected >= 0) {
      // It stays where it can be seen.
      forNow.put(nodes.get(selected).line().part(), true);
    }
    openParts();
    showCurrent();
  }

  /** Unfolds the part of a line for now, as somebody has asked for the line. */
  void unfold(int line) {
    if (!isInSight(line)) {
      forNow.put(nodes.get(line).line().part(), true);
      openParts();
    }
  }

  private void openParts() {
    for (DayPartNode part : parts) {
      boolean open = isOpen(part.part());
      if (open != part.isOpen()) {
        part.setOpen(open);
      }
    }
  }

  private boolean isOpen(Part part) {
    if (forNow.containsKey(part)) {
      return forNow.get(part);
    }
    return stacked
        ? part == NamedPart.SCHEDULE || part == NamedPart.TO_DO
        : folds.isOpen(part, isPast());
  }

  private boolean isPast() {
    return day != null && day.day().isBefore(today);
  }

  private void fold(DayPartNode part) {
    boolean open = !part.isOpen();
    forNow.remove(part.part());
    if (stacked) {
      forNow.put(part.part(), open);
    } else if (isOpen(part.part()) != open) {
      folds.toggle(part.part(), isPast());
    }
    boolean hides = !open && selected >= 0 && part.lines().contains(nodes.get(selected));
    openParts();
    if (hides) {
      goToHead(part);
    } else {
      showCurrent();
    }
  }

  // --- The line of now -------------------------------------------------------

  /** Has a line of now, or none. */
  void setShowsNow(boolean value) {
    if (showsNow != value) {
      showsNow = value;
      placeNow();
    }
  }

  /** Puts the line of now between what has started and what has not. */
  private void placeNow() {
    if (day == null) {
      return;
    }
    LocalDateTime time = clock.get();
    boolean isToday = day.day().equals(time.toLocalDate());
    nodes.forEach(node -> node.at(time, isToday));
    hours.tick();
    Optional<Group> schedule =
        day.part(NamedPart.SCHEDULE).filter(part -> isToday && showsNow && !isHours(part.part()));
    if (schedule.isEmpty()) {
      if (now.getParent() instanceof VBox body) {
        body.getChildren().remove(now);
      }
      return;
    }
    int minute = JournalDay.minute(time.toLocalTime());
    List<Line> lines = schedule.get().lines();
    int at = 0;
    while (at < lines.size() && lines.get(at).start().orElse(-1) <= minute) {
      at++;
    }
    now.show(time);
    VBox body = known.get(NamedPart.SCHEDULE).body();
    if (body.getChildren().indexOf(now) != at) {
      body.getChildren().remove(now);
      body.getChildren().add(at, now);
    }
  }

  void tick() {
    placeNow();
    if (!waiting && getScene() != null) {
      waiting = true;
      waitForNextMinute(
          new WeakReference<>(this),
          clock.get(),
          column -> {
            column.waiting = false;
            if (column.getScene() != null) {
              column.tick();
            }
          });
    }
  }

  /** What waits must not keep the part of a window, and with it the window that was closed. */
  static <T> void waitForNextMinute(WeakReference<T> part, LocalDateTime time, Consumer<T> then) {
    CompletableFuture.delayedExecutor(
            60_000 - 1000L * time.getSecond() - time.getNano() / 1_000_000,
            TimeUnit.MILLISECONDS,
            Platform::runLater)
        .execute(() -> {
          T known = part.get();
          if (known != null) {
            then.accept(known);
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
      String text = new ClockWords(messages, when.toLocalDate()).time(when);
      time.setText(text);
      time.setAccessibleText(messages.text("journal.now", text));
    }
  }

  // --- Heads and lines -------------------------------------------------------

  private final class LineOwner implements DayLineNode.Owner {
    @Override
    public void select(DayLineNode line) {
      requests.select(line.index());
    }

    @Override
    public void open(DayLineNode line) {
      requests.open(line.line());
    }

    @Override
    public void toggle(EntryLine line) {
      requests.toggle(line);
    }

    @Override
    public void unfold(DayLineNode line, boolean open) {
      requests.unfold(line.index(), open);
    }

    @Override
    public void menu(DayLineNode line) {
      requests.menu(line.line(), line);
    }

    @Override
    public int indexOf(Node node) {
      return list.items().indexOf(node);
    }
  }

  private final class PartOwner implements DayPartNode.Owner {
    @Override
    public void fold(DayPartNode part) {
      DayColumn.this.fold(part);
    }

    @Override
    public void go(DayPartNode part) {
      goToHead(part);
    }

    @Override
    public int indexOf(Node node) {
      return list.items().indexOf(node);
    }
  }

  /** All heads and lines, one stop for the Tab key. */
  private final class Lines extends VBox {
    Lines() {
      getStyleClass().add("journal-rows");
      setFocusTraversable(true);
      setAccessibleRole(AccessibleRole.LIST_VIEW);
      setAccessibleHelp(messages.text("journal.lines.help"));
      setOnKeyPressed(this::pressed);
      setOnMousePressed(_ -> requestFocus());
    }

    /** What is in sight, from the top. */
    List<Node> items() {
      List<Node> all = new ArrayList<>();
      for (DayPartNode part : parts) {
        all.add(part.head());
        if (part.isOpen()) {
          all.addAll(part.lines().stream().filter(node -> !isInHours(node)).toList());
        }
      }
      return all;
    }

    private void pressed(KeyEvent event) {
      if (event.getCode() == KeyCode.ESCAPE && drag.cancel()) {
        event.consume();
        return;
      }
      if (event.getTarget() != this && event.getCode() != KeyCode.ESCAPE) {
        // It is for what is under a line, or at the head of a part.
        return;
      }
      if (event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
        return;
      }
      Optional<DayPartNode> atHead = partOfHead();
      Optional<DayLineNode> line =
          atHead.isEmpty() && selected >= 0 && isLine(selected)
              ? Optional.of(nodes.get(selected))
              : Optional.empty();
      if (event.getCode() == KeyCode.CONTEXT_MENU
          || event.getCode() == KeyCode.F10 && event.isShiftDown()) {
        line.ifPresent(node -> {
          event.consume();
          requests.menu(node.line(), node);
        });
        return;
      }
      if (event.isShiftDown()) {
        return;
      }
      boolean used =
          event.getCode() == KeyCode.ESCAPE
              ? goBack()
              : atHead.isPresent()
                  ? pressedOnHead(event.getCode(), atHead.get())
                  : pressedOnLine(event.getCode(), line);
      if (used) {
        event.consume();
      }
    }

    private boolean goBack() {
      boolean wasAtHead = head != null;
      head = null;
      place = -1;
      boolean went = requests.back();
      showCurrent();
      return went || wasAtHead;
    }

    private boolean pressedOnHead(KeyCode key, DayPartNode part) {
      switch (key) {
        case UP -> goToHead(parts.get(Math.max(0, parts.indexOf(part) - 1)));
        case DOWN -> goToHead(parts.get(Math.min(parts.size() - 1, parts.indexOf(part) + 1)));
        case RIGHT -> {
          if (!part.isOpen()) {
            fold(part);
          } else if (isHours(part.part())) {
            hours.enter();
          } else if (!part.lines().isEmpty()) {
            requests.select(part.lines().getFirst().index());
          }
        }
        case LEFT -> {
          if (part.isOpen()) {
            fold(part);
          }
        }
        case SPACE, ENTER -> fold(part);
        case HOME -> goToLine(0);
        case END -> goToLine(Integer.MAX_VALUE);
        default -> {
          return false;
        }
      }
      return true;
    }

    private boolean pressedOnLine(KeyCode key, Optional<DayLineNode> line) {
      int at = line.map(inSight()::indexOf).orElse(-1);
      switch (key) {
        // Without a line they go on from where one was.
        case UP -> goToLine(at >= 0 ? at - 1 : place >= 0 ? place - 1 : Integer.MAX_VALUE);
        case DOWN -> goToLine(at >= 0 ? at + 1 : Math.max(0, place));
        case HOME -> goToLine(0);
        case END -> goToLine(Integer.MAX_VALUE);
        case LEFT ->
            line.ifPresent(node -> {
              if (unfolded) {
                requests.unfold(node.index(), false);
              } else {
                goToHead(partOf(node));
              }
            });
        case RIGHT ->
            line.ifPresent(node -> {
              if (unfolded) {
                goUnder(node);
              } else {
                requests.unfold(node.index(), true);
              }
            });
        case TAB -> {
          return unfolded && line.filter(this::goUnder).isPresent();
        }
        case SPACE -> line.ifPresent(node -> requests.toggle(node.line()));
        case ENTER -> line.ifPresent(node -> requests.open(node.line()));
        default -> {
          return false;
        }
      }
      return true;
    }

    /** Gives the keyboard to the first control under the open line, if there is one. */
    private boolean goUnder(DayLineNode node) {
      return node.under().filter(OpenLine.class::isInstance).isPresent()
          && ((OpenLine) node.under().get()).focusFirst();
    }

    /** Selects one of the lines in sight, the nearest one to a place; a head if there is none. */
    private void goToLine(int wanted) {
      List<DayLineNode> all = inSight();
      if (all.isEmpty()) {
        if (!parts.isEmpty()) {
          goToHead(parts.getFirst());
        }
        return;
      }
      int index = all.get(Math.clamp(wanted, 0, all.size() - 1)).index();
      if (index != selected || head != null) {
        requests.select(index);
      }
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
      return switch (attribute) {
        case ITEM_COUNT -> items().size();
        case ITEM_AT_INDEX -> {
          List<Node> all = items();
          yield parameters[0] instanceof Integer index && index >= 0 && index < all.size()
              ? all.get(index)
              : null;
        }
        case FOCUS_ITEM -> current();
        case SELECTED_ITEMS ->
            FXCollections.<Node>observableArrayList(Stream.ofNullable(current()).toList());
        default -> super.queryAccessibleAttribute(attribute, parameters);
      };
    }
  }

  static TextFlow words(String text, String type) {
    Text words = new Text(text);
    words.getStyleClass().add(type);
    TextFlow flow = new TextFlow(words);
    flow.setMinWidth(0);
    return flow;
  }

  /** What is of another calendar: it is read, and a click shows what there is to know of it. */
  abstract static sealed class SystemNode extends StackPane {
    private final Runnable act;

    /**
     * @param show is given this node
     */
    SystemNode(String role, String description, Consumer<Node> show) {
      setAccessibleRole(AccessibleRole.BUTTON);
      setAccessibleRoleDescription(role);
      setAccessibleText(description);
      act = () -> show.accept(this);
      setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY) {
          act.run();
        }
      });
    }

    /** Shows what there is to know of it. */
    void act() {
      act.run();
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
      if (action == AccessibleAction.FIRE) {
        act.run();
      } else {
        super.executeAccessibleAction(action, parameters);
      }
    }
  }

  /** An event of the calendar of the system, on the surface that such events have everywhere. */
  static final class EventNode extends SystemNode {
    EventNode(EventLine line, Messages messages, BiConsumer<EventRow, Node> show) {
      super(
          messages.text("calendar.item.event"),
          line.row().description(),
          place -> show.accept(line.row(), place));
      EventRow row = line.row();
      getStyleClass().addAll("event-line", "day-event");
      row.tint().apply(this);
      Region surface = new Region();
      surface.getStyleClass().add("event-surface");
      Label time = new Label(row.time());
      time.getStyleClass().add("event-time");
      time.setMinWidth(USE_PREF_SIZE);
      HBox texts = new HBox(time, words(row.title(), "day-event-title"));
      HBox.setHgrow(texts.getChildren().getLast(), Priority.ALWAYS);
      texts.getStyleClass().add("day-event-texts");
      getChildren().addAll(surface, texts);
    }
  }

  /**
   * A reminder of the system, with its circle, which is no box. Since when it is late and the name
   * of its list are under its title, where the line of an entry says its place.
   */
  static final class ReminderNode extends SystemNode {
    private static final PseudoClass DONE = PseudoClass.getPseudoClass("done");

    ReminderNode(ReminderLine line, Messages messages, BiConsumer<ReminderRow, Node> show) {
      super(
          messages.text("calendar.item.reminder"),
          line.row().description(),
          place -> show.accept(line.row(), place));
      ReminderRow row = line.row();
      getStyleClass().addAll("system-reminder-line", "day-event", "day-reminder");
      pseudoClassStateChanged(DONE, row.reminder().done());
      row.tint().apply(this);
      Region surface = new Region();
      surface.getStyleClass().add("system-reminder-surface");
      ReminderMark mark = new ReminderMark();
      mark.show(row.reminder());
      StackPane place = new StackPane(mark);
      place.getStyleClass().add("day-reminder-mark");
      place.setMinWidth(USE_PREF_SIZE);
      HBox texts = new HBox(place);
      if (!row.time().isEmpty()) {
        Label time = new Label(row.time());
        time.getStyleClass().add("system-reminder-time");
        time.setMinWidth(USE_PREF_SIZE);
        texts.getChildren().add(time);
      }
      HBox under = new HBox();
      under.getStyleClass().add("day-reminder-under");
      if (!row.lateness().isEmpty()) {
        Label lateness = new Label(row.lateness());
        lateness.getStyleClass().add("system-reminder-lateness");
        lateness.setMinWidth(USE_PREF_SIZE);
        under.getChildren().add(lateness);
      }
      CalendarLabels calendar = new CalendarLabels("system-reminder-calendar");
      calendar.show(row.calendar(), row.calendars());
      under.getChildren().addAll(calendar.name(), calendar.more());
      VBox words = new VBox(words(row.title(), "day-event-title"), under);
      words.setMinWidth(0);
      HBox.setHgrow(words, Priority.ALWAYS);
      texts.getChildren().add(words);
      texts.getStyleClass().add("day-event-texts");
      getChildren().addAll(surface, texts);
    }
  }
}
