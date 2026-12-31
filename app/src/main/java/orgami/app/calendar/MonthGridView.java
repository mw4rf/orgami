package orgami.app.calendar;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.css.CssMetaData;
import javafx.css.Styleable;
import javafx.css.StyleableProperty;
import javafx.css.StyleablePropertyFactory;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.Skin;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.EntryMatches;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.write.TimeBlock;
import orgami.engine.operations.When;
import orgami.orgcore.timestamp.OrgDate;

/**
 * A month as weeks (plan/UI.md §5). It shows a {@link MonthGridModel}, remembers where the user is,
 * and hands what the user asks for to a {@link RowIntent.Handler}, as {@link TimeGridView} does;
 * what is dragged goes to {@link CalendarChanges}.
 *
 * <p>Keys: the arrows go by day and by week, Home and End to the ends of the week, with Command to
 * those of the month, Page Up and Down to the same day of the month before or after. Enter goes
 * from a day to its first entry; there Up and Down go through the entries, Enter opens one, or the
 * list of the day on a "+N", and Escape goes back to the day. Alt with the arrows moves the
 * selected entry by a day or a week, and its release writes.
 *
 * <p>An entry dragged to another day keeps its time. Escape, or a release outside the days, leaves
 * it where it is.
 *
 * <p>With {@link #setOnCreate}, a double click on an empty place of a day asks for a new entry.
 *
 * <p>A day can be open: {@link #openDay} puts a node of the owner in a band under its week, as wide
 * as the grid, at the height that the node prefers and at most {@link MonthGridSkin#BAND_SHARE} of
 * that of the weeks. The grid never opens a day by itself. With {@link #setOnOpenDay}, it says that
 * the user clicks on an empty place of a day or types Enter on it; with {@link #setOnCloseDay},
 * that the user clicks on the open day again or types Escape on a day. Enter on the open day goes
 * to its entries, Tab goes into the band, and Escape there goes back to the day.
 *
 * <p>The height of an entry comes from the stylesheet: {@code -og-lane-height}.
 */
public final class MonthGridView extends Control {
  private static final StyleablePropertyFactory<MonthGridView> FACTORY =
      new StyleablePropertyFactory<>(Control.getClassCssMetaData());

  private final Messages messages;
  private final ReadOnlyObjectWrapper<MonthGridModel> model =
      new ReadOnlyObjectWrapper<>(this, "model", MonthGridModel.EMPTY);
  private final ReadOnlyObjectWrapper<GridCursor> cursor =
      new ReadOnlyObjectWrapper<>(this, "selection", GridCursor.NONE);
  private final StyleableProperty<Number> laneHeight =
      FACTORY.createStyleableNumberProperty(
          this, "laneHeight", "-og-lane-height", view -> view.laneHeight, 22);
  private final DateGestures gestures;
  private RowIntent.Handler handler = intent -> {};
  private Consumer<LocalDate> onOtherMonth = day -> {};
  private Consumer<When> onCreate = date -> {};
  private final ObjectProperty<Optional<LocalDate>> openedDay =
      new SimpleObjectProperty<>(this, "openedDay", Optional.empty());
  private final ObjectProperty<Node> band = new SimpleObjectProperty<>(this, "band");
  private Optional<Consumer<LocalDate>> onOpenDay = Optional.empty();
  private Runnable onCloseDay = () -> {};
  private final BooleanProperty daysJoined = new SimpleBooleanProperty(this, "daysJoined");

  /** A day of another month, whose model has been asked for. */
  private Optional<LocalDate> awaited = Optional.empty();

  public MonthGridView(Messages messages) {
    this.messages = messages;
    this.gestures = new DateGestures(messages);
    getStyleClass().add("month-grid");
    setAccessibleRole(AccessibleRole.LIST_VIEW);
    setAccessibleHelp(messages.text("months.grid.help"));
    setFocusTraversable(true);
    describe();
    // Density and text size may change while the grid is shown.
    ((ObservableValue<?>) laneHeight).addListener((_, _, _) -> requestLayout());
  }

