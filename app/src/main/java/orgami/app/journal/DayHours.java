package orgami.app.journal;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import orgami.app.calendar.CalendarChanges;
import orgami.app.calendar.ComingEntries;
import orgami.app.calendar.EntryColors;
import orgami.app.calendar.GridCursor;
import orgami.app.calendar.SystemEventItems;
import orgami.app.calendar.TimeGridModel;
import orgami.app.calendar.TimeGridRequest;
import orgami.app.calendar.TimeGridView;
import orgami.app.i18n.Messages;
import orgami.app.journal.JournalDay.EntryLine;
import orgami.app.journal.JournalDay.Group;
import orgami.app.model.AgendaList;
import orgami.app.model.EntryMatches;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.platform.SystemEvent;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.app.write.TimeBlock;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.When;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.view.AgendaItem;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The part Schedule of a day as hours: the time grid of the calendar for that day alone, with the
 * entries that the part lists. What has no time stays in the other parts. It is made in the
 * background, a moment after the lines, and only while it is wanted.
 */
public final class DayHours extends StackPane {
  private static final Log LOG = Log.of(DayHours.class);

  // In units of the size of the text.
  private static final double LEAST = 10;
  private static final double MOST = 44;

  /**
   * The part of the height of the lines that it takes, so that other lines can be dragged to it.
   */
  private static final double SHARE = 0.62;

  /** What the grid asks of the page. */
  interface Owner {
    /** The line of Schedule that is selected. */
    Optional<EntryLine> selected();

    void select(EntryLine line);

    /** The user is on no entry of the hours any more. */
    void leave();

    void open(EntryInfo entry);

    void showMenu(EntryInfo entry, Node place);

    void showEvent(SystemEvent event, Node place);
  }

  /** What the grid is made of. */
  private record Asked(JournalDay day, SessionState state, List<SystemEvent> events) {
    @Override
    public String toString() {
      return "Asked[" + day.day() + "]";
    }
  }

  private record Answer(TimeGridModel model, EntryMatches matches) {}

  private final BooleanProperty on = new SimpleBooleanProperty(this, "on");
  private final Messages messages;
  private final Background.Slot slot;
  private final Owner owner;
  private final TimeGridView grid;

  /** For the size of the text. */
  private final Text unit = new Text(" ");

  /** What is wanted; null for nothing. */
  private Asked asked;

  /** What is in the grid; null for nothing. */
  private Asked shown;

  private boolean busy;
  private boolean failed;

  /** Whether the cursor of the grid follows the page, and not the user. */
  private boolean following;

  /** The height that the lines have in sight. */
  private double room;

  DayHours(Background background, Messages messages, Supplier<LocalDateTime> clock, Owner owner) {
    this.messages = messages;
    this.slot = background.slot();
    this.owner = owner;
    this.grid = grid(messages, clock);
    getStyleClass().add("day-hours");
    setMinWidth(0);
    unit.setVisible(false);
    unit.setManaged(false);
    getChildren().addAll(grid, unit);
    grid.setVisible(false);
    grid.setHandler(this::handle);
    grid.selectionProperty().subscribe(this::moved);
    // The lines around it take the keyboard when they are pressed.
    addEventHandler(MouseEvent.MOUSE_PRESSED, MouseEvent::consume);
    on.subscribe(value -> {
      if (!value) {
        forget();
      }
    });
  }

  /** Makes a time grid as the Journal has it. */
  public static TimeGridView grid(Messages messages, Supplier<LocalDateTime> clock) {
    TimeGridView grid = new TimeGridView(messages, clock);
    grid.amongLinesProperty().set(true);
    return grid;
  }

  // --- For the window --------------------------------------------------------

  /** Whether Schedule is shown as hours, and not as a list. */
  public BooleanProperty onProperty() {
    return on;
  }

  public TimeGridView grid() {
    return grid;
  }

  public void setDateChanges(CalendarChanges changes) {
    grid.setDateChanges(changes);
  }

  /** Sets what is told of the date of a new entry that the user asks for at an empty place. */
  public void setOnCreate(Consumer<When> action) {
    grid.setOnCreate(action);
  }

  /**
   * Shows where rows would be if the user let go of them now.
   *
   * @param rows at least one
   * @param fine whether to take the finer steps
   */
  void bring(List<EntryRow> rows, double sceneX, double sceneY, boolean fine) {
    if (isShown()) {
      Point2D at = grid.sceneToLocal(sceneX, sceneY);
      grid.bring(ComingEntries.of(rows, shown.state().preferences()), at.getX(), at.getY(), fine);
    }
  }

  /** Returns the place where the rows are now, and forgets them. */
  public Optional<TimeBlock> takeIn() {
    return grid.takeIn();
  }

  /** Forgets the rows, which are not over the hours any more. */
  public void sendAway() {
    grid.sendAway();
  }

  // --- For the page ----------------------------------------------------------

