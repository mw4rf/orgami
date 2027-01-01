package orgami.app.views;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import orgami.app.calendar.CalendarChanges;
import orgami.app.calendar.ComingEntries;
import orgami.app.calendar.EntryColors;
import orgami.app.calendar.GridCursor;
import orgami.app.calendar.GridItem;
import orgami.app.calendar.HoursView;
import orgami.app.calendar.MonthGridModel;
import orgami.app.calendar.MonthGridRequest;
import orgami.app.calendar.MonthGridView;
import orgami.app.calendar.Period;
import orgami.app.calendar.Period.Kind;
import orgami.app.calendar.SystemEventItems;
import orgami.app.calendar.SystemReminderItems;
import orgami.app.calendar.TimeGridModel;
import orgami.app.calendar.TimeGridRequest;
import orgami.app.calendar.TimeGridView;
import orgami.app.calendar.TimelineModel;
import orgami.app.calendar.TimelinePeriod;
import orgami.app.calendar.TimelineRequest;
import orgami.app.calendar.TimelineView;
import orgami.app.calendar.WeekLineView;
import orgami.app.calendar.YearRequest;
import orgami.app.calendar.YearView;
import orgami.app.controls.MessagePane;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.DayReminders;
import orgami.app.model.EntryMatches;
import orgami.app.model.EventSource;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.app.write.TimeBlock;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.When;
import orgami.engine.preferences.CalendarEntries;
import orgami.engine.preferences.CalendarPreferences;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The calendar of the window: some days, a month, a year or a list by day, around one date that all
 * of them share. What is in sight stays until what was asked for is ready, which is computed in the
 * background. Used on the JavaFX Application Thread.
 */
public final class CalendarPage {
  private static final Log LOG = Log.of(CalendarPage.class);

  /** Whether what is in sight is what was asked for. */
  public enum Status {
    LOADING,
    READY,
    FAILED
  }

  /** A model with what it takes to go to it from the one shown so far. */
  private record Answer<T>(T model, EntryMatches matches) {}

  private final Messages messages;
  private final Background.Slot slot;
  private final StackPane pane = new StackPane();
  private final TimeGridView grid;

  /** In the place of the grid for a week, where the window wants it. */
  private final WeekLineView lines;

  private final MonthGridView month;
  private final YearView year;
  private final TimelineView timeline;
  private final ReadOnlyObjectWrapper<Status> status =
      new ReadOnlyObjectWrapper<>(this, "status", Status.LOADING);
  private Runnable onSelection = () -> {};
  private Runnable onDate = () -> {};
  private Runnable onPeriod = () -> {};

  /** The day that the user is on. A month shows days of others, on which the user may be. */
  private LocalDate date;

  /** How many days the view of some days has. */
  private int daysCount = CalendarPreferences.DEFAULTS.daysCount();

  private Period period;

  /** What the views show, for the days that the list asks for by itself. */
  private Filter filter = Filter.NONE;

  private SessionState state;
  private boolean closed;

  /** Whether a week is shown by lines. */
  private boolean byLines;

  private EventSource events = EventSource.NONE;
  private DayReminders.Rule reminderRule = DayReminders.Rule.DEFAULT;

  /** Whether the user has asked for the date, to which the view is still to go. */
  private boolean going = true;

  /** Whether a view is given a model: what it then says of its cursor is no wish of the user. */
  private boolean taking;

  /** Whether the keyboard goes to the view that comes. */
  private boolean focus;

