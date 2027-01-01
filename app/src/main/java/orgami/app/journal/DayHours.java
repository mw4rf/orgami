package orgami.app.journal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
import orgami.app.calendar.SystemReminderItems;
import orgami.app.calendar.TimeGridModel;
import orgami.app.calendar.TimeGridRequest;
import orgami.app.calendar.TimeGridView;
import orgami.app.i18n.Messages;
import orgami.app.journal.JournalDay.EntryLine;
import orgami.app.journal.JournalDay.EventLine;
import orgami.app.journal.JournalDay.Group;
import orgami.app.journal.JournalDay.Line;
import orgami.app.journal.JournalDay.ReminderLine;
import orgami.app.model.AgendaList;
import orgami.app.model.DayReminders;
import orgami.app.model.EntryMatches;
import orgami.app.model.EventSource;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.app.write.TimeBlock;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.When;
import orgami.engine.preferences.CalendarEntries;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.view.AgendaItem;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The part Schedule of a day as hours: the time grid of the calendar for that day alone, with the
 * entries that the part lists. What has no time stays in the other parts, and what the calendar
 * does not draw stays in lines under it. It is made in the background, only while it is wanted, and
 * comes into sight together with the lines.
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

  /** The day has chosen those it shows: here they are all drawn, and no other is looked for. */
  private static final DayReminders.Rule TIMED = new DayReminders.Rule(true, 0);

  /** What the grid asks of the page. */
  interface Owner {
    /** The line that is selected, if it stands in the hours. */
    Optional<EntryLine> selected();

    void select(EntryLine line);

    /** The user is on no entry of the hours any more. */
    void leave();

    void open(EntryInfo entry);

    void showMenu(EntryInfo entry, Node place);

    void showEvent(SystemEvent event, Node place);

    void showReminder(SystemReminder reminder, Node place);
  }

  /** What the grid is made of. */
  private record Asked(
      JournalDay day,
      SessionState state,
      List<SystemEvent> events,
      List<SystemReminder> reminders) {
    @Override
    public String toString() {
      return "Asked[" + day.day() + "]";
    }
  }

  /**
   * The hours of a day, ready to be shown.
   *
   * @param left the lines of Schedule that are not in them
   */
  private record Made(Asked asked, TimeGridModel model, Set<Line> left, EntryMatches matches) {
    @Override
    public String toString() {
      return "Made[" + asked + "]";
    }
  }

  private final BooleanProperty on = new SimpleBooleanProperty(this, "on");
  private final Messages messages;
  private final Background.Slot slot;
  private final Owner owner;
  private final TimeGridView grid;

  /** For the size of the text. */
  private final Text unit = new Text(" ");

  /** What was made last. */
  private Optional<Made> made = Optional.empty();

  /** What is in sight; nothing while Schedule is a list. */
  private Optional<Made> shown = Optional.empty();

  /** The lines that stay under the hours. */
  private Set<Line> left = Set.of();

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
    grid.setHandler(this::handle);
    grid.selectionProperty().subscribe(this::moved);
    // The lines around it take the keyboard when they are pressed.
    addEventHandler(MouseEvent.MOUSE_PRESSED, MouseEvent::consume);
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
      grid.bring(
          ComingEntries.of(rows, shown.orElseThrow().asked().state().preferences()),
          at.getX(),
          at.getY(),
          fine);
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
   * Makes the hours of a day before its lines are shown, so that both come together: {@link #put}
   * then shows them. Without hours, or if they are there already, it goes on at once.
   *
   * @param events those of the calendar of the system on the day
   * @param reminders those of the system that the day shows; only one with a time is in the hours
   * @param then what is done once they are made, or cannot be
   */
  void prepare(
      JournalDay day,
      SessionState state,
      List<SystemEvent> events,
      List<SystemReminder> reminders,
      Runnable then) {
    Asked wanted = new Asked(day, state, events, reminders);
    if (!on.get() || made.filter(one -> one.asked().equals(wanted)).isPresent()) {
      failed = false;
      then.run();
      return;
    }
    busy = true;
    AgendaList before = grid.modelProperty().get().rows();
    slot.submit(
        () -> make(wanted, before),
        found -> {
          busy = false;
          failed = false;
          made = Optional.of(found);
          then.run();
        },
        failure -> {
          busy = false;
          failed = true;
          // All stays in the list then.
          made = Optional.empty();
          // The message of an exception may hold a text of a file.
          LOG.error("The hours of a day could not be made: {0}", LogValue.type(failure));
          then.run();
        });
  }

  /**
   * Shows the hours that were made last, or none if they are not wanted.
   *
   * @return whether other lines than before stand in the hours, or none do any more
   */
  boolean put() {
    Optional<Made> wanted = on.get() ? made : Optional.empty();
    if (wanted.equals(shown)) {
      return false;
    }
    boolean was = isShown();
    Set<Line> before = left;
    shown = wanted;
    left = Set.of();
    if (wanted.isPresent()) {
      Made now = wanted.get();
      left = now.left();
      following = true;
      grid.show(now.model(), now.matches());
      following = false;
    }
    return was != isShown() || !before.equals(left);
  }

  private Made make(Asked wanted, AgendaList before) {
    TimeGridModel model =
        model(wanted.day(), wanted.state(), wanted.events(), wanted.reminders(), messages);
    return new Made(
        wanted,
        model,
        Set.copyOf(left(wanted.day(), model)),
        EntryMatches.between(before, wanted.state().content().listedFiles()));
  }

  /** Makes the hours of a day with the entries that its part Schedule has. */
  static TimeGridModel model(
      JournalDay day,
      SessionState state,
      List<SystemEvent> events,
      List<SystemReminder> reminders,
      Messages messages) {
    List<AgendaItem> listed =
        lines(day).stream().flatMap(line -> line.line().item().stream()).toList();
    TimeGridModel all =
        TimeGridRequest.of(day.day(), 1, Filter.NONE, state)
            .withClosed(true)
            .evaluate(messages, EntryColors.of(state.preferences()));
    CalendarEntries look = state.preferences().calendar().entries();
    TimeGridModel withEvents =
        new SystemEventItems(events, messages, look)
            .in(all.only(reason -> listed.stream().anyMatch(item -> isSame(item, reason))));
    return new SystemReminderItems(
            timed(reminders, day.day()), day.day(), day.day(), state.today(), TIMED, messages, look)
        .in(withEvents);
  }

  /** The others have no place among hours: they stay in their part, which has all of them. */
  private static EventSource timed(List<SystemReminder> reminders, LocalDate day) {
    List<SystemReminder> timed =
        reminders.stream()
            .filter(reminder -> reminder.isOn(day) && reminder.time().isPresent())
            .toList();
    return new EventSource() {
      @Override
      public List<SystemEvent> between(LocalDate first, LocalDate last) {
        return List.of();
      }

      @Override
      public List<SystemReminder> reminders(LocalDate first, LocalDate last) {
        return timed;
      }
    };
  }

  /**
   * Returns the lines of Schedule that the hours do not have, in their order: the calendar draws
   * neither the changes of state nor the clocks that the log mode lists.
   */
  static List<Line> left(JournalDay day, TimeGridModel model) {
    List<AgendaItem> drawn = model.reasons();
    List<SystemEvent> events = model.events();
    return day.part(NamedPart.SCHEDULE).stream()
        .flatMap(part -> part.lines().stream())
        .filter(line ->
            switch (line) {
              case EntryLine entry ->
                  entry.line().item().stream()
                      .noneMatch(item -> drawn.stream().anyMatch(one -> isSame(item, one)));
              case EventLine event -> !events.contains(event.row().event());
              // They are in a part of their own.
              case ReminderLine _ -> true;
            })
        .toList();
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
    cancel();
    made = Optional.empty();
    shown = Optional.empty();
    left = Set.of();
    failed = false;
  }

  /** Drops what is being made: the lines are made again. */
  void cancel() {
    slot.cancel();
    busy = false;
  }

  /** Whether the hours stand in the place of the lines. */
  boolean isShown() {
    return shown.isPresent();
  }

  /** Whether a line of Schedule stands in the hours, and not under them. */
  boolean has(Line line) {
    return isShown() && !left.contains(line);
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
      grid.goTo(shown.orElseThrow().asked().day().day());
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
    lines(shown.orElseThrow().asked().day()).stream()
        .filter(same)
        .findFirst()
        .ifPresent(owner::select);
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
      case RowIntent.ShowReminder(SystemReminder reminder) ->
          owner.showReminder(reminder, selectedNode());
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
