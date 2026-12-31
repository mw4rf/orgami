package orgami.app.calendar;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.animation.AnimationTimer;
import javafx.collections.FXCollections;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.geometry.Orientation;
import javafx.geometry.Side;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.TraversalDirection;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.SkinBase;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Rectangle;
import orgami.app.calendar.DayArrangement.Place;
import orgami.app.calendar.EntryChip.Beyond;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.write.TimeBlock;
import orgami.engine.agenda.TimeOfDay;
import orgami.orgcore.timestamp.ClockTime;

/**
 * Draws a {@link MonthGridView}: 42 cells that stay, of which some may be hidden, each with as many
 * chips as it has lines. The number of nodes depends on the size and never on the number of
 * entries.
 *
 * <p>Texts change as soon as a model comes, so that the CSS pass of the same pulse styles them.
 * Only another size changes the number of lines during the layout.
 *
 * <p>The weeks are on a pane of their own, which moves up where they and the band of an open day
 * are higher than the view. Without a band they always fit.
 */
final class MonthGridSkin extends SkinBase<MonthGridView> {
  private static final PseudoClass OUTSIDE = PseudoClass.getPseudoClass("outside");

  /** The room at the ends of a bar, as beside the chip of a day. */
  private static final double BAR_GAP = 2;

  /** The width of a short title with what is around it, in lines. */
  private static final double SHORT_TITLE = 1.6;

  /** How far the pointer goes with an entry before it is a drag, in pixels. */
  private static final double DRAG_START = 4;

  /** The part of the height of the weeks that a band takes at most. */
  static final double BAND_SHARE = 0.45;

  /** A week keeps this number of lines beside a band, if it has them without. */
  private static final int LEAST_LINES = 2;

  /** The height at the top and the bottom of the weeks where a drag scrolls. */
  private static final double SCROLL_ZONE = 28;

  /** The fastest that a drag scrolls, in pixels in a second. */
  private static final double SCROLL_SPEED = 400;

  /** An entry under the pressed pointer, which is not dragged yet. */
  private record Press(GridItem item, LocalDate day, double x, double y) {}

  private final Messages messages;
  private final DateGestures gestures;
  private final List<Label> dayNames = new ArrayList<>();
  private final List<Label> weekNumbers = new ArrayList<>();
  private final List<MonthCell> cells = new ArrayList<>();
  private final ContextMenu menu = new ContextMenu();

  /** The days, the numbers of the weeks, the band and what is moved. */
  private final Pane weeks =
      new Pane() {
        /** The grid places them. */
        @Override
        protected void layoutChildren() {}
      };

  private final Rectangle clip = new Rectangle();
  private final ScrollBar scrollBar = new ScrollBar();
  private final MonthBand band;

  /** The day whose band is shown. */
  private Optional<LocalDate> opened = Optional.empty();

  /** What the next layout brings in sight: the band with its week, or a day; -1 for none. */
  private boolean bandWanted;

  private int dayWanted = -1;

  /** Whether the cursor moves because of the pointer, under which nothing may move away. */
  private boolean pointing;

  /**
   * The day whose empty place the last single click was on. That click may open a day, and another
   * place is then under the pointer when a second one follows.
   */
  private Optional<LocalDate> firstClick = Optional.empty();

  /** The same for a click on an entry of several days, which opens the day under the pointer. */
  private Optional<GridItem> firstBar = Optional.empty();

  /** Where the pointer is during a drag. */
  private double pointerX;

  private double pointerY;

  /** When a drag last scrolled, in nanoseconds; 0 if it does not. */
  private long scrolledAt;

  private final AnimationTimer scroller =
      new AnimationTimer() {
        @Override
        public void handle(long now) {
          scrollAtTheEdge(now);
        }
      };

  /** What draws the entries of several days; those not needed now are hidden. */
  private final List<EntryChip> bars = new ArrayList<>();

  private MonthLines arranged = MonthLines.NONE;

  /** Whether a day with one line has room for "+N" beside its entry. */
  private boolean beside;

  /** What is moved, where it goes. */
  private final List<EntryChip> ghosts = new ArrayList<>();

  /** Says why an entry stays, or where a key has taken it. */
  private final Label notice = label("grid-notice");

  private Press press;

  /** The chip that has the help of the notice. */
  private EntryChip explained;

  private MonthGridModel model = MonthGridModel.EMPTY;

  /** The cells that have a day in sight, in the order of the days. */
  private List<MonthCell> shown = List.of();

  private MonthGeometry geometry = new MonthGeometry(MonthGridModel.WEEKS, 0, 0, 1, 1, -1, 0);

  /** The height of the weeks that is in sight. */
  private double viewHeight;

  /** Lines for entries in each cell, the one of "+N" included. */
  private int lines = 1;

  /** The number of days and of chips and marks, for a screen reader. */
  private int count;

