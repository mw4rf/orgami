package orgami.app.calendar;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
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

/**
 * The agenda as a continuous list by day (plan/UI.md §5). It shows a {@link TimelineModel},
 * remembers where the user is, and hands what the user asks for to a {@link RowIntent.Handler}, as
 * {@link TimeGridView} does; it changes nothing by itself. It has some days only, and asks for more
 * with {@link #setOnDaysWanted} when the user comes near the first or the last one.
 *
 * <p>Keys: Up and Down go by entry, Page Up and Down by page. Home goes to today, or to the first
 * day there is from today or before; End likewise to today or the last day. With Command they go to
 * the ends at once. Enter opens the entry.
 *
 * <p>The sizes come from the stylesheet: {@code -og-row-height}, {@code -og-group-height} and
 * {@code -og-time-width}.
 */
public final class TimelineView extends Control {
  private static final StyleablePropertyFactory<TimelineView> FACTORY =
      new StyleablePropertyFactory<>(Control.getClassCssMetaData());

  private final Messages messages;
  private final ReadOnlyObjectWrapper<TimelineModel> model =
      new ReadOnlyObjectWrapper<>(this, "model", TimelineModel.EMPTY);
  private final ReadOnlyObjectWrapper<GridCursor> cursor =
      new ReadOnlyObjectWrapper<>(this, "selection", GridCursor.NONE);
  private final StyleableProperty<Number> rowHeight =
      FACTORY.createStyleableNumberProperty(
          this, "rowHeight", "-og-row-height", view -> view.rowHeight, 28);
  private final StyleableProperty<Number> headingHeight =
      FACTORY.createStyleableNumberProperty(
          this, "headingHeight", "-og-group-height", view -> view.headingHeight, 38);
  private final StyleableProperty<Number> timeWidth =
      FACTORY.createStyleableNumberProperty(
          this, "timeWidth", "-og-time-width", view -> view.timeWidth, 90);
  private final TimelineWindow window = new TimelineWindow();
  private RowIntent.Handler handler = intent -> {};
  private Consumer<TimelinePeriod> onDaysWanted = period -> {};
  private EntryMatches matches = EntryMatches.SAME_FILES;

  /** A day that is not there yet. */
  private Optional<LocalDate> awaited = Optional.empty();

  /** The day to put at the top in the next layout. */
  private Optional<LocalDate> top = Optional.empty();

  /** Whether the next layout brings the cursor in sight: the user has moved it. */
  private boolean following;

  public TimelineView(Messages messages) {
    this.messages = messages;
    getStyleClass().add("timeline");
    setAccessibleRole(AccessibleRole.LIST_VIEW);
    setAccessibleHelp(messages.text("timeline.help"));
    setFocusTraversable(true);
    describe();
    // Density and text size may change while the list is shown.
    for (StyleableProperty<Number> size : List.of(rowHeight, headingHeight, timeWidth)) {
      ((ObservableValue<?>) size).addListener((_, _, _) -> requestLayout());
    }
  }

  /** Shows days that are ready, made from the same files as those they replace. */
  public void show(TimelineModel value) {
    show(value, EntryMatches.SAME_FILES);
  }

  /**
   * Shows days that are ready: the first ones, more of them, or the same ones after a change of the
   * files. The line at the top stays where it is, and the selected entry stays selected if it is
   * still there. If the day asked for with {@link #goTo} has come, the timeline goes to it.
   *
   * @param matches says what the entries shown so far are in the new model
   */
  public void show(TimelineModel value, EntryMatches matches) {
    boolean opening = model.get() == TimelineModel.EMPTY;
    Optional<LocalDate> arrived = awaited.filter(value.period()::contains);
    window.show(value);
    GridCursor moved =
        arrived.isPresent() ? on(value, arrived.get()) : moved(cursor.get(), value, matches);
    if (arrived.isPresent()) {
      awaited = Optional.empty();
      top = moved.day();
    } else if (opening) {
      top = value.nearest(value.today());
    }
    this.matches = matches;
    model.set(value);
    this.matches = EntryMatches.SAME_FILES;
    cursor.set(moved);
    describe();
  }

  private static GridCursor on(TimelineModel model, LocalDate day) {
    return model.nearest(day).map(GridCursor::on).orElse(GridCursor.NONE);
  }

  /** The same entry on the same day, else on another day, else the day or the one that follows. */
  private static GridCursor moved(GridCursor before, TimelineModel after, EntryMatches matches) {
    if (before.day().isEmpty()) {
      return GridCursor.NONE;
    }
    LocalDate day = before.day().get();
    return before
        .item()
        .flatMap(item ->
            item.later(matches)
                .flatMap(same ->
                    after
                        .sameOn(day, item, same)
                        .map(found -> GridCursor.on(day, found))
                        .or(() -> after.find(same, day))))
        .orElseGet(() -> on(after, day));
  }