  /**
   * @param clock gives the local time of the line of now
   * @param handler receives the intents that concern entries
   */
  public CalendarPage(
      Background background,
      Messages messages,
      LocalDate today,
      Supplier<LocalDateTime> clock,
      CalendarChanges changes,
      RowIntent.Handler handler) {
    this.messages = messages;
    this.slot = background.slot();
    this.date = today;
    this.period = new Period(Kind.DAY, today, daysCount);
    this.grid = new TimeGridView(messages, clock);
    this.lines = new WeekLineView(messages, clock);
    this.month = new MonthGridView(messages);
    this.year = new YearView(messages);
    this.timeline = new TimelineView(messages);
    pane.getStyleClass().add("calendar-page");
    for (HoursView hours : List.of(grid, lines)) {
      hours.setDateChanges(changes);
      hours.setHandler(handler);
      hours.selectionProperty().subscribe(cursor -> moved(cursor.day()));
    }
    month.setDateChanges(changes);
    month.setHandler(handler);
    timeline.setHandler(handler);
    month.selectionProperty().subscribe(cursor -> moved(cursor.day()));
    timeline.selectionProperty().subscribe(cursor -> moved(cursor.day()));
    year.dayProperty().subscribe(this::moved);
    timeline.setOnDaysWanted(this::showList);
    month.setOnOtherMonth(this::leave);
    year.setOnOtherYear(this::leave);
  }

  public Region node() {
    return pane;
  }

  // --- Entries of a list -----------------------------------------------------

  /**
   * Shows where entries of a list would be if the user let go of them now: at a time of the hours,
   * or on a day alone. The year and the list have no such place.
   *
   * @param rows at least one
   * @param fine whether to take the finer steps
   */
  public void bring(List<EntryRow> rows, double sceneX, double sceneY, boolean fine) {
    if (state == null) {
      return;
    }
    ComingEntries entries = ComingEntries.of(rows, state.preferences());
    Optional<HoursView> hours = hoursInSight();
    if (hours.isPresent()) {
      Point2D at = node(hours.get()).sceneToLocal(sceneX, sceneY);
      hours.get().bring(entries, at.getX(), at.getY(), fine);
    } else if (inSight(month)) {
      Point2D at = month.sceneToLocal(sceneX, sceneY);
      month.bring(entries, at.getX(), at.getY());
    }
  }

  /** Returns the place where the entries of a list are now, and forgets them. */
  public Optional<TimeBlock> takeIn() {
    return hoursInSight()
        .map(HoursView::takeIn)
        .orElseGet(() -> inSight(month) ? month.takeIn() : Optional.empty());
  }

  /** Forgets the entries of a list, which are not over the calendar any more. */
  public void sendAway() {
    grid.sendAway();
    lines.sendAway();
    month.sendAway();
  }

  /** Tells the user, in the calendar, why entries cannot come; an empty text tells no more. */
  public void refuse(String why) {
    grid.refuse(why);
    lines.refuse(why);
    month.refuse(why);
  }

  public TimeGridView grid() {
    return grid;
  }

  /** The week by lines; see {@link #setByLines}. */
  public WeekLineView lines() {
    return lines;
  }

  /** Has a week by lines, or else its days side by side. {@link #show} is expected next. */
  public void setByLines(boolean value) {
    if (byLines != value) {
      byLines = value;
      // The view that comes is on another day, or on none.
      going |= period.kind() == Kind.WEEK;
    }
  }

  /** The days with their hours that the period is shown in; nothing for the other kinds. */
  public Optional<HoursView> hours() {
    return switch (period.kind()) {
      case DAY, THREE_DAYS -> Optional.of(grid);
      case WEEK -> Optional.of(byLines ? lines : grid);
      case MONTH, YEAR, LIST -> Optional.empty();
    };
  }

  private Optional<HoursView> hoursInSight() {
    return Stream.<HoursView>of(grid, lines).filter(view -> inSight(node(view))).findFirst();
  }

  private static Node node(HoursView view) {
    return switch (view) {
      case TimeGridView side -> side;
      case WeekLineView line -> line;
    };
  }

  public MonthGridView month() {
    return month;
  }

  public YearView year() {
    return year;
  }

  public TimelineView timeline() {
    return timeline;
  }

  public ReadOnlyObjectProperty<Status> statusProperty() {
    return status.getReadOnlyProperty();
  }

  /** Sets what is told when other entries are selected. */
  public void setOnSelection(Runnable action) {
    onSelection = action;
  }

  /** Sets what is told when the user goes to another day of what is in sight. */
  public void setOnDate(Runnable action) {
    onDate = action;
  }

