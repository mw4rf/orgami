package orgami.app.calendar;

import java.lang.ref.WeakReference;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Stream;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.event.Event;
import javafx.geometry.Orientation;
import javafx.geometry.Side;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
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
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import orgami.app.calendar.ChipPool.Look;
import orgami.app.calendar.ChipPool.Spot;
import orgami.app.calendar.DayArrangement.Place;
import orgami.app.calendar.DayArrangement.Stop;
import orgami.app.calendar.WeekLineGeometry.Span;
import orgami.app.calendar.layout.DayPart;
import orgami.app.calendar.layout.HourSpan;
import orgami.app.calendar.layout.LayoutLimits;
import orgami.app.calendar.layout.Overflow;
import orgami.app.calendar.layout.Placement;
import orgami.app.calendar.layout.TimedOccurrence;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.write.TimeBlock;
import orgami.engine.operations.When;
import orgami.engine.preferences.CalendarHours;
import orgami.engine.preferences.DatePreferences.Clock;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;

/**
 * Draws a {@link WeekLineView} with one node for each entry in sight, as {@link TimeGridSkin} does:
 * chips are used again, scrolling moves the parents on which they are, and changes are collected
 * and applied once per pulse, before the CSS pass.
 *
 * <p>The names of the days and the entries without a time stay at the left while the hours scroll,
 * the names of the hours at the top while the days do.
 */
final class WeekLineSkin extends SkinBase<WeekLineView> {
  /** What has to be drawn again. */
  private enum Change {
    /** The days or their sizes: everything. */
    ARRANGEMENT,
    SCROLL,
    CURSOR,
    NOW,
    /** What is moved, or what the user is told of it. */
    GESTURE
  }

  /**
   * A chip under the pointer. The item is what a drag holds: the node may show another one as soon
   * as the hours scroll.
   *
   * @param day the line in which it was taken
   * @param minute the minute of that day under the pointer
   */
  private record Press(
      GridItem item,
      Place place,
      LocalDate day,
      DateGestures.Part part,
      double x,
      double y,
      double minute) {}

  /**
   * A press on an empty place of the hours, from which a range may be drawn.
   *
   * @param minute the minute of that day under the pointer
   */
  private record Blank(LocalDate day, double x, double y, double minute) {}

  /** Between a line and its bars, and from the lane to the hours. */
  private static final double GAP = 3;

  private static final double HANDLE_WIDTH = 6;
  private static final double HANDLE_HEIGHT = 10;
  private static final double MIN_THUMB = 32;

  /** The pointer moves by so much before a press is a drag. */
  private static final double DRAG_START = 4;

  /** The width at the start and the end of a chip that resizes it. */
  private static final double EDGE = 6;

  /**
   * The width at the sides of the hours, and the height of that of the days, where a drag scrolls.
   */
  private static final double SCROLL_ZONE = 28;

  /** Hours per second, when the pointer is at the end of that zone or beyond. */
  private static final double SCROLL_SPEED = 8;

  /** Days per second, there too. */
  private static final double DAY_SPEED = 5;

  private final Messages messages;
  private final Runnable beforePulse = this::pulse;
  private final Set<Change> changes = EnumSet.noneOf(Change.class);

  /** Transparent, not hidden, so that JavaFX styles it: it gives the size of the text. */
  private final Label ruler = new Label();

  // Behind everything, over the whole width: the lines of the days. They scroll with the days.
  private final Pane back = new Pane();
  private final Region todayLine = part("today-line");
  private final List<Region> shades = new ArrayList<>();
  private final List<Region> dayLines = new ArrayList<>();

  // At the left, scrolled with the days.
  private final Pane side = new Pane();
  private final List<DayHeading> dayHeadings = new ArrayList<>();
  private final Pane lanes = new Pane();

  // At both sides of the hours, scrolled with the days: what is earlier and later than they are.
  private final Pane earlierLane = new Pane();
  private final Pane laterLane = new Pane();

  // At the top, scrolled with the hours.
  private final Label laneName = new Label();
  private final Pane scale = new Pane();
  private final List<Label> hourNames = new ArrayList<>();
  private Label widestHour;
  private final List<Region> ticks = new ArrayList<>();
  private final Label nowTime = new Label();

  /** The time of what is dragged or drawn, for which a bar may be too short. */
  private final Label heldTime = new Label();

  private final Region scaleLine = part("lanes-line");
  private final Region sideLine = part("day-line");

  /** The hours of all the days, moved by what is scrolled. */
  private final Pane hours = new Pane();

  private final Region early = part("outside-hours");
  private final Region late = part("outside-hours");
  private final List<Region> hourLines = new ArrayList<>();
  private final Region nowLine = part("now-line");

  /** On the edges of the selected bar that can be dragged apart. */
  private final Region startHandle = handle();

  private final Region endHandle = handle();

  // Each cuts what it holds to what is in sight.
  private final Pane backView = window("line-back", back);
  private final Pane sideView = window("line-side", side);
  private final Pane laterView = window("line-side", laterLane);
  private final Pane scaleView = window("line-scale", scale);
  private final Pane viewport = window("grid-viewport", hours);

  private final ScrollBar scrollBar = new ScrollBar();
  private final ScrollBar dayBar = new ScrollBar();
  private final ContextMenu menu = new ContextMenu();

  private final ChipPool chips;
  private final ChipPool laneChips;
  private final ChipPool earlierMarks;
  private final ChipPool laterMarks;

  private final DateGestures gestures;

  /** The chips of what is moved, where it goes; those not needed now are hidden. */
  private final List<EntryChip> hourGhosts = new ArrayList<>();

  private final List<EntryChip> laneGhosts = new ArrayList<>();
  private final Label notice = new Label();

  /** The range that is drawn for a new entry. */
  private final Label drawing = new Label();

  private final AnimationTimer scroller =
      new AnimationTimer() {
        @Override
        public void handle(long now) {
          scrollAtTheEdge(now);
        }
      };

  private TimeGridModel model = TimeGridModel.EMPTY;
  private DateWords words;
  private List<DayArrangement> arrangements = List.of();
  private WeekLineGeometry geometry = new WeekLineGeometry(1, 1, 1);

  /** For each entry of each day, the place of its chip or of its "+N" among all of them. */
  private final Map<Spot, Integer> positions = new HashMap<>();

  private int count;

  // The sizes that the arrangement was made for.
  private double width;
  private double height;
  private double em;
  private double leastHourWidth;
  private double leastDayHeight;
  private double laneHeight;

  private double hourWidth;
  private double namesWidth;

  /** Where the lane of what has no time ends. */
  private double laneRight;

  /** The width of the numbers of what is later than the hours, 0 without any. */
  private double laterWidth;

  /** Where the hours begin, and the days. */
  private double left;

  private double top;
  private double viewWidth;
  private double viewHeight;

  /** Whether the hours have been scrolled to the first one. */
  private boolean opened;

  /** Whether the cursor has to be brought into view at the next pulse. */
  private boolean follow;

  private Scene listened;
  private boolean ticking;

  /** A press that may become a drag, then where the chip was taken. */
  private Press press;

  private Press grip;

  /** The entries of a list that the pointer brings; null if there are none. */
  private ComingEntries coming;

  /** Where the pointer was pressed on an empty place, as long as it is held. */
  private Blank blank;

  /** What is drawn from there, or with the keyboard; null before the pointer has moved. */
  private Slot drawn;

  /** What the keyboard draws; null if it draws nothing. */
  private DrawnReach reach;

  private double pointerX;
  private double pointerY;

  /** Whether the finer steps are asked for. */
  private boolean fine;

  /** Whether a drag scrolls, and when it last did, in nanoseconds; 0 if it has not yet. */
  private boolean scrolling;

  private long scrolledAt;

  /** The chip that says to a screen reader why it cannot be moved, or where it goes. */
  private EntryChip explained;

