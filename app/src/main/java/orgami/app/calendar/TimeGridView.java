package orgami.app.calendar;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.value.ObservableValue;
import javafx.css.CssMetaData;
import javafx.css.Styleable;
import javafx.css.StyleableProperty;
import javafx.css.StyleablePropertyFactory;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Control;
import javafx.scene.control.Skin;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.EntryMatches;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.write.TimeBlock;
import orgami.engine.operations.When;
import orgami.engine.view.AgendaItem;

/**
 * One to seven days side by side (plan/UI.md §5): the hours, and above them a lane for whole days
 * and one for deadlines. It shows a {@link TimeGridModel}, remembers where the user is, and hands
 * what the user asks for to a {@link RowIntent.Handler}; it changes nothing by itself.
 *
 * <p>With {@link CalendarChanges}, an entry can be dragged to another time or day, and its start
 * and end apart; the date that puts it there changes when it is dropped, and it looks pending until
 * {@link #show} is given the days of the file as it is then.
 *
 * <p>With {@link #setOnCreate}, a drag on an empty place of the hours draws the range of a new
 * entry, a double click there gives its time, and one above the hours its day; Escape drops the
 * range.
 *
 * <p>Keys: Left and Right go from day to day, Up and Down through the entries of the day, Home and
 * End to its first and last one, with Command to the first and last day; Page Up and Down scroll;
 * Enter opens an entry, or the list of those behind a "+N"; {@code +} and {@code -} change the
 * height of the hours, {@code 0} restores it, with Command or without. With Alt held, the arrows
 * move the selected entry by a step or a day, and Shift with Up and Down its end; it is dropped
 * when Alt is released, and Escape puts it back. Shift with Up and Down draws the range of a new
 * entry; the arrows alone then move it, Enter gives it, and Escape drops it.
 *
 * <p>The heights come from the stylesheet: {@code -og-hour-height}, {@code -og-lane-height}.
 */
public final class TimeGridView extends Control implements HoursView {
  /** Limits of {@link #zoomProperty}. */
  public static final double MIN_ZOOM = 0.5;

  public static final double MAX_ZOOM = 4;

  static final double ZOOM_STEP = 1.25;

  private static final StyleablePropertyFactory<TimeGridView> FACTORY =
      new StyleablePropertyFactory<>(Control.getClassCssMetaData());

  private final Messages messages;
  private final Supplier<LocalDateTime> clock;
  private final ReadOnlyObjectWrapper<TimeGridModel> model =
      new ReadOnlyObjectWrapper<>(this, "model", TimeGridModel.EMPTY);
  private final ReadOnlyObjectWrapper<LocalDateTime> now;
  private final ReadOnlyObjectWrapper<GridCursor> cursor =
      new ReadOnlyObjectWrapper<>(this, "selection", GridCursor.NONE);
  private final DoubleProperty zoom =
      new SimpleDoubleProperty(this, "zoom", 1) {
        @Override
        public void set(double value) {
          super.set(Math.clamp(value, MIN_ZOOM, MAX_ZOOM));
        }
      };
  private final BooleanProperty dayNamedAbove =
      new SimpleBooleanProperty(this, "dayNamedAbove", false);
  private final BooleanProperty amongLines = new SimpleBooleanProperty(this, "amongLines", false);
  private final StyleableProperty<Number> hourHeight =
      FACTORY.createStyleableNumberProperty(
          this, "hourHeight", "-og-hour-height", view -> view.hourHeight, 56);
  private final StyleableProperty<Number> laneHeight =
      FACTORY.createStyleableNumberProperty(
          this, "laneHeight", "-og-lane-height", view -> view.laneHeight, 22);
  private final DateGestures gestures;
  private RowIntent.Handler handler = intent -> {};
  private Optional<Consumer<When>> onCreate = Optional.empty();
  private boolean following;