  /** Sets what is told when the user goes out of the period: {@link #show} is expected. */
  public void setOnPeriod(Runnable action) {
    onPeriod = action;
  }

  /** Sets what is told when the user asks to open a day of the year. */
  public void setOnDay(Consumer<LocalDate> action) {
    year.setOnDay(action);
  }

  /** Sets what is told of the date of a new entry that the user asks for at an empty place. */
  public void setOnCreate(Consumer<When> action) {
    grid.setOnCreate(action);
    lines.setOnCreate(action);
    month.setOnCreate(action);
  }

  // --- Where the user is -----------------------------------------------------

  public Kind kind() {
    return period.kind();
  }

  public LocalDate date() {
    return date;
  }

  /** The first day of the period: of the month, without the days around it. */
  public LocalDate first() {
    return period.first();
  }

  public String title(LocalDate today) {
    return period.title(messages, today);
  }

  /** Returns shorter forms of the title, the longest first. */
  public List<String> shorterTitles(LocalDate today) {
    return period.shorterTitles(messages, today);
  }

  /** Goes to a day. {@link #show} is expected next. */
  public void go(Kind kind, LocalDate day) {
    if (period.kind() != kind || !period.contains(day)) {
      // The first day of a week is found when it is shown, with the preferences.
      period = Period.of(kind, day, day.getDayOfWeek(), daysCount);
    }
    date = day;
    going = true;
  }

  /** Goes to the period before or after. {@link #show} is expected next. */
  public void step(int periods) {
    Period next = period.plus(periods);
    date = next.like(date, period);
    period = next;
    going = true;
  }

  /** The user has gone to a day that the view does not have. */
  private void leave(LocalDate day) {
    go(period.kind(), day);
    onPeriod.run();
  }

  private void moved(Optional<LocalDate> day) {
    if (taking) {
      return;
    }
    if (!going) {
      take(day);
    }
    onSelection.run();
  }

  private void take(Optional<LocalDate> day) {
    if (day.isPresent() && !day.get().equals(date)) {
      date = day.get();
      if (period.kind() == Kind.LIST) {
        // The list goes on without an end, and its period with the user.
        period = new Period(Kind.LIST, date, daysCount);
      }
      onDate.run();
    }
  }

  /** The entry that the user is on, if there is one. */
  public List<EntryRow> selectedRows() {
    return cursor().flatMap(GridCursor::row).stream().toList();
  }

  /** The time of the entry that the user is on, as its chip says it; empty without a time. */
  public String selectedTime() {
    return cursor()
        .filter(at -> at.row().isPresent())
        .flatMap(GridCursor::item)
        .map(GridItem::time)
        .orElse("");
  }

  private Optional<GridCursor> cursor() {
    return hoursInSight()
        .map(view -> view.selectionProperty().get())
        .or(() ->
            inSight(month)
                ? Optional.of(month.selectionProperty().get())
                : inSight(timeline)
                    ? Optional.of(timeline.selectionProperty().get())
                    : Optional.empty());
  }