  WeekLineSkin(WeekLineView view) {
    super(view);
    messages = view.messages();
    words = new DateWords(messages, LocalDate.EPOCH);
    gestures = view.gestures();
    chips = new ChipPool(hours, messages, () -> EntryChip.onLine(messages, false));
    laneChips = new ChipPool(lanes, messages, () -> EntryChip.onLine(messages, false));
    earlierMarks = new ChipPool(earlierLane, messages, () -> EntryChip.onLine(messages, false));
    laterMarks = new ChipPool(laterLane, messages, () -> EntryChip.onLine(messages, false));
    laneName.setText(messages.text("calendar.all-day"));
    laneName.getStyleClass().add("lane-name");
    ruler.setOpacity(0);
    for (Label label : List.of(laneName, ruler)) {
      label.setManaged(false);
      label.setMouseTransparent(true);
    }
    back.getChildren().add(todayLine);
    lanes.setManaged(false);
    earlierLane.setManaged(false);
    side.getChildren().addAll(lanes, earlierLane);
    makeHours();
    scrollBar.setOrientation(Orientation.HORIZONTAL);
    dayBar.setOrientation(Orientation.VERTICAL);
    for (ScrollBar bar : List.of(scrollBar, dayBar)) {
      bar.setFocusTraversable(false);
      registerChangeListener(bar.valueProperty(), _ -> changed(Change.SCROLL));
    }
    dayBar.getStyleClass().add("day-scroll-bar");
    notice.getStyleClass().add("grid-notice");
    notice.setWrapText(true);
    drawing.getStyleClass().add("drawn-range");
    drawing.setViewOrder(-0.5);
    for (Label label : List.of(notice, drawing)) {
      label.setMouseTransparent(true);
      label.setManaged(false);
      label.setVisible(false);
    }
    hours.getChildren().add(drawing);
    getChildren()
        .setAll(
            ruler, backView, sideView, laneName, scaleView, scaleLine, viewport, laterView,
            sideLine, scrollBar, dayBar, notice);

    registerChangeListener(view.modelProperty(), _ -> modelChanged());
    registerChangeListener(messages.datesProperty(), _ -> datesChanged());
    registerChangeListener(view.zoomProperty(), _ -> changed(Change.ARRANGEMENT));
    registerChangeListener(view.nowProperty(), _ -> changed(Change.NOW));
    registerChangeListener(view.selectionProperty(), _ -> cursorChanged());
    registerChangeListener(view.sceneProperty(), _ -> sceneChanged());
    registerChangeListener(gestures.noticeProperty(), _ -> changed(Change.GESTURE));
    registerChangeListener(view.focusedProperty(), _ -> focusChanged());
    gestures.setOnChanged(() -> changed(Change.GESTURE));

    view.addEventHandler(MouseEvent.MOUSE_PRESSED, this::pressed);
    view.addEventHandler(MouseEvent.MOUSE_CLICKED, this::clicked);
    view.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, this::menuRequested);
    view.addEventHandler(MouseEvent.MOUSE_MOVED, this::pointed);
    view.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::dragged);
    view.addEventHandler(MouseEvent.MOUSE_RELEASED, this::released);
    view.addEventHandler(ScrollEvent.SCROLL, this::scrolled);
    view.addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);
    view.addEventHandler(KeyEvent.KEY_RELEASED, this::keyReleased);
    view.addEventHandler(KeyEvent.KEY_TYPED, this::keyTyped);
    sceneChanged();
    modelChanged();
  }

  @Override
  public void dispose() {
    if (listened != null) {
      listened.removePreLayoutPulseListener(beforePulse);
      listened = null;
    }
    release();
    gestures.cancel();
    sendAway();
    gestures.setOnChanged(() -> {});
    super.dispose();
  }

  private static Region part(String styleClass) {
    Region region = new Region();
    region.getStyleClass().add(styleClass);
    region.setMouseTransparent(true);
    region.setManaged(false);
    return region;
  }

  /** Reaches out of its bar, and is dragged as the edge that it is on. */
  private static Region handle() {
    Region handle = part("bar-handle");
    handle.setMouseTransparent(false);
    handle.setVisible(false);
    handle.setViewOrder(-0.4);
    return handle;
  }

  private static Pane window(String styleClass, Pane content) {
    Pane window = new Pane(content);
    window.getStyleClass().add(styleClass);
    window.setClip(new Rectangle());
    window.setManaged(false);
    content.setManaged(false);
    return window;
  }

  private static void place(Pane window, double x, double y, double wide, double high) {
    window.resizeRelocate(x, y, wide, high);
    Rectangle clip = (Rectangle) window.getClip();
    clip.setWidth(wide);
    clip.setHeight(high);
  }

  private void makeHours() {
    hours.getChildren().addAll(early, late);
    for (int hour = 0; hour < 24; hour++) {
      Label name = new Label();
      name.getStyleClass().add("hour-name");
      name.setManaged(false);
      name.setMouseTransparent(true);
      hourNames.add(name);
      hourLines.add(part("hour-line"));
      ticks.add(part("hour-tick"));
      ticks.add(part("hour-tick"));
    }
    nameHours();
    hours.getChildren().addAll(hourLines);
    // Behind the entries, whose titles it would cross.
    hours.getChildren().add(nowLine);
    hours.getChildren().addAll(startHandle, endHandle);
    scale.getChildren().addAll(ticks);
    scale.getChildren().addAll(hourNames);
    nowTime.getStyleClass().add("now-time");
    heldTime.getStyleClass().add("held-time");
    for (Label time : List.of(nowTime, heldTime)) {
      time.setManaged(false);
      time.setMouseTransparent(true);
      time.setVisible(false);
      scale.getChildren().add(time);
    }
  }

  // --- Pulses ----------------------------------------------------------------

  private void sceneChanged() {
    if (listened != null) {
      listened.removePreLayoutPulseListener(beforePulse);
    }
    listened = getSkinnable().getScene();
    if (listened != null) {
      listened.addPreLayoutPulseListener(beforePulse);
    }
  }

  /**
   * Asks for the time now and at the next minute, as {@link TimeGridSkin} does: without an
   * animation, which would keep the pulses of JavaFX going, and only as long as it is shown.
   */
  private void tick() {
    ticking = true;
    getSkinnable().updateNow();
    waitForNextMinute(new WeakReference<>(this), getSkinnable().nowProperty().get());
  }

  /** What waits must not keep the control, and with it a window that was closed. */
  private static void waitForNextMinute(WeakReference<WeekLineSkin> skin, LocalDateTime now) {
    CompletableFuture.delayedExecutor(
            60_000 - 1000L * now.getSecond() - now.getNano() / 1_000_000,
            TimeUnit.MILLISECONDS,
            Platform::runLater)
        .execute(() -> {
          WeekLineSkin known = skin.get();
          if (known != null) {
            known.ticking = false;
            if (known.listened != null) {
              known.changed(Change.NOW);
            }
          }
        });
  }

  private void changed(Change change) {
    changes.add(change);
    Platform.requestNextPulse();
  }

  private void pulse() {
    if (!ticking) {
      tick();
    }
    if (height > 0 && !changes.isEmpty()) {
      render(false);
    }
  }

  @Override
  protected void layoutChildren(double x, double y, double newWidth, double newHeight) {
    double size = ruler.getFont().getSize();
    WeekLineView view = getSkinnable();
    if (width != newWidth
        || height != newHeight
        || em != size
        || leastHourWidth != view.leastHourWidth()
        || leastDayHeight != view.leastDayHeight()
        || laneHeight != view.laneHeight()) {
      width = newWidth;
      height = newHeight;
      em = size;
      changes.add(Change.ARRANGEMENT);
      render(true);
    }
  }

  /**
   * @param styled whether the CSS pass is over: the chips that get another text now would be drawn
   *     once with the styles of the one before
   */
  private void render(boolean styled) {
    Set<Change> current = EnumSet.copyOf(changes);
    changes.clear();
    if (current.contains(Change.ARRANGEMENT)) {
      arrange();
      placeFrame();
      placeLanes(styled);
    }
    if (follow) {
      follow = false;
      bringCursorIntoView();
      // The bars have just told of their new values; they are drawn here.
      changes.remove(Change.SCROLL);
      current.add(Change.SCROLL);
    }
    if (current.contains(Change.ARRANGEMENT) || current.contains(Change.SCROLL)) {
      placeHours(styled);
    }
    if (current.contains(Change.ARRANGEMENT) || current.contains(Change.GESTURE)) {
      placeGhosts(styled);
      placeDrawing();
      placeNotice();
    }
    if (current.contains(Change.ARRANGEMENT)
        || current.contains(Change.NOW)
        || current.contains(Change.GESTURE)) {
      placeTimes();
    }
    markCursor();
    placeHandles();
    explain();
    if (current.contains(Change.GESTURE)) {
      // What the chip of the cursor says has changed.
      getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
    }
  }

  // --- Drawing ---------------------------------------------------------------

  /** Computes where everything is. The minute in the middle of the viewport stays there. */
  private void arrange() {
    double middle =
        opened ? geometry.hours().from() + (scrolled() + viewWidth / 2) / hourWidth * 60 : 0;
    double before = hourWidth;
    WeekLineView view = getSkinnable();
    leastHourWidth = view.leastHourWidth();
    leastDayHeight = view.leastDayHeight();
    laneHeight = view.laneHeight();

    int days = Math.max(1, model.days().size());
    top = Math.round(2.4 * em);
    double barHeight = Math.ceil(scrollBar.prefHeight(-1));
    viewHeight = Math.max(0, height - top - barHeight);
    double linesHeight = Math.max(viewHeight, days * leastDayHeight);
    boolean daysScroll = linesHeight > viewHeight;
    namesWidth = Math.round(5.8 * em);
    laneRight = namesWidth + Math.round(Math.clamp(0.13 * width, 6 * em, 10 * em));
    TimeGridModel.Hours day = model.hours();
    HourSpan span = day.span();
    boolean isEarlier = hasAny(span::isAfter);
    boolean isLater = hasAny(span::isBefore);
    // Only the number and an arrow where the hours need the room.
    double words = Math.round(7.5 * em);
    double hoursWithWords =
        width - laneRight - (isEarlier ? words : 0) - (isLater ? words : 0) - 2 * em;
    double edge =
        hoursWithWords >= view.hourWidth(0) * (day.end() - day.start())
            ? words
            : Math.round(2.8 * em);
    double earlierWidth = isEarlier ? edge : 0;
    laterWidth = isLater ? edge : 0;
    left = laneRight + earlierWidth;
    viewWidth =
        Math.max(1, width - left - laterWidth - (daysScroll ? Math.ceil(dayBar.prefWidth(-1)) : 0));
    // The names of the first and the last hour are whole: beside the others, or within the edges.
    double beside = span.isWholeDay() ? 2 * halfName() : 0;
    double fitting = Math.floor((viewWidth - beside) / Math.max(1, day.end() - day.start()));
    hourWidth = view.hourWidth(fitting);
    geometry = new WeekLineGeometry(linesHeight, days, hourWidth, span);

    // About four letters.
    int minimum = (int) Math.clamp(Math.ceil(2.5 * em / hourWidth * 60), 1, span.length());
    int laneLines = Math.max(1, (int) ((geometry.height(0) - GAP) / laneHeight));
    arrangements = model.days().stream().map(shown -> arranged(shown, minimum, laneLines)).toList();

    setRange(dayBar, linesHeight, viewHeight, leastDayHeight);
    setRange(scrollBar, geometry.width(), viewWidth, hourWidth);
    if (!opened && !model.days().isEmpty() && viewHeight > 0) {
      opened = true;
      OptionalInt present = opensAtNow();
      scrollTo(
          present.isPresent()
              ? geometry.x(present.getAsInt()) - viewWidth / 3
              : geometry.x(day.start() * 60) - halfName());
      bringDayIntoView(firstDay());
    } else if (before != hourWidth) {
      scrollTo(geometry.x(middle) - viewWidth / 2);
    } else {
      scrollTo(scrollBar.getValue());
    }
    scrollDaysTo(dayBar.getValue());
    changes.remove(Change.SCROLL);

    positions.clear();
    count = 0;
    for (int i = 0; i < arrangements.size(); i++) {
      for (Stop stop : arrangements.get(i).stops()) {
        int position = count++;
        for (GridItem item : stop.items()) {
          positions.put(new Spot(i, item), position);
        }
      }
    }
    GridCursor cursor = cursor();
    if (cursor.more() && stop().filter(Stop::more).isEmpty()) {
      // There is room now for what the "+N" stood for.
      view.follow(GridCursor.on(cursor.day().get(), cursor.item().get()));
    }
  }

  /** Whether some entry with a time is at a place, on any day. */
  private boolean hasAny(Predicate<DayPart<GridItem>> place) {
    return model.days().stream()
        .flatMap(day ->
            day.timed().stream()
                .flatMap(
                    item -> DayPart.of(item, day.date(), model.hours().defaultLength()).stream()))
        .anyMatch(place);
  }

  private void nameHours() {
    for (int hour = 0; hour < 24; hour++) {
      hourNames.get(hour).setText(words.time(new ClockTime(hour, 0), Optional.empty()));
    }
    // The last one is as wide as any; 10 may be wider than 11 on the clock of twelve hours.
    widestHour = hourNames.get(messages.dates().clock() == Clock.HOURS_12 ? 22 : 23);
  }

  /** Returns the minute of the day that it is, if the lines open there. */
  private OptionalInt opensAtNow() {
    LocalDateTime now = getSkinnable().nowProperty().get();
    return model.hours().look().openAt() == CalendarHours.OpenAt.NOW
            && dayOf(now.toLocalDate()) >= 0
        ? OptionalInt.of(now.getHour() * 60 + now.getMinute())
        : OptionalInt.empty();
  }

  /** The room that the name of an hour takes on each side of its line. */
  private double halfName() {
    return Math.ceil(widestHour.prefWidth(-1) / 2) + 4;
  }

  /** Where some entries are hidden, their "+N" takes a row of the line, and fewer are shown. */
  private DayArrangement arranged(GridDay shown, int minimum, int laneLines) {
    double room = geometry.height(0) - 2 * GAP;
    GridDay day = withRoomForTitles(shown);
    DayArrangement all = arranged(day, minimum, laneLines, room);
    return all.timed().overflows().isEmpty()
        ? all
        : arranged(day, minimum, laneLines, room - markHeight());
  }

  /**
   * Gives the reminders of the system, which take no time, a width along the hours for the circle
   * and some words, as far as the hours go.
   */
  private GridDay withRoomForTitles(GridDay day) {
    if (day.timed().stream().allMatch(item -> item.key().reminder().isEmpty())) {
      return day;
    }
    int wanted = (int) Math.ceil(9 * em / hourWidth * 60);
    LocalDateTime last = day.date().atStartOfDay().plusMinutes(geometry.hours().to());
    return new GridDay(
        day.date(),
        day.timed().stream()
            .map(item -> {
              if (item.key().reminder().isEmpty() || !item.start().isBefore(last)) {
                return item;
              }
              LocalDateTime end = item.start().plusMinutes(wanted);
              return TimedOccurrence.between(
                  item.key(), item.start(), end.isAfter(last) ? last : end);
            })
            .toList(),
        day.allDay(),
        day.deadlines());
  }

  private DayArrangement arranged(GridDay day, int minimum, int laneLines, double room) {
    int rows =
        (int) Math.clamp(Math.floor(room / rowHeight()), 1, model.hours().look().maxColumns());
    return DayArrangement.inOneLane(
        day,
        new LayoutLimits(model.hours().defaultLength(), minimum, rows, geometry.hours()),
        laneLines);
  }

  /** The least height of a bar, with the gap under it: one line of text. */
  private double rowHeight() {
    return 1.2 * em;
  }

  private double markHeight() {
    return Math.ceil(rowHeight());
  }

  private static void setRange(ScrollBar bar, double all, double seen, double unit) {
    double overflow = Math.max(0, all - seen);
    bar.setMax(overflow);
    bar.setVisibleAmount(seen <= 0 ? 0 : overflow * Math.max(seen / all, MIN_THUMB / seen));
    bar.setUnitIncrement(unit / 2);
    bar.setBlockIncrement(Math.max(unit, seen - unit));
    bar.setVisible(overflow > 0);
  }

  private void placeFrame() {
    int days = model.days().size();
    while (dayHeadings.size() < days) {
      DayHeading heading = new DayHeading(messages);
      dayHeadings.add(heading);
      side.getChildren().add(heading);
      // It is measured below, maybe before the next CSS pass.
      heading.applyCss();
      Region line = part("day-line");
      dayLines.add(line);
      back.getChildren().add(line);
      Region shade = part("weekend-shade");
      shades.add(shade);
      back.getChildren().addFirst(shade);
    }
    double wide = left + viewWidth + laterWidth;
    todayLine.setVisible(false);
    for (int i = 0; i < dayHeadings.size(); i++) {
      boolean used = i < days;
      dayHeadings.get(i).setVisible(used);
      dayLines.get(i).setVisible(used);
      shades.get(i).setVisible(used && model.isShaded(model.days().get(i)));
      if (used) {
        GridDay day = model.days().get(i);
        double y = geometry.y(i);
        shades.get(i).resizeRelocate(0, y, wide, geometry.height(i) - 1);
        dayHeadings.get(i).show(day, model.today());
        dayHeadings.get(i).resizeRelocate(0, y, namesWidth, geometry.height(i));
        // Under its day: the ruler is over the first one.
        dayLines.get(i).resizeRelocate(0, geometry.y(i + 1) - 1, wide, 1);
        // Among several days only: a lone one is the whole height.
        if (day.date().equals(model.today()) && days > 1) {
          todayLine.setVisible(true);
          todayLine.resizeRelocate(0, y, wide, geometry.height(i) - 1);
        }
      }
    }
    chooseHeadings();
    place(backView, 0, top, wide, viewHeight);
    place(sideView, 0, top, left, viewHeight);
    place(scaleView, left, 0, viewWidth, top);
    place(viewport, left, top, viewWidth, viewHeight);
    laterView.setVisible(laterWidth > 0);
    place(laterView, left + viewWidth, top, laterWidth, viewHeight);
    earlierLane.resizeRelocate(laneRight, 0, left - laneRight, geometry.height());
    lanes.resizeRelocate(namesWidth, 0, laneRight - namesWidth, geometry.height());
    double barHeight = Math.ceil(scrollBar.prefHeight(-1));
    scrollBar.resizeRelocate(left, height - barHeight, viewWidth, barHeight);
    dayBar.resizeRelocate(wide, top, Math.max(0, width - wide), viewHeight);
    scaleLine.resizeRelocate(0, top - 1, width, 1);
    sideLine.resizeRelocate(laneRight - 1, top, 1, viewHeight);

    double nameHeight = Math.ceil(laneName.prefHeight(-1));
    double nameTop = nameTop(nameHeight);
    laneName.resizeRelocate(
        namesWidth + GAP + 1, nameTop, Math.max(0, laneRight - namesWidth - GAP - 1), nameHeight);
    laneName.setVisible(!model.days().isEmpty());
    double high = geometry.height();
    early.setVisible(model.hours().look().shadeOutside());
    late.setVisible(model.hours().look().shadeOutside());
    early.resizeRelocate(0, 0, geometry.x(model.hours().start() * 60), high);
    double end = geometry.x(model.hours().end() * 60);
    late.resizeRelocate(end, 0, geometry.width() - end, high);
    for (int hour = 0; hour < 24; hour++) {
      double x = geometry.x(hour * 60);
      HourSpan span = geometry.hours();
      // None where the hours begin and end anyway.
      boolean inside = hour * 60 > span.from() && hour * 60 < span.to();
      hourLines.get(hour).setVisible(inside);
      ticks.get(2 * hour).setVisible(inside);
      ticks.get(2 * hour + 1).setVisible(hour * 60 >= span.from() && hour * 60 < span.to());
      hourLines.get(hour).resizeRelocate(x, 0, 1, high);
      ticks.get(2 * hour).resizeRelocate(x, top - 7, 1, 6);
      ticks.get(2 * hour + 1).resizeRelocate(geometry.x(hour * 60 + 30), top - 4, 1, 3);
      Label name = hourNames.get(hour);
      double nameWidth = Math.ceil(name.prefWidth(-1));
      double nameX = x - Math.round(nameWidth / 2);
      if (!span.isWholeDay()) {
        // Those at the edges are whole.
        nameX = Math.clamp(nameX, 0, Math.max(0, geometry.width() - nameWidth));
      }
      name.resizeRelocate(nameX, nameTop, nameWidth, nameHeight);
    }
  }

  /** Over the marks of the hours. */
  private double nameTop(double nameHeight) {
    return Math.max(0, Math.round((top - 7 - nameHeight) / 2));
  }

  /** The same form for all the days: the longest that fits everywhere. */
  private void chooseHeadings() {
    int days = model.days().size();
    for (DayHeading.Form form : List.of(DayHeading.Form.SHORT, DayHeading.Form.NUMBER)) {
      boolean fits = true;
      for (int i = 0; i < days; i++) {
        fits &= dayHeadings.get(i).use(form, namesWidth);
      }
      if (fits) {
        return;
      }
    }
  }

  private void placeLanes(boolean styled) {
    laneChips.begin();
    earlierMarks.begin();
    laterMarks.begin();
    double chipWidth = laneRight - namesWidth - 2 * GAP;
    for (int i = 0; i < arrangements.size(); i++) {
      for (Stop stop : arrangements.get(i).stops()) {
        if (stop.place() == Place.EARLIER) {
          placeOutside(earlierMarks, i, stop, left - laneRight);
        } else if (stop.place() == Place.LATER) {
          placeOutside(laterMarks, i, stop, laterWidth);
        }
        if (stop.place() != Place.ALL_DAY && stop.place() != Place.DEADLINES) {
          continue;
        }
        double y = laneY(i, stop.at());
        if (stop.more()) {
          laneChips.more(i, stop.items(), GAP, y, chipWidth, laneHeight - 2);
        } else {
          laneChips.want(
              new Spot(i, stop.first()),
              Look.whole(stop.place()),
              GAP,
              y,
              chipWidth,
              laneHeight - 2);
        }
      }
    }
    laneChips.end(styled);
    earlierMarks.end(styled);
    laterMarks.end(styled);
  }

  /** Puts the number of what is before or after the hours of a day beside them. */
  private void placeOutside(ChipPool pool, int day, Stop stop, double wide) {
    double high = laneHeight - 2;
    double y = geometry.y(day) + Math.round((geometry.height(day) - 1 - high) / 2);
    pool.more(day, stop.items(), stop.place(), 2, y, Math.max(0, wide - 4), high);
  }

  /** The lines of a lane are in the middle of the line of their day. */
  private double laneY(int day, int line) {
    double used = Math.max(1, arrangements.get(day).allDay().lines()) * laneHeight;
    double first = Math.max(1, (geometry.height(day) - 1 - used) / 2);
    return geometry.y(day) + Math.round(first) + 1 + line * laneHeight;
  }

  /** Draws the entries of the hours and days in sight. */
  private void placeHours(boolean styled) {
    double from = scrolled();
    double to = from + viewWidth;
    double above = daysScrolled();
    back.resizeRelocate(0, -above, left + viewWidth + laterWidth, geometry.height());
    laterLane.resizeRelocate(0, -above, laterWidth, geometry.height());
    side.resizeRelocate(0, -above, left, geometry.height());
    scale.resizeRelocate(-from, 0, geometry.width(), top);
    hours.resizeRelocate(-from, -above, geometry.width(), geometry.height());
    chips.begin();
    for (int i = 0; i < arrangements.size(); i++) {
      DayArrangement day = arrangements.get(i);
      double y = geometry.y(i);
      if (y + geometry.height(i) <= above || y >= above + viewHeight) {
        continue;
      }
      List<Overflow<GridItem>> overflows = day.timed().overflows();
      double room = barRoom(i) - (overflows.isEmpty() ? 0 : markHeight());
      for (Placement<GridItem> placed : day.timed().placements()) {
        double start = geometry.x(placed.from());
        double end = geometry.x(placed.to());
        if (end <= from || start >= to) {
          continue;
        }
        DayPart<GridItem> part = placed.part();
        Span row = row(room, placed.column(), placed.span(), placed.columns());
        if (part.key().reminder().isPresent()) {
          row = oneLine(row);
        }
        chips.want(
            new Spot(i, part.key()),
            Look.of(part, geometry.hours()),
            time(part),
            start + 1,
            y + GAP + row.from(),
            Math.max(1, end - start - 1),
            Math.max(1, row.length() - 1));
      }
      double markWidth = Math.round(2.4 * em);
      for (Overflow<GridItem> overflow : overflows) {
        double start = geometry.x(overflow.from()) + 1;
        double end = geometry.x(overflow.to());
        if (end <= from || start >= to) {
          continue;
        }
        // It stays in sight as long as what it stands for.
        double at = Math.max(start, Math.min(from + 2, end - markWidth));
        chips.more(i, overflow.keys(), at, y + GAP + room, markWidth, markHeight() - 1);
      }
    }
    chips.end(styled);
  }

  /** The height of a line that is for its bars. */
  private double barRoom(int day) {
    return geometry.height(day) - 1 - 2 * GAP;
  }

  /** A reminder of the system is one line high, in the middle of the room that it has. */
  private Span oneLine(Span row) {
    double high = Math.min(row.length(), laneHeight - 1);
    return new Span(row.from() + Math.round((row.length() - high) / 2), high);
  }

  /** A bar that is alone is not as high as its line, however high that is. */
  private Span row(double room, int column, int span, int columns) {
    double most = Math.max(rowHeight(), Math.min(3.4 * em, room - (columns == 1 ? 4 : 0)));
    return WeekLineGeometry.rows(room, most, column, span, columns);
  }

  /**
   * A bar names its start, where it has room; its place says its end. One that is cut by the hours
   * shown says what is not seen.
   */
  private String time(DayPart<GridItem> part) {
    if (!part.key().showsTime()) {
      return "";
    }
    boolean before = geometry.hours().cutsStart(part);
    boolean after = geometry.hours().cutsEnd(part);
    if (before || after) {
      // Its place does not say when it begins and ends; in a short bar, the end that is not seen.
      boolean isLong = geometry.x(part.end()) - geometry.x(part.start()) > 8 * em;
      return isLong || before && after || part.continuesBefore() || part.continuesAfter()
          ? part.key().shownTime()
          : before ? time(part.start()) : "–" + time(part.end());
    }
    return !part.continuesBefore() && part.start() < DayPart.DAY_MINUTES ? time(part.start()) : "";
  }

  private String time(int minute) {
    return words.time(new ClockTime(minute / 60, minute % 60), Optional.empty());
  }

  /** Draws the line of now and the times over the hours. The names that they cover give way. */
  private void placeTimes() {
    LocalDateTime now = getSkinnable().nowProperty().get();
    int minute = now.getHour() * 60 + now.getMinute();
    HourSpan span = geometry.hours();
    boolean shown =
        model.hours().look().showNow()
            && dayOf(now.toLocalDate()) >= 0
            && minute >= span.from()
            && minute < span.to();
    nowLine.setVisible(shown);
    nowTime.setVisible(shown);
    if (shown) {
      nowLine.resizeRelocate(geometry.x(minute), 0, 2, geometry.height());
      nowTime.setText(time(minute));
      placeTime(nowTime, geometry.x(minute) + 1);
    }
    Optional<DateGestures.Ghost> held =
        gestures.ghosts().stream()
            .filter(ghost -> !ghost.writing() && ghost.place() == Place.HOURS)
            .findFirst();
    Optional<Slot> slot = Optional.ofNullable(drawn).or(() -> held.map(DateGestures.Ghost::slot));
    heldTime.setVisible(slot.isPresent());
    if (slot.isPresent()) {
      LocalDateTime start = slot.get().start();
      int from = start.getHour() * 60 + start.getMinute();
      heldTime.setText(drawn != null ? timeOf(drawn.when()) : held.orElseThrow().shown().time());
      long length =
          ChronoUnit.MINUTES.between(start, slot.get().shownEnd(model.hours().defaultLength()));
      placeTime(heldTime, geometry.x(from + Math.min(length, DayPart.DAY_MINUTES - from) / 2.0));
    }
    int every = (int) Math.ceil(2 * halfName() / hourWidth);
    double free = Double.NEGATIVE_INFINITY;
    for (int hour = 0; hour < 24; hour++) {
      Label name = hourNames.get(hour);
      name.setVisible(
          hour > 0
              && hour % every == 0
              && hour * 60 >= span.from()
              && hour * 60 <= span.to()
              // One at an edge is not in the middle of its line.
              && name.getLayoutX() >= free
              && Stream.of(nowTime, heldTime)
                  .noneMatch(time ->
                      time.isVisible()
                          && time.getLayoutX() < name.getLayoutX() + name.getWidth()
                          && time.getLayoutX() + time.getWidth() > name.getLayoutX()));
      if (name.isVisible()) {
        free = name.getLayoutX() + name.getWidth();
      }
    }
  }

  private String timeOf(When when) {
    return words.time(when.start().orElseThrow(), when.end());
  }

  private void placeTime(Label time, double middle) {
    time.applyCss();
    double wide = Math.ceil(time.prefWidth(-1));
    double high = Math.ceil(time.prefHeight(-1));
    double x = Math.clamp(middle - wide / 2, 0, Math.max(0, geometry.width() - wide));
    time.resizeRelocate(Math.round(x), nameTop(high), wide, high);
  }

  /** Draws what is moved over the rest, as if it were alone on its day. */
  private void placeGhosts(boolean styled) {
    int inHours = 0;
    int inLanes = 0;
    for (DateGestures.Ghost ghost : gestures.ghosts()) {
      for (int i = 0; i < arrangements.size(); i++) {
        LocalDate date = model.days().get(i).date();
        if (ghost.place() != Place.HOURS) {
          if (ghost.slot().start().toLocalDate().equals(date)) {
            EntryChip chip = ghost(laneGhosts, inLanes++, lanes);
            chip.show(ghost.shown(), ghost.place());
            double chipWidth = laneRight - namesWidth - 2 * GAP;
            double y = Math.min(laneY(i, lineOf(ghost)), geometry.y(i + 1) - laneHeight);
            place(chip, ghost, GAP, y, chipWidth, laneHeight - 2, styled);
          }
          continue;
        }
        Optional<DayPart<GridItem>> part =
            DayPart.of(
                new TimedOccurrence<>(ghost.shown(), ghost.slot().start(), ghost.slot().end()),
                date,
                model.hours().defaultLength());
        if (part.isPresent()) {
          EntryChip chip = ghost(hourGhosts, inHours++, hours);
          chip.show(
              ghost.shown(),
              Place.HOURS,
              EntryChip.Beyond.before(part.get(), geometry.hours()),
              EntryChip.Beyond.after(part.get(), geometry.hours()));
          // The ruler says the time of what is held.
          chip.showTime(ghost.writing() ? time(part.get()) : "");
          double x = geometry.x(part.get().start());
          double chipWidth = Math.max(Math.ceil(2.5 * em), geometry.x(part.get().end()) - x) - 1;
          x = Math.min(x, geometry.width() - chipWidth - 1);
          Span row = row(barRoom(i), 0, 1, 1);
          place(
              chip,
              ghost,
              x + 1,
              geometry.y(i) + GAP + row.from(),
              chipWidth,
              row.length() - 1,
              styled);
        }
      }
    }
    hideFrom(hourGhosts, inHours);
    hideFrom(laneGhosts, inLanes);
  }

  private void placeDrawing() {
    int day = drawn == null ? -1 : dayOf(drawn.start().toLocalDate());
    drawing.setVisible(day >= 0);
    if (day < 0) {
      return;
    }
    When when = drawn.when();
    double x = geometry.x(when.start().orElseThrow().toMinutes());
    double wide = geometry.x(drawn.endMinutes()) - x - 1;
    drawing.setText(timeOf(when));
    if (drawing.prefWidth(-1) > wide) {
      // The ruler says it.
      drawing.setText("");
    }
    Span row = row(barRoom(day), 0, 1, 1);
    drawing.resizeRelocate(
        x + 1, geometry.y(day) + GAP + row.from(), Math.max(1, wide), row.length() - 1);
  }

  private int dayOf(LocalDate date) {
    return model.days().stream().map(GridDay::date).toList().indexOf(date);
  }

  private EntryChip ghost(List<EntryChip> ghosts, int index, Pane parent) {
    if (index == ghosts.size()) {
      EntryChip chip = EntryChip.onLine(messages, false);
      chip.getStyleClass().add("chip-ghost");
      chip.setMouseTransparent(true);
      chip.setViewOrder(-0.5);
      ghosts.add(chip);
      parent.getChildren().add(chip);
    }
    return ghosts.get(index);
  }

  private void place(
      EntryChip chip,
      DateGestures.Ghost ghost,
      double x,
      double y,
      double chipWidth,
      double chipHeight,
      boolean styled) {
    chip.markWriting(ghost.writing());
    chip.mark(cursor().item().filter(item -> item == ghost.origin()).isPresent(), -1);
    chip.place(x, y, chipWidth, chipHeight);
    chip.setVisible(true);
    if (styled) {
      chip.applyCss();
    }
  }

  private static void hideFrom(List<EntryChip> ghosts, int used) {
    ghosts.subList(used, ghosts.size()).forEach(chip -> chip.setVisible(false));
  }

  /** What is moved in the lane stays at its height. */
  private int lineOf(DateGestures.Ghost ghost) {
    return arrangements.stream()
        .flatMap(day -> day.stopOf(ghost.origin()).stream())
        .mapToInt(Stop::at)
        .findFirst()
        .orElse(0);
  }

  /** At the bottom, over the hours: it takes no room from them, and nothing moves. */
  private void placeNotice() {
    DateGestures.Notice told = gestures.noticeProperty().get();
    notice.setText(told.text());
    notice.setVisible(!told.text().isEmpty());
    if (notice.isVisible()) {
      notice.applyCss();
      double most = Math.max(1, Math.min(width - 2 * GAP, 40 * em));
      double noticeWidth = Math.min(most, Math.ceil(notice.prefWidth(-1)));
      double noticeHeight = Math.ceil(notice.prefHeight(noticeWidth));
      notice.resizeRelocate(
          Math.round((width - noticeWidth) / 2),
          Math.max(0, height - noticeHeight - scrollBar.getHeight() - 6),
          noticeWidth,
          noticeHeight);
    }
  }

  private double scrolled() {
    return Math.round(scrollBar.getValue());
  }

  private double daysScrolled() {
    return Math.round(dayBar.getValue());
  }

  private void scrollTo(double x) {
    // Fractions are kept, as a trackpad sends less than a pixel at a time.
    scrollBar.setValue(Math.clamp(x, 0, scrollBar.getMax()));
  }

  private void scrollDaysTo(double y) {
    dayBar.setValue(Math.clamp(y, 0, dayBar.getMax()));
  }

  /** Returns how many times a chip was given another text so far. */
  int bindings() {
    return chips.bindings() + laneChips.bindings();
  }

  /** Returns the width of an hour as it is now. */
  double hourWidth() {
    return hourWidth;
  }

  // --- The cursor ------------------------------------------------------------

  /** The hours are named once, and the days with each model. */
  private void datesChanged() {
    modelChanged();
    nameHours();
  }

  private void modelChanged() {
    TimeGridModel.Hours before = model.hours();
    model = getSkinnable().modelProperty().get();
    // Who chooses another place to open at, or other hours, sees it at once.
    opened &=
        model.hours().look().openAt() == before.look().openAt()
            && model.hours().span().equals(before.span());
    words = new DateWords(messages, model.today());
    // Until the next pulse, keys and clicks find no days rather than those of the last model.
    arrangements = List.of();
    press = null;
    if (!gestures.isHolding() && (drawn == null || dayOf(drawn.start().toLocalDate()) < 0)) {
      release();
    }
    menu.hide();
    changed(Change.ARRANGEMENT);
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.ITEM_COUNT);
  }

  private void cursorChanged() {
    changed(Change.CURSOR);
    follow |= !getSkinnable().isFollowing();
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED_ITEMS);
  }

  private GridCursor cursor() {
    return getSkinnable().selectionProperty().get();
  }

  /** Returns the index of the day of the cursor, or -1. */
  private int day() {
    return arrangements.isEmpty() ? -1 : cursor().day().map(this::dayOf).orElse(-1);
  }

  /** Returns the chip or the "+N" of the cursor. */
  private Optional<Stop> stop() {
    int day = day();
    return day < 0 ? Optional.empty() : cursor().item().flatMap(arrangements.get(day)::stopOf);
  }

  private void markCursor() {
    GridCursor cursor = cursor();
    chips.mark(cursor, positions, gestures::isAway);
    laneChips.mark(cursor, positions, gestures::isAway);
    earlierMarks.mark(cursor, positions, gestures::isAway);
    laterMarks.mark(cursor, positions, gestures::isAway);
    int day = day();
    for (int i = 0; i < dayHeadings.size(); i++) {
      dayHeadings.get(i).mark(i == day && cursor.item().isEmpty());
    }
  }

  private void placeHandles() {
    EntryChip chip = node().orElse(null) instanceof EntryChip shown ? shown : null;
    List<DateGestures.Part> edges =
        chip == null || chip.where() != Place.HOURS || gestures.isHolding()
            ? List.of()
            : gestures.edges(chip.item());
    startHandle.setVisible(edges.contains(DateGestures.Part.START) && !chip.continuesBefore());
    endHandle.setVisible(edges.contains(DateGestures.Part.END) && !chip.continuesAfter());
    if (startHandle.isVisible() || endHandle.isVisible()) {
      double high = Math.min(HANDLE_HEIGHT, chip.getHeight());
      double y = chip.getLayoutY() + Math.round((chip.getHeight() - high) / 2);
      double x = chip.getLayoutX() - HANDLE_WIDTH / 2;
      startHandle.resizeRelocate(x, y, HANDLE_WIDTH, high);
      endHandle.resizeRelocate(x + chip.getWidth(), y, HANDLE_WIDTH, high);
    }
  }

  private void bringCursorIntoView() {
    int day = day();
    if (day >= 0) {
      bringDayIntoView(day);
    }
    stop()
        .filter(stop -> stop.place() == Place.HOURS)
        .ifPresent(stop -> bringIntoView(stop.at(), stop.to()));
  }

  private void bringIntoView(double fromMinute, double toMinute) {
    double from = geometry.x(fromMinute);
    double to = geometry.x(toMinute) + 1;
    if (from < scrolled() || to - from > viewWidth) {
      scrollTo(from);
    } else if (to > scrolled() + viewWidth) {
      scrollTo(to - viewWidth);
    }
  }

  private void bringDayIntoView(int day) {
    double from = geometry.y(day);
    double to = geometry.y(day + 1);
    if (from < daysScrolled()) {
      scrollDaysTo(from);
    } else if (to > daysScrolled() + viewHeight) {
      scrollDaysTo(to - viewHeight);
    }
  }

  /** Goes to an entry of a day, to the day itself before the first one. */
  private void goTo(int day, int position) {
    LocalDate date = model.days().get(day).date();
    List<Stop> stops = arrangements.get(day).stops();
    getSkinnable()
        .moveTo(
            position < 0 || stops.isEmpty()
                ? GridCursor.on(date)
                : GridCursor.on(date, stops.get(Math.min(position, stops.size() - 1))));
  }

  /** The day at which the keyboard starts: today if it is there. */
  private int firstDay() {
    return Math.max(0, dayOf(model.today()));
  }

  private void moveInDay(int step) {
    int day = day();
    int position = stop().map(arrangements.get(Math.max(0, day)).stops()::indexOf).orElse(-1);
    goTo(day < 0 ? firstDay() : day, position + step);
  }

  private void moveToDay(int step) {
    int day = day();
    if (day < 0) {
      goTo(firstDay(), -1);
      return;
    }
    int next = Math.clamp(day + step, 0, arrangements.size() - 1);
    if (next != day) {
      LocalDate date = model.days().get(next).date();
      getSkinnable()
          .moveTo(
              stop()
                  .flatMap(arrangements.get(next)::beside)
                  .map(stop -> GridCursor.on(date, stop))
                  .orElseGet(() -> GridCursor.on(date)));
    }
  }

  // --- Keyboard --------------------------------------------------------------

  private void keyPressed(KeyEvent event) {
    if (event.getCode() == KeyCode.ESCAPE) {
      boolean held = press != null || blank != null || reach != null || gestures.isHolding();
      release();
      gestures.cancel();
      if (gestures.clearNotice() || held) {
        event.consume();
      }
      return;
    }
    if (event.getCode() == KeyCode.ALT && !gestures.isHoldingWithKeys()) {
      fine = true;
      followPointer();
      return;
    }
    if (arrangements.isEmpty()) {
      return;
    }
    if (reach != null || startsReach(event)) {
      if (!event.isShortcutDown() && reachByKey(event)) {
        event.consume();
      }
      return;
    }
    if (event.isAltDown()) {
      moveByKey(event);
      return;
    }
    if (gestures.isHolding() || drawn != null) {
      // The pointer holds an entry, which stays selected, or draws one.
      event.consume();
      return;
    }
    if (!event.getCode().isModifierKey()) {
      gestures.clearNotice();
    }
    boolean ends = event.isShortcutDown();
    switch (event.getCode()) {
      case LEFT -> moveInDay(-1);
      case RIGHT -> moveInDay(1);
      case UP -> moveToDay(ends ? -arrangements.size() : -1);
      case DOWN -> moveToDay(ends ? arrangements.size() : 1);
      case HOME -> goTo(Math.max(0, ends ? 0 : day()), 0);
      case END -> goTo(ends ? arrangements.size() - 1 : Math.max(0, day()), Integer.MAX_VALUE);
      case PAGE_UP -> scrollTo(scrollBar.getValue() - scrollBar.getBlockIncrement());
      case PAGE_DOWN -> scrollTo(scrollBar.getValue() + scrollBar.getBlockIncrement());
      case ENTER -> {
        if (ends || stop().isEmpty()) {
          return;
        }
        open(stop().get());
      }
      case PLUS, EQUALS, ADD, MINUS, SUBTRACT, DIGIT0, NUMPAD0 -> {
        // Without Command, the character says it, whatever the keyboard.
        if (!ends) {
          return;
        }
        switch (event.getCode()) {
          case PLUS, EQUALS, ADD -> getSkinnable().zoomIn();
          case MINUS, SUBTRACT -> getSkinnable().zoomOut();
          default -> getSkinnable().resetZoom();
        }
      }
      default -> {
        return;
      }
    }
    event.consume();
  }

  // --- A new entry with the keyboard -----------------------------------------

  private boolean startsReach(KeyEvent event) {
    return event.isShiftDown()
        && !event.isAltDown()
        && !event.isShortcutDown()
        && (event.getCode() == KeyCode.LEFT || event.getCode() == KeyCode.RIGHT)
        && drawn == null
        && !gestures.isHolding()
        && getSkinnable().onCreate().isPresent();
  }

  /**
   * Draws the range of a new entry: Shift with Left and Right moves one edge, the arrows alone the
   * whole range, Page Up and Down do so by an hour. Returns whether the key was for it.
   */
  private boolean reachByKey(KeyEvent event) {
    if (event.isAltDown()) {
      return true;
    }
    if (reach == null) {
      if (day() < 0) {
        goTo(firstDay(), -1);
      }
      LocalDate day = model.days().get(day()).date();
      gestures.clearNotice();
      int start = reachStart(day);
      DrawnReach first = new DrawnReach(day, start, start).extended(minutes(event), step(), span());
      show(first.head() == start ? first.extended(step(), step(), span()) : first);
      return true;
    }
    switch (event.getCode()) {
      case LEFT, RIGHT, PAGE_UP, PAGE_DOWN ->
          show(
              event.isShiftDown()
                  ? reach.extended(minutes(event), step(), span())
                  : reach.moved(minutes(event), span()));
      case UP, DOWN -> {
        int step = event.getCode() == KeyCode.UP ? -1 : 1;
        int next = Math.clamp(dayOf(reach.day()) + step, 0, arrangements.size() - 1);
        LocalDate day = model.days().get(next).date();
        getSkinnable().moveTo(GridCursor.on(day));
        show(reach.on(day));
      }
      case ENTER -> {
        When when = drawn.when();
        release();
        create(when);
      }
      default -> {
        return false;
      }
    }
    return true;
  }

  private HourSpan span() {
    return model.hours().span();
  }

  /** The step of the keys, in minutes. */
  private int step() {
    return model.hours().step(false);
  }

  private int minutes(KeyEvent event) {
    return switch (event.getCode()) {
      case LEFT -> -step();
      case PAGE_UP -> -60;
      case PAGE_DOWN -> 60;
      default -> step();
    };
  }

  /**
   * Returns the minute at which the keyboard begins to draw, as a day has no place among the hours:
   * the start of the selected entry, else now, else the first whole hour, the last two if they are
   * in sight.
   */
  private int reachStart(LocalDate day) {
    Optional<Stop> entry = stop().filter(stop -> stop.place() == Place.HOURS);
    double first = geometry.minuteAt(scrolled());
    int minute = Math.min((int) Math.ceil(first / 60) * 60, span().to() - 60);
    LocalDateTime now = getSkinnable().nowProperty().get();
    int present = now.getHour() * 60 + now.getMinute();
    if (entry.isPresent()) {
      minute = entry.get().at();
    } else if (now.toLocalDate().equals(day)
        && present >= first
        && present < geometry.minuteAt(scrolled() + viewWidth)) {
      minute = present;
    }
    return Math.clamp(minute - minute % step(), span().from(), span().to() - step());
  }

  /** Shows a range that the keyboard draws, and says it. */
  private void show(DrawnReach value) {
    reach = value;
    drawn = value.slot();
    String told =
        messages.text("calendar.draw.range", words.full(value.day()), timeOf(drawn.when()));
    drawing.setAccessibleText(told);
    gestures.tell(told);
    boolean before = value.head() < value.anchor();
    bringIntoView(
        before ? value.head() : value.head() - step(),
        before ? value.head() + step() : value.head());
    changed(Change.GESTURE);
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
  }

  /** Several steps are one change, which is made when Alt is released. */
  private void moveByKey(KeyEvent event) {
    boolean alongDays = event.getCode() == KeyCode.UP || event.getCode() == KeyCode.DOWN;
    boolean alongHours = event.getCode() == KeyCode.LEFT || event.getCode() == KeyCode.RIGHT;
    Optional<Stop> stop = stop().filter(at -> !at.more());
    if (!alongHours && !alongDays
        || alongDays && event.isShiftDown()
        || event.isShortcutDown()
        || event.isControlDown()
        || event.isMetaDown()
        || !gestures.isEnabled()
        || stop.isEmpty()) {
      return;
    }
    event.consume();
    if (!gestures.isHoldingWithKeys()) {
      LocalDate day = model.days().get(day()).date();
      if (gestures.isHolding()
          || !gestures.take(
              stop.get().first(), stop.get().place(), day, DateGestures.Part.WHOLE, true)) {
        return;
      }
    }
    int direction = event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.RIGHT ? 1 : -1;
    if (alongDays) {
      gestures.stepDays(direction);
    } else {
      gestures.stepTime(direction, event.isShiftDown());
    }
    GridItem held = stop.get().first();
    gestures.ghosts().stream()
        .filter(ghost -> ghost.origin() == held)
        .findFirst()
        .ifPresent(ghost -> {
          LocalDateTime start = ghost.slot().start();
          int day = dayOf(start.toLocalDate());
          if (day >= 0) {
            bringDayIntoView(day);
          }
          if (alongHours) {
            int from = start.getHour() * 60 + start.getMinute();
            long length =
                ChronoUnit.MINUTES.between(
                    start, ghost.slot().shownEnd(model.hours().defaultLength()));
            bringIntoView(from, Math.min(from + length, DayPart.DAY_MINUTES));
          }
        });
  }

  private void keyReleased(KeyEvent event) {
    if (event.getCode() == KeyCode.ALT) {
      fine = false;
      if (gestures.isHoldingWithKeys()) {
        gestures.drop();
      } else {
        followPointer();
      }
    }
  }

  /** The release of Alt goes elsewhere now: what the keyboard holds would stay held. */
  private void focusChanged() {
    if (!getSkinnable().isFocused() && gestures.isHoldingWithKeys()) {
      gestures.cancel();
      gestures.clearNotice();
    }
    if (!getSkinnable().isFocused() && reach != null) {
      release();
    }
  }

  private void keyTyped(KeyEvent event) {
    if (event.isShortcutDown() || event.isControlDown() || event.isMetaDown()) {
      return;
    }
    switch (event.getCharacter()) {
      case "+", "=" -> getSkinnable().zoomIn();
      case "-" -> getSkinnable().zoomOut();
      case "0" -> getSkinnable().resetZoom();
      default -> {
        return;
      }
    }
    event.consume();
  }

  // --- Pointer ---------------------------------------------------------------

  private void pressed(MouseEvent event) {
    getSkinnable().requestFocus();
    menu.hide();
    if (reach != null) {
      release();
    }
    if (drawn != null || gestures.isHolding() && !gestures.isHoldingWithKeys()) {
      // Another button, while an entry is dragged or drawn.
      return;
    }
    gestures.cancel();
    gestures.clearNotice();
    press = null;
    blank = null;
    if (event.getButton() != MouseButton.PRIMARY || !isOnDays(event)) {
      return;
    }
    LocalDate day = dateAt(event.getY());
    EntryChip chip = chipAt(event);
    MoreMark mark = ancestor(event, MoreMark.class);
    if (chip != null) {
      getSkinnable().moveTo(GridCursor.on(day, chip.item()));
      if (isFlag(chip)) {
        blank = new Blank(day, event.getX(), event.getY(), minuteAt(event.getX()));
        return;
      }
      press =
          new Press(
              chip.item(),
              chip.where(),
              day,
              partAt(chip, event),
              event.getX(),
              event.getY(),
              minuteAt(event.getX()));
    } else if (mark != null) {
      getSkinnable()
          .moveTo(new GridCursor(Optional.of(day), Optional.of(mark.items().getFirst()), true));
    } else {
      getSkinnable().moveTo(GridCursor.on(day));
      if (isInHours(event) && getSkinnable().onCreate().isPresent()) {
        blank = new Blank(day, event.getX(), event.getY(), minuteAt(event.getX()));
      }
    }
  }

  /**
   * Whether a chip is a reminder of the system in the hours, which takes no time: a range can be
   * drawn from there as from the empty place under it.
   */
  private boolean isFlag(EntryChip chip) {
    return chip.where() == Place.HOURS
        && chip.item().reminder().isPresent()
        && getSkinnable().onCreate().isPresent();
  }

  /** The names of the hours and the scroll bars belong to no day. */
  private boolean isOnDays(MouseEvent event) {
    return !arrangements.isEmpty() && isOnDays(event.getX(), event.getY());
  }

  private boolean isOnDays(double x, double y) {
    return x >= 0 && x < left + viewWidth + laterWidth && y >= top && y < top + viewHeight;
  }

  /** Between the numbers at both sides, which stand for no time. */
  private boolean isInHours(MouseEvent event) {
    return event.getX() >= left && event.getX() < left + viewWidth;
  }

  private LocalDate dateAt(double y) {
    double inside = Math.clamp(y - top, 0, viewHeight) + daysScrolled();
    return model.days().get(geometry.dayAt(inside)).date();
  }

  private void clicked(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY
        || !event.isStillSincePress()
        || arrangements.isEmpty()) {
      return;
    }
    EntryChip chip = chipAt(event);
    MoreMark mark = ancestor(event, MoreMark.class);
    if (chip != null && event.getClickCount() == chip.item().clicks(model.hours().gestures())) {
      getSkinnable().emit(chip.item().open());
    } else if (mark != null) {
      showHidden(mark);
    } else if (chip == null
        && event.getClickCount() == 2
        && model.hours().gestures().doubleClickCreates()
        && isOnDays(event)
        && (event.getX() < laneRight || isInHours(event))) {
      LocalDate day = dateAt(event.getY());
      create(
          event.getX() >= left
              ? model.hours().entryAt(day, minuteAt(event.getX()))
              : When.day(OrgDate.of(day)));
    }
  }

  /**
   * What to do with an entry is chosen on its chip, which is selected first, or on the selected.
   */
  private void menuRequested(ContextMenuEvent event) {
    if (gestures.isHolding() || drawn != null) {
      return;
    }
    if (!event.isKeyboardTrigger()) {
      EntryChip chip = chipAt(event);
      if (chip == null) {
        return;
      }
      getSkinnable().moveTo(GridCursor.on(dateAt(event.getY()), chip.item()));
    }
    GridCursor cursor = cursor();
    if (!cursor.more() && cursor.item().isPresent()) {
      getSkinnable().emit(cursor.item().get().menu());
      event.consume();
    }
  }

  private void create(When when) {
    getSkinnable().onCreate().ifPresent(action -> action.accept(when));
  }

  /** The edges that resize an entry show it. */
  private void pointed(MouseEvent event) {
    EntryChip chip = chipAt(event);
    boolean edge = chip != null && partAt(chip, event) != DateGestures.Part.WHOLE;
    getSkinnable().setCursor(edge ? Cursor.H_RESIZE : null);
  }

  /** Returns the chip under the pointer; a handle is a part of the selected one. */
  private EntryChip chipAt(Event event) {
    if (event.getTarget() == startHandle || event.getTarget() == endHandle) {
      return node().orElse(null) instanceof EntryChip chip ? chip : null;
    }
    return ancestor(event, EntryChip.class);
  }

  /** Returns what a drag from there would hold. */
  private DateGestures.Part partAt(EntryChip chip, MouseEvent event) {
    if (chip.where() != Place.HOURS) {
      return DateGestures.Part.WHOLE;
    }
    double x = chip.sceneToLocal(event.getSceneX(), event.getSceneY()).getX();
    double zone = Math.min(EDGE, chip.getWidth() / 4);
    DateGestures.Part part =
        x < zone && !chip.continuesBefore()
            ? DateGestures.Part.START
            : x >= chip.getWidth() - zone && !chip.continuesAfter()
                ? DateGestures.Part.END
                : DateGestures.Part.WHOLE;
    return part == DateGestures.Part.WHOLE || gestures.edges(chip.item()).contains(part)
        ? part
        : DateGestures.Part.WHOLE;
  }

  /** Returns the minute of the day at a place of the control, inside the hours in sight. */
  private double minuteAt(double x) {
    return geometry.minuteAt(Math.clamp(x - left, 0, viewWidth) + scrolled());
  }

  private void dragged(MouseEvent event) {
    pointerX = event.getX();
    pointerY = event.getY();
    fine = event.isAltDown();
    if (press != null
        && Math.hypot(pointerX - press.x(), pointerY - press.y()) >= DRAG_START
        && !arrangements.isEmpty()) {
      grip = press;
      press = null;
      gestures.take(grip.item(), grip.place(), grip.day(), grip.part(), false);
    }
    if (blank != null
        && drawn == null
        && Math.hypot(pointerX - blank.x(), pointerY - blank.y()) >= DRAG_START) {
      drawn = Slot.drawn(blank.day(), blank.minute(), blank.minute(), step(), span());
      if (cursor().item().isPresent()) {
        getSkinnable().moveTo(GridCursor.on(blank.day()));
      }
      changed(Change.GESTURE);
    }
    followPointer();
  }

  /** Has entries of a list follow the pointer. */
  void bring(ComingEntries entries, double x, double y, boolean finer) {
    coming = entries;
    pointerX = x;
    pointerY = y;
    fine = finer;
    followPointer();
  }

  void sendAway() {
    if (coming != null) {
      coming = null;
      fine = false;
      scrollIf(false);
    }
    gestures.sendAway();
  }

  /**
   * Shows the entries of a list where the pointer is: at a time in the hours, on the day alone at
   * their left.
   */
  private void placeComing() {
    if (arrangements.isEmpty()) {
      return;
    }
    boolean inside = isOnDays(pointerX, pointerY);
    boolean inHours = inside && pointerX >= laneRight;
    if (inside) {
      LocalDate day = dateAt(pointerY);
      gestures.bring(
          coming,
          inHours
              ? model.hours().blockAt(coming, day, minuteAt(pointerX), fine)
              : new TimeBlock(day, Optional.empty()));
    } else {
      gestures.sendAway();
    }
    scrollIf(inHours && hourPace() != 0 || inside && dayPace() != 0);
  }

  /** Puts what the pointer holds where the pointer is now, also after a scroll. */
  private void followPointer() {
    if (coming != null) {
      placeComing();
      return;
    }
    if (reach != null) {
      return;
    }
    if (drawn != null && !arrangements.isEmpty()) {
      Slot now =
          Slot.drawn(
              blank.day(), blank.minute(), minuteAt(pointerX), model.hours().step(fine), span());
      if (!now.equals(drawn)) {
        drawn = now;
        changed(Change.GESTURE);
      }
      scrollIf(hourPace() != 0);
      return;
    }
    if (!gestures.isHolding() || gestures.isHoldingWithKeys() || arrangements.isEmpty()) {
      return;
    }
    if (grip.place() != Place.HOURS && pointerX > left + laneHeight) {
      // Over the hours, where a date without time has no place.
      gestures.dragHome();
    } else {
      gestures.drag(dateAt(pointerY), minuteAt(pointerX) - grip.minute(), fine);
    }
    scrollIf(gestures.isHoldingTime() && hourPace() != 0 || dayPace() != 0);
  }

  private void scrollIf(boolean atTheEdge) {
    if (atTheEdge && !scrolling) {
      scrolledAt = 0;
      scroller.start();
    } else if (!atTheEdge && scrolling) {
      scroller.stop();
    }
    scrolling = atTheEdge;
  }

  /** Returns how fast a drag scrolls the hours, from -1 at the left to 1 at the right. */
  private double hourPace() {
    return pace(pointerX - left, viewWidth);
  }

  /** The same for the days, from the top to the bottom. A range is drawn on one day. */
  private double dayPace() {
    return drawn != null || !dayBar.isVisible() ? 0 : pace(pointerY - top, viewHeight);
  }

  private static double pace(double at, double length) {
    double zone = Math.min(SCROLL_ZONE, length / 4);
    double before = zone - at;
    double after = at - (length - zone);
    return before > 0 ? -Math.min(1, before / zone) : after > 0 ? Math.min(1, after / zone) : 0;
  }

  private void scrollAtTheEdge(long now) {
    // After a long pulse, not further than the eye can follow.
    double seconds = scrolledAt == 0 ? 0 : Math.min((now - scrolledAt) / 1e9, 0.05);
    scrolledAt = now;
    if (drawn != null || coming != null || gestures.isHoldingTime()) {
      scrollTo(scrollBar.getValue() + hourPace() * SCROLL_SPEED * hourWidth * seconds);
    }
    scrollDaysTo(dayBar.getValue() + dayPace() * DAY_SPEED * leastDayHeight * seconds);
    followPointer();
  }

  private void released(MouseEvent event) {
    if (event.getButton() == MouseButton.PRIMARY) {
      Slot range = drawn;
      release();
      if (range != null) {
        create(range.when());
      } else if (!gestures.isHoldingWithKeys()) {
        gestures.drop();
      }
    }
  }

  /** Forgets the pointer, and the range that is drawn. */
  private void release() {
    press = null;
    blank = null;
    if (reach != null) {
      reach = null;
      gestures.clearNotice();
      getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
    }
    if (drawn != null) {
      drawn = null;
      changed(Change.GESTURE);
    }
    scroller.stop();
    scrolling = false;
  }

  /** A wheel, which goes up and down only, scrolls the hours when all the days are in sight. */
  private void scrolled(ScrollEvent event) {
    double alongHours = event.getDeltaX();
    double alongDays = event.getDeltaY();
    if (!dayBar.isVisible() && Math.abs(alongDays) > Math.abs(alongHours)) {
      alongHours = alongDays;
      alongDays = 0;
    }
    if (alongHours != 0 && scrollBar.isVisible() || alongDays != 0 && dayBar.isVisible()) {
      scrollTo(scrollBar.getValue() - alongHours);
      scrollDaysTo(dayBar.getValue() - alongDays);
      followPointer();
      event.consume();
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

  // --- What the user asks for ------------------------------------------------

  private void open(Stop stop) {
    if (!stop.more()) {
      getSkinnable().emit(stop.first().open());
    } else if (node().orElse(null) instanceof MoreMark mark) {
      showHidden(mark);
    }
  }

  /** Lists the entries behind a "+N"; the one chosen is opened. */
  private void showHidden(MoreMark mark) {
    LocalDate day = model.days().get(mark.day()).date();
    menu.getItems()
        .setAll(
            EntryMenu.lines(
                mark.items(),
                messages,
                item -> {
                  getSkinnable().moveTo(GridCursor.on(day, item));
                  getSkinnable().emit(item.open());
                }));
    menu.show(mark, Side.BOTTOM, 0, 0);
  }

  // --- Screen readers --------------------------------------------------------

  /** Returns the node of the cursor, if it is in sight. */
  private Optional<Node> node() {
    int day = day();
    if (day < 0) {
      return Optional.empty();
    }
    return cursor().item().isEmpty()
        ? Optional.of(dayHeadings.get(day))
        : nodeOf(new Spot(day, cursor().item().get()));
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

  private Optional<Node> nodeOf(Spot spot) {
    return laneChips
        .nodeOf(spot)
        .or(() -> earlierMarks.nodeOf(spot))
        .or(() -> chips.nodeOf(spot))
        .or(() -> laterMarks.nodeOf(spot));
  }

  private Node nodeAt(int position) {
    return positions.entrySet().stream()
        .filter(place -> place.getValue() == position)
        .findFirst()
        .flatMap(place -> nodeOf(place.getKey()))
        .orElse(null);
  }

  @Override
  protected Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case ITEM_COUNT -> count;
      case ITEM_AT_INDEX -> parameters[0] instanceof Integer index ? nodeAt(index) : null;
      case FOCUS_ITEM -> reach != null ? drawing : node().orElse(null);
      case SELECTED_ITEMS ->
          FXCollections.observableArrayList(
              cursor().item().isEmpty() ? List.of() : node().stream().toList());
      case MULTIPLE_SELECTION -> false;
      case HORIZONTAL_SCROLLBAR -> scrollBar;
      case VERTICAL_SCROLLBAR -> dayBar.isVisible() ? dayBar : null;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }

  // --- Sizes -----------------------------------------------------------------

  /** The days adapt to any size; those of the children say nothing about the control. */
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
    return 900;
  }

  @Override
  protected double computePrefHeight(double w, double t, double right, double bottom, double left) {
    return 400;
  }
}