  /**
   * Shows the hours of a day whose lines are in sight.
   *
   * @param events those of the calendar of the system on the day
   */
  void show(JournalDay day, SessionState state, List<SystemEvent> events) {
    if (!on.get()) {
      return;
    }
    Asked wanted = new Asked(day, state, events);
    if (wanted.equals(asked)) {
      return;
    }
    asked = wanted;
    // Those of another day are not left there.
    grid.setVisible(shown != null && shown.day().day().equals(day.day()));
    busy = true;
    AgendaList before = grid.modelProperty().get().rows();
    slot.submit(
        () ->
            new Answer(
                model(wanted, messages),
                EntryMatches.between(before, state.content().listedFiles())),
        answer -> {
          busy = false;
          failed = false;
          shown = wanted;
          following = true;
          grid.show(answer.model(), answer.matches());
          following = false;
          grid.setVisible(true);
          select();
        },
        failure -> {
          busy = false;
          failed = true;
          shown = null;
          grid.setVisible(false);
          // The message of an exception may hold a text of a file.
          LOG.error("The hours of a day could not be made: {0}", LogValue.type(failure));
        });
  }

  /** Makes the hours of a day with the entries that its part Schedule has. */
  static TimeGridModel model(
      JournalDay day, SessionState state, List<SystemEvent> events, Messages messages) {
    List<AgendaItem> listed =
        lines(day).stream().flatMap(line -> line.line().item().stream()).toList();
    TimeGridModel all =
        TimeGridRequest.of(day.day(), 1, Filter.NONE, state)
            .withClosed(true)
            .evaluate(messages, EntryColors.of(state.preferences()));
    return new SystemEventItems(events, messages, state.preferences().calendar().entries())
        .in(all.only(reason -> listed.stream().anyMatch(item -> isSame(item, reason))));
  }

  private static TimeGridModel model(Asked asked, Messages messages) {
    return model(asked.day(), asked.state(), asked.events(), messages);
  }

  /** A night is one block from its first day on, while each day has a line of its own for it. */
  private static boolean isSame(AgendaItem one, AgendaItem other) {
    return one.entry() == other.entry() && one.span().equals(other.span());
  }

  private static List<EntryLine> lines(JournalDay day) {
    return day.part(NamedPart.SCHEDULE).map(Group::entries).orElse(List.of());
  }

  /** Shows nothing until there is another day. */
  void clear() {
    sendAway();
    forget();
  }

  private void forget() {
    slot.cancel();
    asked = null;
    busy = false;
    failed = false;
    grid.setVisible(false);
  }

  private boolean isShown() {
    return on.get() && shown != null && grid.isVisible() && getScene() != null;
  }

  boolean isReady() {
    return !busy;
  }

  boolean hasFailed() {
    return failed;
  }

  /** Has the entry of the selected line selected here too, or none. */
  void select() {
    if (!isShown()) {
      return;
    }
    Optional<AgendaItem> wanted = owner.selected().flatMap(line -> line.line().item());
    Optional<AgendaItem> now = reason(grid.selectionProperty().get());
    if (wanted.isPresent()
        ? now.filter(item -> isSame(item, wanted.get())).isPresent()
        : now.isEmpty()) {
      return;
    }
    following = true;
    if (wanted.isEmpty() || !grid.selectReason(item -> isSame(item, wanted.get()))) {
      grid.goTo(shown.day().day());
    }
    following = false;
  }

  /** The entry that the user is on, and not an event. */
  private static Optional<AgendaItem> reason(GridCursor cursor) {
    return cursor.row().isPresent() ? cursor.reason() : Optional.empty();
  }

  private void moved(GridCursor cursor) {
    if (following || !isShown()) {
      return;
    }
    Optional<AgendaItem> reason = reason(cursor);
    if (reason.isEmpty()) {
      if (owner.selected().isPresent()) {
        owner.leave();
      }
      return;
    }
    Predicate<EntryLine> same =
        line -> line.line().item().filter(item -> isSame(item, reason.get())).isPresent();
    lines(shown.day()).stream().filter(same).findFirst().ifPresent(owner::select);
    if (owner.selected().filter(same).isEmpty()) {
      // The text beside it was not left, or not yet.
      Platform.runLater(this::select);
    }
  }

  private void handle(RowIntent intent) {
    switch (intent) {
      case RowIntent.Open(EntryRow row) -> owner.open(row.entry());
      case RowIntent.ShowMenu(EntryRow row) -> owner.showMenu(row.entry(), selectedNode());
      case RowIntent.ShowEvent(SystemEvent event) -> owner.showEvent(event, selectedNode());
      default -> {}
    }
  }

  /** What is in sight of the selected entry or event, else the grid. */
  Node selectedNode() {
    GridCursor cursor = grid.selectionProperty().get();
    return !cursor.more()
            && cursor.item().isPresent()
            && grid.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM) instanceof Node chip
        ? chip
        : grid;
  }

  /** Gives the hours the keyboard, on the first entry if there was none. */
  void enter() {
    grid.requestFocus();
    if (isShown() && grid.selectionProperty().get().item().isEmpty()) {
      grid.selectReason(_ -> true);
    }
  }

  void tick() {
    grid.updateNow();
  }

  // --- Layout ----------------------------------------------------------------

  /** Tells how high the lines in sight are. */
  void setRoom(double height) {
    if (room != height) {
      room = height;
      requestLayout();
    }
  }

  @Override
  protected double computePrefHeight(double width) {
    double em = unit.getFont().getSize();
    return Math.round(Math.clamp(room * SHARE, LEAST * em, MOST * em));
  }

  @Override
  protected double computeMinHeight(double width) {
    return computePrefHeight(width);
  }
}