  /**
   * Returns what is in sight of the selected entry or event, else the calendar: a popover goes
   * there.
   */
  public Node selectedNode() {
    Node view =
        inSight(month)
            ? month
            : inSight(timeline) ? timeline : hoursInSight().map(CalendarPage::node).orElse(grid);
    boolean selected = cursor().filter(at -> !at.more() && at.item().isPresent()).isPresent();
    return !selected
            || !(view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM) instanceof Node chip)
        ? view
        : chip;
  }

  private boolean inSight(Node view) {
    return pane.getChildren().contains(view);
  }

  /** Gives the keyboard to the calendar, now or as soon as it is there. */
  public void requestFocus() {
    if (status.get() == Status.READY) {
      pane.getChildren().getFirst().requestFocus();
    } else {
      focus = true;
    }
  }

  // --- What is shown ---------------------------------------------------------

  /**
   * Shows the period for what a session has open.
   *
   * @param closed whether the days have the entries closed on them too
   */
  public void show(Filter filter, SessionState state, boolean closed) {
    this.filter = filter;
    this.state = state;
    this.closed = closed;
    take(state.preferences().calendar());
    if (period.kind() == Kind.WEEK) {
      period = Period.of(Kind.WEEK, date, weekStart(state), daysCount);
    }
    Period wanted = period;
    EntryColors colors = EntryColors.of(state.preferences());
    status.set(Status.LOADING);
    if (pane.getChildren().isEmpty()) {
      put(new MessagePane(messages.text("list.loading"), ""));
    }
    List<FileOutline> files = state.content().listedFiles();
    switch (wanted.kind()) {
      case DAY, THREE_DAYS, WEEK -> {
        HoursView hours = hours().orElseThrow();
        AgendaList before = hours.modelProperty().get().rows();
        int days = (int) (wanted.last().toEpochDay() - wanted.first().toEpochDay()) + 1;
        TimeGridRequest request =
            TimeGridRequest.of(wanted.first(), days, filter, state)
                .withClosed(closed)
                .without(
                    wanted.kind() == Kind.WEEK
                        ? state.preferences().calendar().hiddenInWeek()
                        : Set.of());
        Others others = others(wanted.first(), wanted.last());
        submit(
            () ->
                new Answer<>(
                    others.in(request.evaluate(messages, colors)),
                    EntryMatches.between(before, files)),
            answer -> {
              hours.show(answer.model(), answer.matches());
              hoursInSight().filter(from -> from != hours).ifPresent(from -> follow(from, hours));
              settle(
                  node(hours),
                  () -> hours.selectionProperty().get().day(),
                  () -> hours.goTo(date),
                  hours::leave);
            });
      }
      case MONTH -> {
        AgendaList before = month.modelProperty().get().rows();
        MonthGridRequest request =
            MonthGridRequest.of(YearMonth.from(wanted.first()), filter, state).withClosed(closed);
        // Its six weeks have days of other months too.
        Others others =
            others(wanted.first().minusWeeks(1), wanted.first().plusWeeks(MonthGridModel.WEEKS));
        submit(
            () ->
                new Answer<>(
                    others.in(request.evaluate(messages, colors)),
                    EntryMatches.between(before, files)),
            answer -> {
              month.show(answer.model(), answer.matches());
              settle(
                  month,
                  () -> month.selectionProperty().get().day(),
                  () -> month.goTo(date),
                  month::leave);
            });
      }
      case YEAR -> {
        YearRequest request =
            YearRequest.of(Year.from(wanted.first()), filter, state).withClosed(closed);
        submit(
            request::evaluate,
            model -> {
              year.show(model);
              settle(year, year.dayProperty()::get, () -> year.goTo(date), () -> {});
            });
      }
      case LIST -> {
        // Before the first days, and for a date far away, the list says itself what it wants.
        Optional<TimelinePeriod> days =
            timeline.wanted().filter(asked -> !going || asked.contains(date));
        if (days.isPresent()) {
          showList(days.get());
        } else {
          timeline.goTo(date);
        }
      }
    }
  }

  private void take(CalendarPreferences preferences) {
    if (daysCount != preferences.daysCount()) {
      daysCount = preferences.daysCount();
      if (period.kind() == Kind.THREE_DAYS) {
        // The day of the user may be one that is not there any more.
        Period next = new Period(Kind.THREE_DAYS, period.first(), daysCount);
        period = next.contains(date) ? next : new Period(Kind.THREE_DAYS, date, daysCount);
      }
    }
    timeline.setDaysAtATime(preferences.list().days());
  }

  private static DayOfWeek weekStart(SessionState state) {
    return switch (state.preferences().calendar().week().startsOn()) {
      case WEEK_START -> state.preferences().agenda().weekStart();
      case TODAY -> state.today().getDayOfWeek();
    };
  }

  /** Sets where the events and the reminders of the system come from. */
  public void setEvents(EventSource value) {
    events = value;
  }

  /** Sets which reminders of the system a day shows, for the next {@link #show}. */
  public void setReminderRule(DayReminders.Rule value) {
    reminderRule = value;
  }

  /**
   * The events or the reminders have changed. The year, which counts entries only, stays as it is.
   */
  public void showEvents() {
    if (state != null && period.kind() != Kind.YEAR) {
      show(filter, state, closed);
    }
  }

  /** What is not in the files of the user, known before the work in the background. */
  private record Others(SystemEventItems events, SystemReminderItems reminders) {
    TimeGridModel in(TimeGridModel model) {
      return reminders.in(events.in(model));
    }

    MonthGridModel in(MonthGridModel model) {
      return reminders.in(events.in(model));
    }

    TimelineModel in(TimelineModel model) {
      return reminders.in(events.in(model));
    }
  }

  private Others others(LocalDate first, LocalDate last) {
    CalendarEntries look = state.preferences().calendar().entries();
    return new Others(
        new SystemEventItems(events.between(first, last), messages, look),
        new SystemReminderItems(events, first, last, state.today(), reminderRule, messages, look));
  }

  /** Shows the days that the list wants: the first ones, or more while the user goes on. */
  private void showList(TimelinePeriod days) {
    if (period.kind() != Kind.LIST) {
      // The list is about to go. It wants the same days when it comes back.
      return;
    }
    AgendaList before = timeline.modelProperty().get().rows();
    List<FileOutline> files = state.content().listedFiles();
    EntryColors colors = EntryColors.of(state.preferences());
    TimelineRequest request = TimelineRequest.of(days, filter, state).withClosed(closed);
    Others others = others(days.first(), days.last());
    status.set(Status.LOADING);
    submit(
        () ->
            new Answer<>(
                others.in(request.evaluate(messages, colors)), EntryMatches.between(before, files)),
        answer -> {
          Optional<LocalDate> day = timeline.selectionProperty().get().day();
          timeline.show(answer.model(), answer.matches());
          // Coming back on the same day, the user finds the entry; the day itself, when on the
          // list.
          if (going && (inSight(timeline) || !day.equals(Optional.of(date)))) {
            timeline.goTo(date);
          } else if (!going && !timeline.selectionProperty().get().day().equals(day)) {
            take(timeline.selectionProperty().get().day());
          }
          put(timeline);
        });
  }

  /** Another view of the hours takes the place of one: the user stays on the same entry. */
  private void follow(HoursView from, HoursView to) {
    Optional<EntryRow> row = from.selectionProperty().get().row();
    if (row.isEmpty()
        || !to.select(one -> one.entry() == row.get().entry())
        || !to.selectionProperty().get().day().equals(Optional.of(date))) {
      to.goTo(date);
    }
  }

  /**
   * Goes to the date if the user has asked for it, and else stays where the view is.
   *
   * @param leave has the view on no day, if it leaves out the date: the date stays that of the user
   */
  private void settle(
      Node view, Supplier<Optional<LocalDate>> day, Runnable goToDate, Runnable leave) {
    if (going && !day.get().equals(Optional.of(date))) {
      goToDate.run();
      if (!day.get().equals(Optional.of(date))) {
        leave.run();
      }
    }
    put(view);
    if (!going) {
      take(day.get());
    }
  }

  private <T> void submit(Callable<T> work, Consumer<T> show) {
    slot.submit(
        work,
        result -> {
          taking = true;
          try {
            show.accept(result);
          } finally {
            taking = false;
          }
          going = false;
          status.set(Status.READY);
          if (focus) {
            requestFocus();
          }
          focus = false;
          onSelection.run();
        },
        failure -> {
          // The message of an exception may contain a text of a file.
          LOG.error("The calendar could not be made: {0}", LogValue.type(failure));
          status.set(Status.FAILED);
          put(
              new MessagePane(
                  messages.text("list.failed.title"), messages.text("list.failed.text")));
          onSelection.run();
        });
  }

  /** A view that is there already keeps the keyboard; one that comes takes it over. */
  private void put(Node view) {
    if (inSight(view)) {
      return;
    }
    sendAway();
    focus |= pane.getChildren().stream().anyMatch(Node::isFocused);
    pane.getChildren().setAll(view);
  }

  /** Drops what is on its way. What is in sight stays. */
  public void cancel() {
    slot.cancel();
  }
}