  MonthGridSkin(MonthGridView view) {
    super(view);
    messages = view.messages();
    gestures = view.gestures();
    band = new MonthBand(messages);
    scrollBar.setOrientation(Orientation.VERTICAL);
    scrollBar.setFocusTraversable(false);
    scrollBar.setVisible(false);
    notice.setWrapText(true);
    notice.setVisible(false);
    for (int i = 0; i < 7; i++) {
      dayNames.add(label("month-day-name"));
    }
    for (int i = 0; i < MonthGridModel.WEEKS; i++) {
      weekNumbers.add(label("week-number"));
    }
    for (int i = 0; i < 7 * MonthGridModel.WEEKS; i++) {
      cells.add(new MonthCell(messages));
    }
    weeks.getChildren().setAll(cells);
    weeks.getChildren().addAll(weekNumbers);
    weeks.getChildren().add(band);
    getChildren().setAll(weeks);
    getChildren().addAll(dayNames);
    getChildren().addAll(scrollBar, notice);

    registerChangeListener(view.modelProperty(), _ -> modelChanged());
    registerChangeListener(messages.datesProperty(), _ -> modelChanged());
    registerChangeListener(view.daysJoinedProperty(), _ -> modelChanged());
    registerChangeListener(view.selectionProperty(), _ -> cursorChanged());
    registerChangeListener(view.focusedProperty(), _ -> focusChanged());
    registerChangeListener(view.openedDayProperty(), _ -> bandChanged());
    registerChangeListener(view.bandProperty(), _ -> bandChanged());
    registerChangeListener(scrollBar.valueProperty(), _ -> placeWeeks());
    registerChangeListener(gestures.noticeProperty(), _ -> gestureChanged());
    gestures.setOnChanged(this::gestureChanged);
    view.addEventFilter(MouseEvent.MOUSE_PRESSED, this::followClick);
    view.addEventFilter(MouseEvent.MOUSE_RELEASED, this::followClick);
    view.addEventFilter(MouseEvent.MOUSE_CLICKED, this::followClick);
    view.addEventHandler(ScrollEvent.SCROLL, this::scrolled);
    view.addEventHandler(MouseEvent.MOUSE_PRESSED, this::pressed);
    view.addEventHandler(MouseEvent.MOUSE_CLICKED, this::clicked);
    view.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, this::menuRequested);
    view.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::dragged);
    view.addEventHandler(MouseEvent.MOUSE_RELEASED, this::released);
    view.addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);
    view.addEventHandler(KeyEvent.KEY_RELEASED, this::keyReleased);
    modelChanged();
  }

  @Override
  public void dispose() {
    press = null;
    scroller.stop();
    // The node is of the owner, who may give it to another skin.
    band.show(null);
    gestures.cancel();
    gestures.sendAway();
    gestures.setOnChanged(() -> {});
    super.dispose();
  }

  private static Label label(String styleClass) {
    Label label = new Label();
    label.getStyleClass().add(styleClass);
    label.setManaged(false);
    label.setMouseTransparent(true);
    return label;
  }

  // --- Drawing ---------------------------------------------------------------

  private void modelChanged() {
    model = getSkinnable().modelProperty().get();
    menu.hide();
    boolean ready = !model.days().isEmpty();
    for (int i = 0; i < 7; i++) {
      dayNames.get(i).setVisible(ready && model.hasColumn(i));
    }
    List<MonthCell> withDay = new ArrayList<>();
    for (int i = 0; i < cells.size(); i++) {
      MonthCell cell = cells.get(i);
      cell.setVisible(i < model.days().size() && model.isShown(model.days().get(i).date()));
      if (cell.isVisible()) {
        cell.show(model.days().get(i), model);
        int next = i + 1;
        while (next % 7 != 0 && !model.hasColumn(next % 7)) {
          next++;
        }
        cell.markEdges(next % 7 != 0 && isLeftOut(next), isLeftOut(i + 7));
        withDay.add(cell);
      }
    }
    shown = List.copyOf(withDay);
    for (int week = 0; week < weekNumbers.size(); week++) {
      weekNumbers.get(week).setVisible(hasNumber(week));
      if (week < model.weeks()) {
        int number = MonthGridModel.weekNumber(model.days().get(7 * week).date());
        weekNumbers.get(week).setText(Integer.toString(number));
        weekNumbers.get(week).setAccessibleText(messages.text("months.week", number));
      }
    }
    if (ready) {
      fill(false);
    } else {
      count = 0;
    }
    bandChanged();
    getSkinnable().requestLayout();
  }

  /** Whether there is a day at a place of the weeks, but none in sight. */
  private boolean isLeftOut(int index) {
    return index < model.days().size() && !model.isShown(model.days().get(index).date());
  }

  /** Whether the number of a week is there: not beside a line without a day. */
  private boolean hasNumber(int week) {
    return model.look().month().weekNumbers()
        && week < model.weeks()
        && cells.subList(7 * week, 7 * week + 7).stream().anyMatch(MonthCell::isVisible);
  }

  private void fill(boolean styled) {
    arranged =
        getSkinnable().daysJoinedProperty().get()
            ? MonthLines.joined(model.days(), lines, beside, columnsLeftOut())
            : MonthLines.separate(model.days(), lines);
    count = 0;
    for (MonthCell cell : shown) {
      int i = cells.indexOf(cell);
      cell.fill(arranged.days().get(i), i, count, styled);
      count += 1 + cell.stops();
    }
    showBars(styled);
    markCursor();
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.ITEM_COUNT);
  }

  private Set<Integer> columnsLeftOut() {
    return IntStream.range(0, 7)
        .filter(column -> !model.hasColumn(column))
        .boxed()
        .collect(Collectors.toSet());
  }

  private void showBars(boolean styled) {
    DateWords words = new DateWords(messages, model.today());
    for (int i = 0; i < arranged.bars().size(); i++) {
      MonthLines.Bar bar = arranged.bars().get(i);
      if (i == bars.size()) {
        EntryChip chip = EntryChip.acrossDays(messages);
        bars.add(chip);
        // Over the days, and under the band and what is moved.
        weeks.getChildren().add(cells.size() + i, chip);
      }
      EntryChip chip = bars.get(i);
      GridItem item = bar.items().getFirst();
      chip.show(
          item,
          Place.ALL_DAY,
          bar.before() ? Beyond.MIDNIGHT : Beyond.NO,
          bar.after() ? Beyond.MIDNIGHT : Beyond.NO);
      chip.showTime(bar.before() || !item.showsTime() ? "" : startOf(item, words));
      chip.pseudoClassStateChanged(
          OUTSIDE,
          model.days().subList(bar.first(), bar.last() + 1).stream()
              .noneMatch(day -> model.isInMonth(day.date())));
      chip.setVisible(true);
      if (styled) {
        chip.applyCss();
      }
    }
    bars.subList(arranged.bars().size(), bars.size()).forEach(chip -> chip.setVisible(false));
  }

  /** The time without the day of the range, which the bar says; empty without one. */
  private static String startOf(GridItem item, DateWords words) {
    Optional<ClockTime> start =
        item.event().isPresent()
            ? item.event()
                .filter(event -> !event.allDay())
                .map(event -> new ClockTime(event.start().getHour(), event.start().getMinute()))
            : CalendarItems.timeOfDay(item.reason()).map(TimeOfDay::start);
    return start.map(time -> words.time(time, Optional.empty())).orElse("");
  }

  /** From the first of its days to the last, and to the edge of the weeks where it goes on. */
  private void placeBars(double lineHeight) {
    for (int i = 0; i < arranged.bars().size(); i++) {
      MonthLines.Bar bar = arranged.bars().get(i);
      int column = bar.first() % 7;
      int last = bar.last() % 7;
      double from =
          geometry.x(column)
              + 1
              + (bar.before() && geometry.x(column) == geometry.left() ? 0 : BAR_GAP);
      double to =
          geometry.x(last + 1)
              - (bar.shortened()
                  ? BAR_GAP + cells.get(bar.last()).markRoom()
                  : bar.after() && geometry.x(last + 1) == geometry.right() ? 0 : BAR_GAP);
      bars.get(i)
          .place(
              from,
              geometry.y(bar.first() / 7)
                  + cells.getFirst().numberHeight()
                  + bar.line() * lineHeight,
              Math.max(0, to - from),
              lineHeight - 2);
    }
  }

  @Override
  protected void layoutChildren(double x, double y, double width, double height) {
    if (model.days().isEmpty()) {
      return;
    }
    double gutter = 0;
    if (model.look().month().weekNumbers()) {
      for (Label number : weekNumbers) {
        gutter = Math.max(gutter, Math.ceil(number.prefWidth(-1)));
      }
      gutter += 12;
    }
    double heading = Math.round(dayNames.getFirst().getFont().getSize() * 2.2);
    double lineHeight = getSkinnable().laneHeight();
    measure(x + gutter, y + heading, x, Math.max(gutter + 7, width), height - heading, lineHeight);
    // Some rows are a pixel lower than others: the lines fit in the lowest one.
    double cellHeight = Math.floor((geometry.bottom() - geometry.top()) / model.weeks());
    if (opened.isPresent()) {
      // The mark covers no entry.
      cellHeight -= MonthBand.MARK;
    }
    int room =
        (int) Math.max(1, Math.floor((cellHeight - cells.getFirst().numberHeight()) / lineHeight));
    boolean roomBeside =
        room == 1
            && getSkinnable().daysJoinedProperty().get()
            && shown.stream()
                .allMatch(cell ->
                    cell.hasRoomBeside(
                        Math.floor((geometry.right() - geometry.left()) / geometry.columns()),
                        SHORT_TITLE * lineHeight));
    if (room != lines || roomBeside != beside) {
      lines = room;
      beside = roomBeside;
      fill(true);
      followMark();
    }
    placeDayNames(y, heading);
    for (int week = 0; week < model.weeks(); week++) {
      Label number = weekNumbers.get(week);
      double numberWidth = Math.ceil(number.prefWidth(-1));
      number.resizeRelocate(
          geometry.left() - 6 - numberWidth,
          geometry.y(week) + 2,
          numberWidth,
          cells.getFirst().numberHeight() - 4);
    }
    for (int i = 0; i < model.days().size(); i++) {
      double left = geometry.x(i % 7);
      double top = geometry.y(i / 7);
      cells.get(i).setLineHeight(lineHeight);
      cells
          .get(i)
          .resizeRelocate(left, top, geometry.x(i % 7 + 1) - left, geometry.end(i / 7) - top);
    }
    placeBars(lineHeight);
    placeBand(x);
    bringInSight();
    placeWeeks();
    placeGhosts();
    placeNotice(x, y, width, height);
  }

  // --- The band of an open day -----------------------------------------------

  /** Says where the weeks and the band are, and whether they are higher than the view. */
  private void measure(
      double left, double top, double x, double width, double height, double lineHeight) {
    viewHeight = Math.max(0, height);
    int week = opened.map(day -> model.indexOf(day) / 7).orElse(-1);
    double rows = viewHeight;
    double bandHeight = 0;
    double barWidth = 0;
    if (week >= 0) {
      double least = cells.getFirst().numberHeight() + LEAST_LINES * lineHeight + MonthBand.MARK;
      // Where the weeks are lower than that without a band, they stay as they are.
      rows = Math.ceil(Math.min(viewHeight, model.weeks() * least));
      bandHeight = bandHeight(width);
      if (rows + bandHeight > viewHeight) {
        barWidth = scrollBar.prefWidth(-1);
        bandHeight = bandHeight(width - barWidth);
      } else {
        rows = viewHeight - bandHeight;
      }
    }
    if (getSkinnable().daysJoinedProperty().get()) {
      // Every week has room for a line: a bar would go over the numbers of the week below it.
      double least =
          cells.getFirst().numberHeight() + lineHeight + (week >= 0 ? MonthBand.MARK : 0);
      double room = model.weeks() * Math.ceil(least);
      if (rows < room) {
        rows = room;
        barWidth = scrollBar.prefWidth(-1);
        bandHeight = week >= 0 ? bandHeight(width - barWidth) : 0;
      }
    }
    if (bandHeight != geometry.band()) {
      bandWanted |= week >= 0;
    }
    geometry =
        new MonthGeometry(
            model.weeks(),
            left,
            top,
            x + width - barWidth,
            top + rows,
            week,
            bandHeight,
            columnsLeftOut());
    double overflow = Math.max(0, rows + bandHeight - viewHeight);
    scrollBar.setMax(overflow);
    scrollBar.setVisibleAmount(overflow * viewHeight / Math.max(1, rows + bandHeight));
    scrollBar.setUnitIncrement(lineHeight);
    scrollBar.setBlockIncrement(Math.max(lineHeight, viewHeight / 2));
    scrollBar.setVisible(overflow > 0);
    scrollBar.resizeRelocate(geometry.right(), top, barWidth, viewHeight);
    scrollTo(scrollBar.getValue());
  }

  private double bandHeight(double width) {
    return Math.min(Math.ceil(band.prefHeight(width)), Math.round(BAND_SHARE * viewHeight));
  }

  /** From the numbers of the weeks to the last day. Its last line is that of the week below. */
  private void placeBand(double x) {
    if (opened.isPresent()) {
      int week = geometry.opened();
      int column = model.indexOf(opened.get()) % 7;
      band.pointTo((geometry.x(column) + 1 + geometry.x(column + 1)) / 2 - x);
      band.resizeRelocate(
          x,
          geometry.end(week),
          geometry.right() - x,
          geometry.band() + (week < geometry.weeks() - 1 ? 1 : 0));
    }
  }

  private void bandChanged() {
    MonthGridView view = getSkinnable();
    Node content = view.bandProperty().get();
    Optional<LocalDate> before = opened;
    opened =
        view.openedDayProperty().get().filter(day -> content != null && model.indexOf(day) >= 0);
    Node next = opened.isPresent() ? content : null;
    if (band.isFocusWithin() && band.content() != next) {
      // Before the node goes: JavaFX would choose another one in the window.
      takeKeyboard();
      if (opened.isEmpty()) {
        before.ifPresent(view::goTo);
      }
    }
    boolean other = band.show(next);
    for (MonthCell cell : shown) {
      cell.markOpened(opened.filter(cell.day().date()::equals).isPresent());
    }
    opened.ifPresent(day -> band.describe(day, model.today()));
    if (other || !opened.equals(before)) {
      bandWanted = opened.isPresent();
      view.requestLayout();
    }
  }

  /** Goes from the band back to the grid, which shows its ring if what had the focus showed one. */
  private void takeKeyboard() {
    MonthGridView view = getSkinnable();
    Node owner = view.getScene().getFocusOwner();
    // The first thing before the band that takes the focus is the grid.
    boolean visible = owner != null && owner.isFocusVisible();
    if (!visible || !band.requestFocusTraversal(TraversalDirection.PREVIOUS) || !view.isFocused()) {
      view.requestFocus();
    }
  }

  private boolean isInBand(Event event) {
    return ancestor(event, MonthBand.class) != null;
  }

  // --- Scrolling ---------------------------------------------------------------

  private double scrolled() {
    return Math.round(scrollBar.getValue());
  }

  private void scrollTo(double y) {
    scrollBar.setValue(Math.clamp(y, 0, scrollBar.getMax()));
  }

  private void placeWeeks() {
    double offset = scrolled();
    boolean cut = scrollBar.isVisible();
    clip.setX(0);
    clip.setY(geometry.top() + offset);
    clip.setWidth(geometry.right());
    clip.setHeight(viewHeight);
    weeks.setClip(cut ? clip : null);
    weeks.resizeRelocate(
        0, -offset, geometry.right(), geometry.end(geometry.weeks() - 1) + geometry.band());
  }

  /** Goes no further than it must. The week comes before the end of its band. */
  private void bringInSight() {
    if (scrollBar.isVisible()) {
      if (bandWanted) {
        int week = geometry.opened();
        bringInSight(geometry.y(week), geometry.end(week) + geometry.band());
      } else if (dayWanted >= 0) {
        bringInSight(geometry.y(dayWanted / 7), geometry.end(dayWanted / 7));
      }
    }
    bandWanted = false;
    dayWanted = -1;
  }

  private void bringInSight(double from, double to) {
    double first = from - geometry.top();
    double last = to - geometry.top() - viewHeight;
    scrollTo(Math.min(first, Math.max(last, scrollBar.getValue())));
  }

  private void want(Optional<LocalDate> day) {
    if (scrollBar.isVisible()) {
      dayWanted = day.map(model::indexOf).orElse(-1);
      getSkinnable().requestLayout();
    }
  }

  private void scrolled(ScrollEvent event) {
    if (event.getDeltaY() != 0 && scrollBar.isVisible()) {
      scrollTo(scrollBar.getValue() - event.getDeltaY());
      event.consume();
    }
  }

  /** Returns how fast a drag scrolls, from -1 at the top to 1 at the bottom. */
  private double scrollPace() {
    double y = pointerY - geometry.top();
    if (!scrollBar.isVisible()
        || !gestures.isHolding()
        || gestures.isHoldingWithKeys()
        || y < 0
        || y >= viewHeight) {
      return 0;
    }
    double zone = Math.min(SCROLL_ZONE, viewHeight / 4);
    return y < zone ? y / zone - 1 : y > viewHeight - zone ? 1 - (viewHeight - y) / zone : 0;
  }

  private void scrollAtTheEdge(long now) {
    double pace = scrollPace();
    if (pace == 0) {
      scroller.stop();
      scrolledAt = 0;
      return;
    }
    double seconds = scrolledAt == 0 ? 0 : Math.min((now - scrolledAt) / 1e9, 0.05);
    scrolledAt = now;
    double before = scrollBar.getValue();
    scrollTo(before + pace * SCROLL_SPEED * seconds);
    if (scrollBar.getValue() != before) {
      dragToPointer();
    }
  }

  // --- What is moved ---------------------------------------------------------

  private void gestureChanged() {
    explain();
    getSkinnable().requestLayout();
  }

  /** Has entries of a list follow the pointer. */
  void bring(ComingEntries entries, double x, double y) {
    dayAt(x, y)
        .ifPresentOrElse(
            day -> gestures.bring(entries, new TimeBlock(day, Optional.empty())),
            gestures::sendAway);
  }

  /** What is moved stays on its line, over what is there on the other day. */
  private void placeGhosts() {
    shown.forEach(cell -> cell.markAway(gestures::isAway));
    for (int i = 0; i < arranged.bars().size(); i++) {
      bars.get(i).markAway(arranged.bars().get(i).items().stream().anyMatch(gestures::isAway));
    }
    int used = 0;
    for (DateGestures.Ghost ghost : gestures.ghosts()) {
      int index = model.indexOf(ghost.slot().start().toLocalDate());
      if (index < 0) {
        continue;
      }
      if (used == ghosts.size()) {
        EntryChip chip = new EntryChip(messages, true);
        chip.getStyleClass().add("chip-ghost");
        chip.setMouseTransparent(true);
        ghosts.add(chip);
        weeks.getChildren().add(chip);
      }
      EntryChip chip = ghosts.get(used++);
      chip.show(ghost.shown(), ghost.place());
      chip.markWriting(ghost.writing());
      chip.mark(cursor().item().filter(item -> item == ghost.origin()).isPresent(), -1);
      int line = shown.stream().mapToInt(cell -> cell.rowOf(ghost.origin())).max().orElse(0);
      cells.get(index).placeOver(chip, line);
      chip.setVisible(true);
      chip.applyCss();
    }
    ghosts.subList(used, ghosts.size()).forEach(chip -> chip.setVisible(false));
  }

  /** At the bottom, over the days: it takes no room from them, and nothing moves. */
  private void placeNotice(double x, double y, double width, double height) {
    String told = gestures.noticeProperty().get().text();
    notice.setText(told);
    notice.setVisible(!told.isEmpty());
    if (notice.isVisible()) {
      notice.applyCss();
      double most = Math.max(1, Math.min(width - 4, 40 * notice.getFont().getSize()));
      double noticeWidth = Math.min(most, Math.ceil(notice.prefWidth(-1)));
      double noticeHeight = Math.ceil(notice.prefHeight(noticeWidth));
      notice.resizeRelocate(
          x + Math.round((width - noticeWidth) / 2),
          y + Math.max(0, height - noticeHeight - 12),
          noticeWidth,
          noticeHeight);
    }
  }

  /** Has the chip of the cursor say what the notice says, or why it cannot be moved. */
  private void explain() {
    EntryChip chip = node().orElse(null) instanceof EntryChip shown ? shown : null;
    if (explained != null && explained != chip) {
      explained.setAccessibleHelp(null);
    }
    explained = chip;
    if (chip != null) {
      String told = gestures.noticeProperty().get().text();
      chip.setAccessibleHelp(told.isEmpty() ? gestures.obstacle(chip.item()).orElse(null) : told);
    }
  }

  /** The same form for all the days: the longest that fits everywhere. */
  private void placeDayNames(double y, double heading) {
    double room = Math.floor((geometry.right() - geometry.left()) / geometry.columns()) - 6;
    for (String form : List.of("day.", "calendar.day.", "day.initial.")) {
      double widest = 0;
      for (int i = 0; i < 7; i++) {
        Label name = dayNames.get(i);
        name.setText(messages.text(form + model.days().get(i).date().getDayOfWeek().getValue()));
        if (model.hasColumn(i)) {
          widest = Math.max(widest, Math.ceil(name.prefWidth(-1)));
        }
      }
      if (widest <= room) {
        break;
      }
    }
    for (int i = 0; i < 7; i++) {
      dayNames.get(i).resizeRelocate(geometry.x(i) + 6, y, Math.max(0, room), heading);
    }
  }

  /** Returns how many times a chip was given another text so far. */
  int bindings() {
    return cells.stream().mapToInt(MonthCell::bindings).sum();
  }

  // --- The cursor ------------------------------------------------------------

  private GridCursor cursor() {
    return getSkinnable().selectionProperty().get();
  }

  private void cursorChanged() {
    markCursor();
    if (!pointing) {
      want(cursor().day());
    }
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED_ITEMS);
  }

  private void markCursor() {
    GridCursor cursor = cursor();
    shown.forEach(cell -> cell.mark(cursor));
    GridItem selected = cursor.more() ? null : cursor.item().orElse(null);
    for (int i = 0; i < arranged.bars().size(); i++) {
      bars.get(i).mark(selected != null && arranged.bars().get(i).items().contains(selected), -1);
    }
    explain();
  }

  /** There may be room now for what the "+N" of the cursor stood for. */
  private void followMark() {
    GridCursor cursor = cursor();
    if (cursor.more() && cell().filter(cell -> cell.isMore(line())).isEmpty()) {
      getSkinnable().follow(GridCursor.on(cursor.day().get(), cursor.item().get()));
    }
  }

  /** Returns the cell of the cursor. */
  private Optional<MonthCell> cell() {
    return cursor().day().map(model::indexOf).filter(index -> index >= 0).map(cells::get);
  }

  /** Returns the line of the cursor in its cell, -1 for the day itself. */
  private int line() {
    return cell().flatMap(cell -> cursor().item().map(cell::lineOf)).orElse(-1);
  }

  private void goToLine(int line) {
    MonthCell cell = cell().orElseThrow();
    getSkinnable()
        .moveTo(
            line < 0
                ? GridCursor.on(cell.day().date())
                : cell.cursorAt(Math.min(line, cell.stops() - 1)));
  }

  // --- Keyboard --------------------------------------------------------------

  private void keyPressed(KeyEvent event) {
    if (isInBand(event)) {
      // The other keys are of the band. What is in it had this one first.
      if (event.getCode() == KeyCode.ESCAPE) {
        takeKeyboard();
        opened.ifPresent(getSkinnable()::goTo);
        event.consume();
      }
      return;
    }
    if (event.getCode() == KeyCode.ESCAPE) {
      boolean held = press != null || gestures.isHolding();
      press = null;
      gestures.cancel();
      if (gestures.clearNotice() || held) {
        event.consume();
        return;
      }
    }
    if (model.days().isEmpty()) {
      return;
    }
    if (event.isAltDown()) {
      moveByKey(event);
      return;
    }
    if (gestures.isHolding()) {
      // The pointer holds an entry, which stays selected.
      event.consume();
      return;
    }
    if (!event.getCode().isModifierKey()) {
      gestures.clearNotice();
    }
    if (goes(event)) {
      event.consume();
    }
  }

  /** Several steps are one change, which is made when Alt is released. */
  private void moveByKey(KeyEvent event) {
    int step =
        switch (event.getCode()) {
          case LEFT -> -1;
          case RIGHT -> 1;
          case UP -> -7;
          case DOWN -> 7;
          default -> 0;
        };
    GridCursor cursor = cursor();
    if (step == 0
        || event.isShiftDown()
        || event.isShortcutDown()
        || event.isControlDown()
        || event.isMetaDown()
        || !gestures.isEnabled()
        || cursor.more()
        || cursor.item().isEmpty()) {
      return;
    }
    event.consume();
    if (!gestures.isHoldingWithKeys()
        && (gestures.isHolding() || !take(cursor.item().get(), cursor.day().orElseThrow(), true))) {
      return;
    }
    gestures.stepDays(step);
    want(gestures.ghosts().stream().map(ghost -> ghost.slot().start().toLocalDate()).findFirst());
  }

  private boolean take(GridItem item, LocalDate day, boolean keys) {
    Place place = item.isDeadline() ? Place.DEADLINES : Place.ALL_DAY;
    return gestures.take(item, place, day, DateGestures.Part.WHOLE, keys);
  }

  private void keyReleased(KeyEvent event) {
    if (event.getCode() == KeyCode.ALT && gestures.isHoldingWithKeys()) {
      gestures.drop();
    }
  }

  /** The release of Alt goes elsewhere now: what the keyboard holds would stay held. */
  private void focusChanged() {
    if (!getSkinnable().isFocused() && gestures.isHoldingWithKeys()) {
      gestures.cancel();
      gestures.clearNotice();
    }
  }

  /** Returns whether the key has an effect. */
  private boolean goes(KeyEvent event) {
    MonthGridView view = getSkinnable();
    if (event.isShortcutDown()) {
      switch (event.getCode()) {
        case HOME -> view.moveTo(model.withColumn(model.month().atDay(1), 1));
        case END -> view.moveTo(model.withColumn(model.month().atEndOfMonth(), -1));
        default -> {
          return false;
        }
      }
      return true;
    }
    Optional<LocalDate> from = view.from();
    int line = line();
    switch (event.getCode()) {
      case LEFT, RIGHT, UP, DOWN, HOME, END, PAGE_UP, PAGE_DOWN -> {
        if (from.isEmpty()) {
          view.moveTo(firstDay());
          return true;
        }
      }
      default -> {}
    }
    switch (event.getCode()) {
      case LEFT -> view.moveTo(model.withColumn(from.get().minusDays(1), -1));
      case RIGHT -> view.moveTo(model.withColumn(from.get().plusDays(1), 1));
      case UP -> {
        if (line >= 0) {
          goToLine(line - 1);
        } else {
          view.moveTo(from.get().minusWeeks(1));
        }
      }
      case DOWN -> {
        if (line >= 0) {
          goToLine(line + 1);
        } else {
          view.moveTo(from.get().plusWeeks(1));
        }
      }
      case HOME -> goInWeek(from.get(), 0);
      case END -> goInWeek(from.get(), 6);
      case PAGE_UP -> view.askFor(from.get().minusMonths(1));
      case PAGE_DOWN -> view.askFor(from.get().plusMonths(1));
      case ENTER -> {
        if (line >= 0) {
          open(cell().orElseThrow(), line);
        } else if (view.opensDays()
            && cursor().day().isPresent()
            && !cursor().day().equals(opened)) {
          view.askToOpen(cursor().day().get());
        } else if (cell().filter(cell -> cell.stops() > 0).isPresent()) {
          goToLine(0);
        } else {
          return false;
        }
      }
      case ESCAPE -> {
        if (line >= 0) {
          goToLine(-1);
        } else if (opened.isPresent()) {
          view.askToClose();
        } else {
          return false;
        }
      }
      default -> {
        return false;
      }
    }
    return true;
  }

  /** The day at which the keyboard starts: today if it is in the month. */
  private LocalDate firstDay() {
    return model.withColumn(
        model.isInMonth(model.today()) ? model.today() : model.month().atDay(1));
  }

  /** Goes to a place in the week of a day, or as near to it as there are days in sight. */
  private void goInWeek(LocalDate from, int column) {
    int inward = column == 0 ? 1 : -1;
    LocalDate day = model.withColumn(from.plusDays(column - column(from)), inward);
    LocalDate edge =
        model.withColumn(
            column == 0 ? model.month().atDay(1) : model.month().atEndOfMonth(), inward);
    getSkinnable().moveTo(model.isShown(day) || !model.isInMonth(from) ? day : edge);
  }

  /** Returns the place of a day in its week, also for one that is not shown. */
  private int column(LocalDate day) {
    return Math.floorMod(day.toEpochDay() - model.days().getFirst().date().toEpochDay(), 7);
  }

  // --- Pointer ---------------------------------------------------------------

  /**
   * Keeps a double click for the day that its first click was on: the second one may be over
   * another day, or over something in the band that it would change.
   */
  private void followClick(MouseEvent event) {
    if (event.getClickCount() <= 1) {
      if (event.getEventType() == MouseEvent.MOUSE_PRESSED) {
        firstClick =
            getSkinnable().opensDays() && event.getButton() == MouseButton.PRIMARY
                ? emptyPlace(event)
                : Optional.empty();
        firstBar =
            getSkinnable().opensDays() && event.getButton() == MouseButton.PRIMARY
                ? barAt(event)
                : Optional.empty();
      }
    } else if (firstBar.isPresent() && !firstBar.equals(barAt(event))) {
      event.consume();
      if (event.getEventType() == MouseEvent.MOUSE_CLICKED && event.getClickCount() == 2) {
        getSkinnable().emit(firstBar.get().open());
      }
    } else if (firstClick.isPresent() && !firstClick.equals(emptyPlace(event))) {
      event.consume();
      if (event.getEventType() == MouseEvent.MOUSE_CLICKED && event.getClickCount() == 2) {
        create(firstClick.get());
      }
    }
  }

  /** Returns the entry of several days that an event is on, on its day; an event opens at once. */
  private Optional<GridItem> barAt(MouseEvent event) {
    return Optional.ofNullable(ancestor(event, EntryChip.class))
        .filter(EntryChip::isCovered)
        .map(EntryChip::item)
        .filter(item -> item.clicks(model.look().gestures()) == 2);
  }

  /** Returns the day of an event that is on no entry. */
  private static Optional<LocalDate> emptyPlace(MouseEvent event) {
    return ancestor(event, EntryChip.class) != null || ancestor(event, MoreMark.class) != null
        ? Optional.empty()
        : Optional.ofNullable(ancestor(event, MonthCell.class)).map(cell -> cell.day().date());
  }

  private void pressed(MouseEvent event) {
    if (isInBand(event)) {
      return;
    }
    getSkinnable().requestFocus();
    menu.hide();
    if (gestures.isHolding() && !gestures.isHoldingWithKeys()) {
      // Another button, while an entry is dragged.
      return;
    }
    gestures.cancel();
    gestures.clearNotice();
    press = null;
    MonthCell cell = ancestor(event, MonthCell.class);
    // The names of the days and the numbers of the weeks belong to no day.
    if (event.getButton() != MouseButton.PRIMARY || cell == null) {
      return;
    }
    EntryChip chip = ancestor(event, EntryChip.class);
    MoreMark mark = ancestor(event, MoreMark.class);
    pointing = true;
    getSkinnable()
        .moveTo(
            chip != null
                ? GridCursor.on(cell.day().date(), chip.item())
                : mark != null
                    ? cell.cursorAt(cell.stops() - 1)
                    : GridCursor.on(cell.day().date()));
    pointing = false;
    if (chip != null) {
      press = new Press(chip.item(), cell.day().date(), event.getX(), event.getY());
    }
  }

  private void dragged(MouseEvent event) {
    if (press != null
        && Math.hypot(event.getX() - press.x(), event.getY() - press.y()) >= DRAG_START) {
      Press from = press;
      press = null;
      take(from.item(), from.day(), false);
    }
    if (gestures.isHolding() && !gestures.isHoldingWithKeys()) {
      pointerX = event.getX();
      pointerY = event.getY();
      dragToPointer();
      if (scrollPace() != 0) {
        scroller.start();
      }
    }
  }

  /** Also after the weeks have moved under the pointer. */
  private void dragToPointer() {
    dayAt(pointerX, pointerY)
        .ifPresentOrElse(day -> gestures.drag(day, 0, false), gestures::dragHome);
  }

  private void released(MouseEvent event) {
    if (event.getButton() == MouseButton.PRIMARY) {
      press = null;
      if (!gestures.isHoldingWithKeys()) {
        gestures.drop();
      }
    }
  }

  /**
   * What to do with an entry is chosen on its chip, which is selected first, or on the selected.
   */
  private void menuRequested(ContextMenuEvent event) {
    if (gestures.isHolding() || isInBand(event)) {
      return;
    }
    if (!event.isKeyboardTrigger()) {
      EntryChip chip = ancestor(event, EntryChip.class);
      if (chip == null) {
        return;
      }
      getSkinnable()
          .moveTo(GridCursor.on(ancestor(event, MonthCell.class).day().date(), chip.item()));
    }
    GridCursor cursor = getSkinnable().selectionProperty().get();
    if (!cursor.more() && cursor.item().isPresent()) {
      getSkinnable().emit(cursor.item().get().menu());
      event.consume();
    }
  }

  private void clicked(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) {
      return;
    }
    EntryChip chip = ancestor(event, EntryChip.class);
    if (chip != null && event.getClickCount() == chip.item().clicks(model.look().gestures())) {
      getSkinnable().emit(chip.item().open());
    } else if (ancestor(event, MoreMark.class) != null) {
      showAll(ancestor(event, MonthCell.class));
    } else if (chip == null
        && event.getClickCount() == 2
        && ancestor(event, MonthCell.class) instanceof MonthCell cell) {
      create(cell.day().date());
    } else if (event.getClickCount() == 1) {
      emptyPlace(event).ifPresent(this::chosen);
      if (chip != null && chip.isCovered()) {
        LocalDate day = ancestor(event, MonthCell.class).day().date();
        if (!Optional.of(day).equals(opened)) {
          getSkinnable().askToOpen(day);
        }
      }
    }
  }

  /** What a double-click on an empty place of a day does. */
  private void create(LocalDate day) {
    if (model.look().gestures().doubleClickCreates()) {
      getSkinnable().create(day);
    }
  }

  /** An open day that is chosen again is closed. */
  private void chosen(LocalDate day) {
    if (Optional.of(day).equals(opened)) {
      getSkinnable().askToClose();
    } else if (model.look().month().clickOpensDay()) {
      getSkinnable().askToOpen(day);
    }
  }

  /** JavaFX has already found the node under the pointer: it is what is looked for, or in it. */
  private static <T extends Node> T ancestor(Event event, Class<T> type) {
    Node node = event.getTarget() instanceof Node target ? target : null;
    while (node != null && !type.isInstance(node)) {
      node = node.getParent();
    }
    return type.cast(node);
  }

  Optional<LocalDate> dayAt(double x, double y) {
    boolean inside =
        x >= geometry.left()
            && x < geometry.right()
            && y >= geometry.top()
            && y < geometry.top() + viewHeight;
    int day = inside && !model.days().isEmpty() ? geometry.dayAt(x, y + scrolled()) : -1;
    return day < 0
        ? Optional.empty()
        : Optional.of(model.days().get(day).date()).filter(model::isShown);
  }

  // --- What the user asks for ------------------------------------------------

  private void open(MonthCell cell, int line) {
    if (cell.isMore(line)) {
      showAll(cell);
    } else {
      getSkinnable().emit(cursor().item().orElseThrow().open());
    }
  }

  /** Lists every entry of a day, those that have a chip too; the one chosen is opened. */
  private void showAll(MonthCell cell) {
    LocalDate day = cell.day().date();
    menu.getItems()
        .setAll(
            EntryMenu.lines(
                cell.day().items(),
                messages,
                item -> {
                  getSkinnable().moveTo(GridCursor.on(day, item));
                  getSkinnable().emit(item.open());
                }));
    menu.show(cell.nodeAt(cell.stops() - 1), Side.BOTTOM, 0, 0);
  }

  // --- Screen readers --------------------------------------------------------

  private Optional<Node> node() {
    return cell().map(cell -> cell.nodeAt(line()));
  }

  private Node nodeAt(int position) {
    int first = 0;
    for (MonthCell cell : shown) {
      if (position <= first + cell.stops()) {
        return position < first ? null : cell.nodeAt(position - first - 1);
      }
      first += 1 + cell.stops();
    }
    return null;
  }

  @Override
  protected Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case ITEM_COUNT -> count;
      case ITEM_AT_INDEX -> parameters[0] instanceof Integer index ? nodeAt(index) : null;
      case FOCUS_ITEM -> node().orElse(null);
      case SELECTED_ITEMS -> FXCollections.observableArrayList(node().stream().toList());
      case MULTIPLE_SELECTION -> false;
      case VERTICAL_SCROLLBAR -> scrollBar;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }

  // --- Sizes -----------------------------------------------------------------

  /** The weeks adapt to any size; those of the children say nothing about the grid. */
  @Override
  protected double computeMinWidth(double h, double t, double right, double bottom, double left) {
    return 0;
  }

  @Override
  protected double computeMinHeight(double w, double t, double right, double bottom, double left) {
    return 0;
  }

  @Override
  protected double computePrefWidth(double h, double t, double right, double bottom, double left) {
    return 700;
  }

  @Override
  protected double computePrefHeight(double w, double t, double right, double bottom, double left) {
    return 500;
  }
}
