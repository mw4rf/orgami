package orgami.app.calendar;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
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

/**
 * Some days, one under the other, as lines along the hours (plan/UI.md §3, Agenda, Week): at the
 * left the day and what it has without a time, deadlines too, then a bar for each entry with a
 * time. It shows the {@link TimeGridModel} of a {@link TimeGridView}, tells and is told the same
 * with the same methods, and changes nothing by itself: an owner can put the one in the place of
 * the other. Only the axes are turned.
 *
 * <p>With {@link CalendarChanges}, a bar can be dragged along its line to another time and across
 * the lines to another day, and its start and end apart; the date that puts it there changes when
 * it is dropped, and it looks pending until {@link #show} is given the days of the file as it is
 * then.
 *
 * <p>With {@link #setOnCreate}, a drag on an empty place of the hours draws the range of a new
 * entry, a double click there gives its time, and one at the left of the hours its day; Escape
 * drops the range.
 *
 * <p>Keys: Left and Right go through the entries of the day, Up and Down from day to day, Home and
 * End to its first and last entry, with Command to the first and last day; Page Up and Down scroll
 * the hours; Enter opens an entry, or the list of those behind a "+N"; {@code +} and {@code -}
 * change the width of the hours, {@code 0} restores it, with Command or without. With Alt held,
 * Left and Right move the selected entry by a step of time, with Shift its end, and Up and Down by
 * a day; it is dropped when Alt is released, and Escape puts it back. Shift with Left and Right
 * draws the range of a new entry; Left and Right alone then move it, Up and Down take it to another
 * day, Enter gives it, and Escape drops it.
 *
 * <p>Without zoom, the hours of the working day fill the width, but are never narrower than {@code
 * -og-hour-width}. The days share the height, but none is lower than {@code -og-day-height}; the
 * days then scroll. Both come from the stylesheet, as does {@code -og-lane-height}, the height of
 * an entry without a time.
 */
public final class WeekLineView extends Control implements HoursView {
  private static final StyleablePropertyFactory<WeekLineView> FACTORY =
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
          super.set(Math.clamp(value, TimeGridView.MIN_ZOOM, TimeGridView.MAX_ZOOM));
        }
      };
  private final StyleableProperty<Number> hourWidth =
      FACTORY.createStyleableNumberProperty(
          this, "hourWidth", "-og-hour-width", view -> view.hourWidth, 55);
  private final StyleableProperty<Number> dayHeight =
      FACTORY.createStyleableNumberProperty(
          this, "dayHeight", "-og-day-height", view -> view.dayHeight, 39);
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
  public WeekLineView(Messages messages, Supplier<LocalDateTime> clock) {
    this.messages = messages;
    this.clock = clock;
    this.gestures = new DateGestures(messages);
    this.now = new ReadOnlyObjectWrapper<>(this, "now", clock.get());
    getStyleClass().add("week-lines");
    setAccessibleRole(AccessibleRole.LIST_VIEW);
    setAccessibleHelp(messages.text("weekline.help"));
    setFocusTraversable(true);
    describe();
    // Density and text size may change while the grid is shown.
    ((ObservableValue<?>) hourWidth).addListener((_, _, _) -> requestLayout());
    ((ObservableValue<?>) dayHeight).addListener((_, _, _) -> requestLayout());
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
            .orElseGet(() -> TimeGridView.moved(cursor.get(), value, matches));
    updateNow();
    model.set(value);
    follow(moved);
    describe();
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
            .flatMap(day -> TimeGridView.find(day, GridItem.of(condition), null).stream())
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

  /** How many times wider than usual the hours are, within the limits. */
  @Override
  public DoubleProperty zoomProperty() {
    return zoom;
  }

  @Override
  public void zoomIn() {
    zoom.set(zoom.get() * TimeGridView.ZOOM_STEP);
  }

  @Override
  public void zoomOut() {
    zoom.set(zoom.get() / TimeGridView.ZOOM_STEP);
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
    if (getSkin() instanceof WeekLineSkin skin) {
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
    if (getSkin() instanceof WeekLineSkin skin) {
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

  /**
   * Returns the width of an hour, in whole pixels, so that lines stay sharp.
   *
   * @param fitting the width at which the hours of the working day fill the view
   */
  double hourWidth(double fitting) {
    return Math.max(1, Math.round(Math.max(leastHourWidth(), fitting) * zoom.get()));
  }

  double leastHourWidth() {
    return hourWidth.getValue().doubleValue();
  }

  double leastDayHeight() {
    return Math.round(dayHeight.getValue().doubleValue());
  }

  double laneHeight() {
    return Math.round(laneHeight.getValue().doubleValue());
  }

  @Override
  protected Skin<?> createDefaultSkin() {
    return new WeekLineSkin(this);
  }

  @Override
  protected List<CssMetaData<? extends Styleable, ?>> getControlCssMetaData() {
    return FACTORY.getCssMetaData();
  }
}