  /**
   * @param clock gives the local time of the "now" line; asked when the view is shown, then every
   *     minute
   */
  public TimeGridView(Messages messages, Supplier<LocalDateTime> clock) {
    this.messages = messages;
    this.clock = clock;
    this.gestures = new DateGestures(messages);
    this.now = new ReadOnlyObjectWrapper<>(this, "now", clock.get());
    getStyleClass().add("time-grid");
    setAccessibleRole(AccessibleRole.LIST_VIEW);
    setAccessibleHelp(messages.text("calendar.grid.help"));
    setFocusTraversable(true);
    describe();
    // Density and text size may change while the grid is shown.
    ((ObservableValue<?>) hourHeight).addListener((_, _, _) -> requestLayout());
    ((ObservableValue<?>) laneHeight).addListener((_, _, _) -> requestLayout());
  }

  /** Shows days that are ready, made from the same files as those they replace. */
  public void show(TimeGridModel value) {
    show(value, EntryMatches.SAME_FILES);
  }

  /**
   * Shows days that are ready. The hours in sight and the zoom stay, and so does the selected entry
   * if it is still there.
   *
   * @param matches says what the entries shown so far are in the new model
   */
  @Override
  public void show(TimeGridModel value, EntryMatches matches) {
    GridCursor moved =
        gestures
            .show(value, matches, cursor.get().item())
            .orElseGet(() -> moved(cursor.get(), value, matches));
    updateNow();
    model.set(value);
    follow(moved);
    describe();
  }

  /** The same day and entry, else the entry on another day, else the day alone. */
  static GridCursor moved(GridCursor before, TimeGridModel after, EntryMatches matches) {
    Optional<GridDay> sameDay =
        before
            .day()
            .flatMap(
                day -> after.days().stream().filter(shown -> shown.date().equals(day)).findFirst());
    Optional<GridCursor> found =
        before
            .item()
            .flatMap(item ->
                item.later(matches)
                    .flatMap(same ->
                        Stream.concat(sameDay.stream(), after.days().stream())
                            .flatMap(day -> find(day, same, item).stream())
                            .findFirst()));
    return found.or(() -> sameDay.map(day -> GridCursor.on(day.date()))).orElse(GridCursor.NONE);
  }

  /** Finds an item on a day, one that is there for the same reason if there are several. */
  static Optional<GridCursor> find(GridDay day, Predicate<GridItem> condition, GridItem like) {
    List<GridItem> found = day.items().filter(condition).toList();
    return found.stream()
        .filter(item -> like != null && item.hasKindOf(like))
        .findFirst()
        .or(() -> found.stream().findFirst())
        .map(item -> GridCursor.on(day.date(), item));
  }

  @Override
  public ReadOnlyObjectProperty<TimeGridModel> modelProperty() {
    return model.getReadOnlyProperty();
  }

  /** Where the user is. */
  @Override
  public ReadOnlyObjectProperty<GridCursor> selectionProperty() {
    return cursor.getReadOnlyProperty();
  }

  void moveTo(GridCursor value) {
    cursor.set(value);
  }

  /** Changes the cursor because what is shown has changed, and not because the user moves it. */
  void follow(GridCursor value) {
    following = true;
    cursor.set(value);
    following = false;
  }

  boolean isFollowing() {
    return following;
  }

  /** Selects the first entry that a condition accepts and brings it into view. */
  @Override
  public boolean select(Predicate<EntryRow> condition) {
    Optional<GridCursor> found =
        model.get().days().stream()
            .flatMap(day -> find(day, GridItem.of(condition), null).stream())
            .findFirst();
    found.ifPresent(cursor::set);
    return found.isPresent();
  }

  /** The same by the line of the agenda that an entry is there for. */
  public boolean selectReason(Predicate<AgendaItem> condition) {
    Optional<GridCursor> found =
        model.get().days().stream()
            .flatMap(day ->
                find(day, item -> item.event().isEmpty() && condition.test(item.reason()), null)
                    .stream())
            .findFirst();
    found.ifPresent(cursor::set);
    return found.isPresent();
  }

  /** Goes to a day, without an entry. Does nothing if it is not shown. */
  @Override
  public void goTo(LocalDate day) {
    if (model.get().days().stream().anyMatch(shown -> shown.date().equals(day))) {
      cursor.set(GridCursor.on(day));
    }
  }

  @Override
  public void leave() {
    cursor.set(GridCursor.NONE);
  }

  /**
   * Whether the owner has the name of a lone day over this view. The view then does not repeat it:
   * the place of what has no time stands for the day.
   */
  public BooleanProperty dayNamedAboveProperty() {
    return dayNamedAbove;
  }