  /** Shows a month that is ready, made from the same files as the one it replaces. */
  public void show(MonthGridModel value) {
    show(value, EntryMatches.SAME_FILES);
  }

  /**
   * Shows a month that is ready. The selected entry stays selected if it is still there. If the
   * month is the one asked for with {@link #setOnOtherMonth}, the cursor is on the day asked for.
   *
   * @param matches says what the entries shown so far are in the new model
   */
  public void show(MonthGridModel value, EntryMatches matches) {
    Optional<LocalDate> arrived = awaited.filter(value::isInMonth);
    Optional<GridCursor> dropped = gestures.show(value, matches, cursor.get().item());
    GridCursor moved =
        arrived
            .map(value::withColumn)
            .map(GridCursor::on)
            .or(() -> dropped)
            .orElseGet(() -> moved(cursor.get(), value, matches));
    if (arrived.isPresent()) {
      awaited = Optional.empty();
    }
    model.set(value);
    cursor.set(moved);
    describe();
  }

  /** The same day and entry, else the entry on another day, else the day alone. */
  private static GridCursor moved(GridCursor before, MonthGridModel after, EntryMatches matches) {
    Optional<MonthDay> sameDay =
        before.day().map(after::indexOf).filter(index -> index >= 0).map(after.days()::get);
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
  private static Optional<GridCursor> find(
      MonthDay day, Predicate<GridItem> condition, GridItem like) {
    List<GridItem> found = day.items().stream().filter(condition).toList();
    return found.stream()
        .filter(item -> like != null && item.hasKindOf(like))
        .findFirst()
        .or(() -> found.stream().findFirst())
        .map(item -> GridCursor.on(day.date(), item));
  }

  public ReadOnlyObjectProperty<MonthGridModel> modelProperty() {
    return model.getReadOnlyProperty();
  }

  /** Where the user is. */
  public ReadOnlyObjectProperty<GridCursor> selectionProperty() {
    return cursor.getReadOnlyProperty();
  }

  void moveTo(GridCursor value) {
    awaited = Optional.empty();
    cursor.set(value);
  }

  /** Changes the cursor because what is shown has changed, and not because the user moves it. */
  void follow(GridCursor value) {
    cursor.set(value);
  }

  /** Goes to a day, for which another month is asked for if it is not shown. */
  void moveTo(LocalDate day) {
    if (model.get().indexOf(day) >= 0) {
      moveTo(GridCursor.on(day));
    } else {
      askFor(day);
    }
  }

  /** Asks for the month of a day, also if the day is in sight; it may be one near it instead. */
  void askFor(LocalDate wanted) {
    LocalDate day = model.get().withColumn(wanted);
    if (model.get().isInMonth(day)) {
      moveTo(GridCursor.on(day));
    } else {
      awaited = Optional.of(day);
      onOtherMonth.accept(day);
    }
  }

  /** Is on no day any more: that of the user is not among those that are shown. */
  public void leave() {
    moveTo(GridCursor.NONE);
  }

  /** Returns the day from which the keyboard goes on: the one asked for if it is not there yet. */
  Optional<LocalDate> from() {
    return awaited.or(() -> cursor.get().day());
  }

  /** Selects the first entry that a condition accepts. */
  public boolean select(Predicate<EntryRow> condition) {
    Optional<GridCursor> found =
        model.get().days().stream()
            .flatMap(day -> find(day, GridItem.of(condition), null).stream())
            .findFirst();
    found.ifPresent(this::moveTo);
    return found.isPresent();
  }

  /** Goes to a day, without an entry. Does nothing if it is not shown. */
  public void goTo(LocalDate day) {
    if (model.get().indexOf(day) >= 0) {
      moveTo(GridCursor.on(day));
    }
  }

  /** Returns the day at a place of the view, if there is one: where a drag drops an entry. */
  Optional<LocalDate> dayAt(double x, double y) {
    return getSkin() instanceof MonthGridSkin skin ? skin.dayAt(x, y) : Optional.empty();
  }

  public void setHandler(RowIntent.Handler handler) {
    this.handler = handler;
  }

  /** Lets the user move entries to other days; before that, nothing can be dragged. */
  public void setDateChanges(CalendarChanges changes) {
    gestures.setChanges(changes);
  }

  /**
   * Shows where entries of a list would be if the user let go of them now.
   *
   * @param x in this view, as {@code y}; outside of the days, they are nowhere
   */
  public void bring(ComingEntries entries, double x, double y) {
    if (getSkin() instanceof MonthGridSkin skin) {
      skin.bring(entries, x, y);
    }
  }

  /** Returns the place where the entries of a list are now, and forgets them. */
  public Optional<TimeBlock> takeIn() {
    Optional<TimeBlock> place = gestures.comingTo();
    sendAway();
    return place;
  }

  /** Forgets the entries of a list: they are not over this calendar any more. */
  public void sendAway() {
    gestures.sendAway();
  }

  /** Tells the user, in the calendar, why something is not possible; nothing if it is empty. */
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

  /**
   * Sets what is told when the keyboard goes to a day of another month: the model of that month is
   * then expected in {@link #show}, which puts the cursor on the day.
   */
  public void setOnOtherMonth(Consumer<LocalDate> action) {
    onOtherMonth = action;
  }

  /** Sets what is told when the user asks for a new entry on a day. */
  public void setOnCreate(Consumer<When> action) {
    onCreate = action;
  }

  void create(LocalDate day) {
    onCreate.accept(When.day(OrgDate.of(day)));
  }

  /**
   * Whether an entry of several days is one bar over them, and a day that has room for one line has
   * its first entry there with "+N" beside it. Without it, as at first, every day has a chip for
   * each of its entries, and its last line is for "+N".
   */
  public BooleanProperty daysJoinedProperty() {
    return daysJoined;
  }

  /**
   * The day under whose week the band is. It stays while another month is shown, without its band,
   * which is there again with the day.
   */
  public ObjectProperty<Optional<LocalDate>> openedDayProperty() {
    return openedDay;
  }

  /** What is in the band, null for no band. A node with more than the room there scrolls itself. */
  public ObjectProperty<Node> bandProperty() {
    return band;
  }

  /** Opens a day in place of the one that is open, and brings its week and the band in sight. */
  public void openDay(LocalDate day, Node content) {
    openedDay.set(Optional.of(day));
    band.set(content);
  }

  /** Takes the band away. The keyboard goes back to the day if it was in the band. */
  public void closeDay() {
    openedDay.set(Optional.empty());
    band.set(null);
  }

  /**
   * Sets what is told when the user asks to open a day.
   *
   * @param action null if no day opens, as at first: a click then only selects
   */
  public void setOnOpenDay(Consumer<LocalDate> action) {
    onOpenDay = Optional.ofNullable(action);
    setAccessibleHelp(messages.text(action == null ? "months.grid.help" : "month.band.help"));
  }

  /** Sets what is told when the user asks to close the open day. */
  public void setOnCloseDay(Runnable action) {
    onCloseDay = action;
  }

  boolean opensDays() {
    return onOpenDay.isPresent();
  }

  void askToOpen(LocalDate day) {
    onOpenDay.ifPresent(action -> action.accept(day));
  }

  void askToClose() {
    onCloseDay.run();
  }

  void emit(RowIntent intent) {
    handler.handle(intent);
  }

  Messages messages() {
    return messages;
  }

  private void describe() {
    YearMonth month = model.get().month();
    setAccessibleText(
        model.get().days().isEmpty()
            ? messages.text("calendar.grid.name.empty")
            : messages.text(
                "months.name", new DateWords(messages, model.get().today()).month(month)));
  }

  /** Whole pixels, so that lines stay sharp. */
  double laneHeight() {
    return Math.max(1, Math.round(laneHeight.getValue().doubleValue()));
  }

  @Override
  protected Skin<?> createDefaultSkin() {
    return new MonthGridSkin(this);
  }

  @Override
  protected List<CssMetaData<? extends Styleable, ?>> getControlCssMetaData() {
    return FACTORY.getCssMetaData();
  }
}