  /** How the entries of the model before correspond to those of the model being set. */
  EntryMatches matches() {
    return matches;
  }

  public ReadOnlyObjectProperty<TimelineModel> modelProperty() {
    return model.getReadOnlyProperty();
  }

  /** Where the user is. */
  public ReadOnlyObjectProperty<GridCursor> selectionProperty() {
    return cursor.getReadOnlyProperty();
  }

  void moveTo(GridCursor value) {
    awaited = Optional.empty();
    following = true;
    cursor.set(value);
    requestLayout();
  }

  /** Returns whether the next layout brings the cursor in sight, once. */
  boolean takeFollowing() {
    boolean follow = following;
    following = false;
    return follow;
  }

  /**
   * Selects the first entry that a condition accepts, from today on, else the last one before. It
   * looks in the days that are there only.
   */
  public boolean select(Predicate<EntryRow> condition) {
    Optional<GridCursor> found = model.get().find(GridItem.of(condition));
    found.ifPresent(this::moveTo);
    return found.isPresent();
  }

  /**
   * Goes to a day, without an entry, and puts it at the top; to the next day that is shown if it is
   * left out. If it is not one of the days that are there, it is asked for first.
   */
  public void goTo(LocalDate day) {
    TimelineModel now = model.get();
    // Days asked for after those that are there would take the user away again.
    boolean stays = window.wanted().filter(wanted -> wanted.contains(day)).isPresent();
    if (now != TimelineModel.EMPTY && now.period().contains(day) && stays) {
      GridCursor there = on(now, day);
      moveTo(there);
      top = there.day();
    } else {
      awaited = Optional.of(day);
      onDaysWanted.accept(window.jump(day));
    }
  }

  /** Returns the day that the next layout puts at the top, once. */
  Optional<LocalDate> takeTop() {
    Optional<LocalDate> day = top;
    top = Optional.empty();
    return day;
  }

  // --- More days ---------------------------------------------------------------

  /**
   * Sets what is told which days the timeline wants now. The model of these days is then expected
   * in {@link #show}; until it comes, nothing else is asked for, except to go to another day.
   */
  public void setOnDaysWanted(Consumer<TimelinePeriod> action) {
    onDaysWanted = action;
  }

  /**
   * Sets how many days are asked for at a time, on each side. If that is new, {@link #wanted} says
   * nothing until {@link #goTo}, which then asks for the days again.
   */
  public void setDaysAtATime(int value) {
    window.setDays(value);
  }

  /**
   * Returns the days to ask for when the files, the filter or the day have changed: those asked for
   * last, whether they are there already or not. Nothing before the first model.
   */
  public Optional<TimelinePeriod> wanted() {
    return window.wanted();
  }

  /** Returns what is to be asked for, if something is, when an end of the days is near. */
  Optional<TimelinePeriod> near(boolean start, boolean end) {
    return window.near(start, end);
  }

  void tell(TimelinePeriod wanted) {
    onDaysWanted.accept(wanted);
  }

  /** Asks for more days because the user goes on at an end. */
  void push(boolean atEnd) {
    window.push(atEnd).ifPresent(onDaysWanted);
  }

  // --- For the skin --------------------------------------------------------------

  public void setHandler(RowIntent.Handler handler) {
    this.handler = handler;
  }

  void emit(RowIntent intent) {
    handler.handle(intent);
  }

  Messages messages() {
    return messages;
  }

  private void describe() {
    TimelineModel now = model.get();
    DateWords words = new DateWords(messages, now.today());
    setAccessibleText(
        now == TimelineModel.EMPTY
            ? messages.text("calendar.grid.name.empty")
            : messages.text(
                "calendar.grid.name",
                words.full(now.period().first()),
                words.full(now.period().last())));
  }

  /** Whole pixels, so that lines stay sharp. */
  double rowHeight() {
    return Math.max(1, Math.round(rowHeight.getValue().doubleValue()));
  }

  double headingHeight() {
    return Math.max(1, Math.round(headingHeight.getValue().doubleValue()));
  }

  double timeWidth() {
    return Math.max(0, Math.round(timeWidth.getValue().doubleValue()));
  }

  @Override
  protected Skin<?> createDefaultSkin() {
    return new TimelineSkin(this);
  }

  @Override
  protected List<CssMetaData<? extends Styleable, ?>> getControlCssMetaData() {
    return FACTORY.getCssMetaData();
  }
}