  /**
   * Whether the view is a part of a page that has its day, and what has no time, in other parts. A
   * lone day then has neither a name nor a place for what has no time as long as there is nothing
   * in it. The hours open where there is something: on today with now in sight, on another day with
   * the first entry, and again on each other day. At their end the wheel is left to the page.
   */
  public BooleanProperty amongLinesProperty() {
    return amongLines;
  }

  /** How many times higher than usual the hours are, within the limits. */
  @Override
  public DoubleProperty zoomProperty() {
    return zoom;
  }

  @Override
  public void zoomIn() {
    zoom.set(zoom.get() * ZOOM_STEP);
  }

  @Override
  public void zoomOut() {
    zoom.set(zoom.get() / ZOOM_STEP);
  }

  @Override
  public void resetZoom() {
    zoom.set(1);
  }

  /** Asks the clock again. */
  public void updateNow() {
    now.set(clock.get());
  }

  ReadOnlyObjectProperty<LocalDateTime> nowProperty() {
    return now.getReadOnlyProperty();
  }

  @Override
  public void setHandler(RowIntent.Handler handler) {
    this.handler = handler;
  }

  /** Lets the user move and resize entries; before that, nothing can be dragged. */
  @Override
  public void setDateChanges(CalendarChanges changes) {
    gestures.setChanges(changes);
  }

  /** Lets the user ask for a new entry at an empty place, and sets what is told of its date. */
  @Override
  public void setOnCreate(Consumer<When> action) {
    onCreate = Optional.of(action);
  }

  Optional<Consumer<When>> onCreate() {
    return onCreate;
  }

  /**
   * Shows where entries of a list would be if the user let go of them now.
   *
   * @param x in this view, as {@code y}; outside of the days, they are nowhere
   * @param fine whether to take the finer steps
   */
  @Override
  public void bring(ComingEntries entries, double x, double y, boolean fine) {
    if (getSkin() instanceof TimeGridSkin skin) {
      skin.bring(entries, x, y, fine);
    }
  }

  /** Returns the place where the entries of a list are now, and forgets them. */
  @Override
  public Optional<TimeBlock> takeIn() {
    Optional<TimeBlock> place = gestures.comingTo();
    sendAway();
    return place;
  }

  /** Forgets the entries of a list: they are not over this calendar any more. */
  @Override
  public void sendAway() {
    if (getSkin() instanceof TimeGridSkin skin) {
      skin.sendAway();
    }
  }

  /** Tells the user, in the calendar, why something is not possible; nothing if it is empty. */
  @Override
  public void refuse(String why) {
    if (why.isEmpty()) {
      gestures.clearNotice();
    } else {
      gestures.refuse(why);
    }
  }

  DateGestures gestures() {
    return gestures;
  }

  void emit(RowIntent intent) {
    handler.handle(intent);
  }

  Messages messages() {
    return messages;
  }

  private void describe() {
    List<GridDay> days = model.get().days();
    DateWords words = new DateWords(messages, model.get().today());
    setAccessibleText(
        switch (days.size()) {
          case 0 -> messages.text("calendar.grid.name.empty");
          case 1 -> messages.text("calendar.grid.name.day", words.full(days.getFirst().date()));
          default ->
              messages.text(
                  "calendar.grid.name",
                  words.full(days.getFirst().date()),
                  words.full(days.getLast().date()));
        });
  }

  /** Whole pixels, so that lines stay sharp. */
  double hourHeight() {
    return Math.max(1, Math.round(hourHeight.getValue().doubleValue() * zoom.get()));
  }

  /** The same where all the hours may be in sight at once: they are high enough to fill it. */
  double hourHeight(double fitting) {
    return Math.max(
        1, Math.round(Math.max(hourHeight.getValue().doubleValue(), fitting) * zoom.get()));
  }

  double laneHeight() {
    return Math.round(laneHeight.getValue().doubleValue());
  }

  @Override
  protected Skin<?> createDefaultSkin() {
    return new TimeGridSkin(this);
  }

  @Override
  protected List<CssMetaData<? extends Styleable, ?>> getControlCssMetaData() {
    return FACTORY.getCssMetaData();
  }
}
