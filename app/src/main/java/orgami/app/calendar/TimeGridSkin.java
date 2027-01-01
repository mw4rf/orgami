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
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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
import javafx.scene.control.MenuItem;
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
import orgami.app.calendar.DayArrangement.Lane;
import orgami.app.calendar.DayArrangement.Place;
import orgami.app.calendar.DayArrangement.Stop;
import orgami.app.calendar.layout.DayPart;
import orgami.app.calendar.layout.HourSpan;
import orgami.app.calendar.layout.LayoutLimits;
import orgami.app.calendar.layout.Overflow;
import orgami.app.calendar.layout.Placement;
import orgami.app.calendar.layout.TimedOccurrence;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.write.TimeBlock;
import orgami.engine.operations.When;
import orgami.engine.preferences.CalendarHours;
import orgami.engine.preferences.DatePreferences.Clock;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;

/**
 * Draws a {@link TimeGridView} with one node for each entry in sight.
 *
 * <p>As in the prototype (plan/ARCHITECTURE.md §8), a chip that leaves the viewport is hidden and
 * serves the next one that comes in, and is never removed; scrolling moves one node, on which the
 * chips are. Changes are collected and applied once per pulse, before the CSS pass, however many
 * events arrived since the last one. Only a change of size is found out later, during the layout.
 */
final class TimeGridSkin extends SkinBase<TimeGridView> {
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
   * as the grid scrolls.
   *
   * @param day the column in which it was taken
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

  private static final double CHIP_GAP = 2;
  private static final double NOW_DOT = 9;
  private static final double MIN_THUMB = 32;

  /** The pointer moves by so much before a press is a drag. */
  private static final double DRAG_START = 4;

  /** The height at the start and the end of a chip that resizes it. */
  private static final double EDGE = 6;

  /** The height at the top and the bottom of the hours where a drag scrolls. */
  private static final double SCROLL_ZONE = 28;

  /** Hours per second, when the pointer is at the end of that zone or beyond. */
  private static final double SCROLL_SPEED = 8;

  /** Of a title in the list of what is hidden: a menu is as wide as its longest line. */
  private static final int MENU_TITLE = 60;

  private final Messages messages;
  private final Runnable beforePulse = this::pulse;
  private final Set<Change> changes = EnumSet.noneOf(Change.class);

  // Behind everything, over the whole height: the columns of the days.
  private final Region todayColumn = part("today-column");
  private final List<Region> shades = new ArrayList<>();
  private final List<Region> dayLines = new ArrayList<>();
  private final Pane headings = new Pane();
  private final List<DayHeading> dayHeadings = new ArrayList<>();

  /** Transparent, not hidden, so that JavaFX styles it: it gives the size of the text. */
  private final Label ruler = new Label();

  private final Label allDayName = new Label();
  private final Label deadlinesName = new Label();
  private final Pane lanes = new Pane();
  private final Region lanesLine = part("lanes-line");

  // Under the hours, where some entries are later than those that are shown.
  private final Pane laterLane = new Pane();
  private final Region laterLine = part("lanes-line");

  private final Pane viewport = new Pane();
  private final Rectangle clip = new Rectangle();

  /** The hours, moved up by what is scrolled. */
  private final Pane hours = new Pane();

  private final Region early = part("outside-hours");
  private final Region late = part("outside-hours");
  private final List<Region> hourLines = new ArrayList<>();
  private final List<Label> hourNames = new ArrayList<>();
  private Label widestHour;
  private final Region nowLine = part("now-line");
  private final Region nowDot = part("now-dot");
  private final ScrollBar scrollBar = new ScrollBar();
  private final ContextMenu menu = new ContextMenu();

  private final ChipPool chips;
  private final ChipPool laneChips;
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
  private List<DayArrangement> arrangements = List.of();
  private GridGeometry geometry = new GridGeometry(0, 1, 1, 1);

  /** For each entry of each day, the place of its chip or of its "+N" among all of them. */
  private final Map<Spot, Integer> positions = new HashMap<>();

  private int count;

  // The sizes that the arrangement was made for.
  private double width;
  private double height;
  private double em;
  private double leastHourHeight;
  private double laneHeight;

  private double hourHeight;

  private double headingHeight;
  private double gutter;
  private double top;

  /** The height of the lines above and under the hours for what is outside them. */
  private double earlierHeight;

  private double laterHeight;
  private double viewHeight;

  /** Whether the grid has been scrolled to its first hour. */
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

  TimeGridSkin(TimeGridView view) {
    super(view);
    messages = view.messages();
    gestures = view.gestures();
    chips = new ChipPool(hours, messages, () -> new EntryChip(messages));
    laneChips = new ChipPool(lanes, messages, () -> new EntryChip(messages));
    laterMarks = new ChipPool(laterLane, messages, () -> new EntryChip(messages));
    laterLane.setManaged(false);
    headings.getStyleClass().add("grid-headings");
    lanes.getStyleClass().add("grid-lanes");
    viewport.getStyleClass().add("grid-viewport");
    viewport.setClip(clip);
    viewport.getChildren().add(hours);
    hours.setManaged(false);
    allDayName.setText(messages.text("calendar.all-day"));
    deadlinesName.setText(messages.text("calendar.deadlines"));
    for (Label name : List.of(allDayName, deadlinesName)) {
      name.getStyleClass().add("lane-name");
      name.setManaged(false);
      lanes.getChildren().add(name);
    }
    ruler.setOpacity(0);
    ruler.setManaged(false);
    lanes.getChildren().add(ruler);
    makeHours();
    scrollBar.setOrientation(Orientation.VERTICAL);
    scrollBar.setFocusTraversable(false);
    notice.getStyleClass().add("grid-notice");
    notice.setWrapText(true);
    notice.setMouseTransparent(true);
    notice.setManaged(false);
    notice.setVisible(false);
    drawing.getStyleClass().add("drawn-range");
    drawing.setMouseTransparent(true);
    drawing.setManaged(false);
    drawing.setVisible(false);
    drawing.setViewOrder(-0.5);
    hours.getChildren().add(drawing);
    getChildren()
        .setAll(
            todayColumn,
            headings,
            lanes,
            lanesLine,
            viewport,
            laterLane,
            laterLine,
            scrollBar,
            notice);

    registerChangeListener(view.modelProperty(), _ -> modelChanged());
    registerChangeListener(messages.datesProperty(), _ -> datesChanged());
    registerChangeListener(view.zoomProperty(), _ -> changed(Change.ARRANGEMENT));
    registerChangeListener(view.dayNamedAboveProperty(), _ -> changed(Change.ARRANGEMENT));
    registerChangeListener(view.amongLinesProperty(), _ -> changed(Change.ARRANGEMENT));
    registerChangeListener(view.nowProperty(), _ -> changed(Change.NOW));
    registerChangeListener(view.selectionProperty(), _ -> cursorChanged());
    registerChangeListener(scrollBar.valueProperty(), _ -> changed(Change.SCROLL));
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

  private void makeHours() {
    hours.getChildren().addAll(early, late);
    for (int hour = 0; hour < 24; hour++) {
      Region line = part("hour-line");
      Label name = new Label();
      name.getStyleClass().add("hour-name");
      name.setManaged(false);
      name.setMouseTransparent(true);
      hourLines.add(line);
      hourNames.add(name);
    }
    nameHours();
    hours.getChildren().addAll(hourLines);
    hours.getChildren().addAll(hourNames);
    // Behind the entries, whose titles it would cross; the dot is beside them.
    nowDot.setViewOrder(-1);
    hours.getChildren().addAll(nowLine, nowDot);
  }

  private void nameHours() {
    DateWords words = new DateWords(messages, LocalDate.EPOCH);
    for (int hour = 0; hour < 24; hour++) {
      hourNames.get(hour).setText(words.time(new ClockTime(hour, 0), Optional.empty()));
    }
    // The last one is as wide as any; 10 may be wider than 11 on the clock of twelve hours.
    widestHour = hourNames.get(messages.dates().clock() == Clock.HOURS_12 ? 22 : 23);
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
   * Asks for the time now and at the next minute. Not with an animation: one that runs, even with
   * nothing to do, keeps the pulses of JavaFX going. Each new time makes a pulse, which waits for
   * the next one; so this ends when the grid is no longer in a window that is showing.
   */
  private void tick() {
    ticking = true;
    getSkinnable().updateNow();
    waitForNextMinute(new WeakReference<>(this), getSkinnable().nowProperty().get());
  }

  /** What waits must not keep the grid, and with it a window that was closed. */
  private static void waitForNextMinute(WeakReference<TimeGridSkin> skin, LocalDateTime now) {
    CompletableFuture.delayedExecutor(
            60_000 - 1000L * now.getSecond() - now.getNano() / 1_000_000,
            TimeUnit.MILLISECONDS,
            Platform::runLater)
        .execute(() -> {
          TimeGridSkin known = skin.get();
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
    if (width != newWidth
        || height != newHeight
        || em != size
        || leastHourHeight != getSkinnable().hourHeight()
        || laneHeight != getSkinnable().laneHeight()) {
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
      // The bar has just told of its new value; it is drawn here.
      changes.remove(Change.SCROLL);
      current.add(Change.SCROLL);
    }
    if (current.contains(Change.ARRANGEMENT) || current.contains(Change.SCROLL)) {
      placeHours(styled);
    }
    if (current.contains(Change.ARRANGEMENT) || current.contains(Change.NOW)) {
      placeNow();
    }
    if (current.contains(Change.ARRANGEMENT) || current.contains(Change.GESTURE)) {
      placeGhosts(styled);
      placeDrawing();
      placeNotice();
    }
    markCursor();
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
        opened ? geometry.hours().from() + (scrolled() + viewHeight / 2) / hourHeight * 60 : 0;
    double before = hourHeight;
    count = 0;
    leastHourHeight = getSkinnable().hourHeight();
    hourHeight = leastHourHeight;
    laneHeight = getSkinnable().laneHeight();

    double name = 0;
    for (Label label : List.of(allDayName, deadlinesName, widestHour)) {
      // In a narrow column each point counts: a name that is not there takes none.
      boolean absent =
          isAmongLines()
              && (label == allDayName
                      && model.days().stream().allMatch(day -> day.allDay().isEmpty())
                  || label == deadlinesName
                      && model.days().stream().allMatch(day -> day.deadlines().isEmpty()));
      if (!absent) {
        name = Math.max(name, Math.ceil(label.prefWidth(-1)));
      }
    }
    gutter = name + 14;
    double barWidth = scrollBar.prefWidth(-1);
    int days = Math.max(1, model.days().size());
    double right = Math.max(gutter + 1, width - barWidth);
    HourSpan span = model.hours().span();
    geometry = new GridGeometry(gutter, right, days, hourHeight, span);
    arrangements = arranged();

    headingHeight = isUnnamed() ? 0 : Math.round(2.6 * em);
    int allDay = lines(Place.ALL_DAY);
    int deadlines = lines(Place.DEADLINES);
    double lanesHeight = laneEnd(allDay) + laneEnd(deadlines);
    earlierHeight = edgeHeight(DayArrangement::earlier);
    laterHeight = edgeHeight(DayArrangement::later);
    top = headingHeight + lanesHeight + earlierHeight + 1;
    viewHeight = Math.max(0, height - top - laterHeight);
    if (!span.isWholeDay()) {
      // A few hours fill the height, rather than end above a place that stands for no time.
      hourHeight =
          getSkinnable().hourHeight(Math.floor(viewHeight / Math.ceilDiv(span.length(), 60)));
      geometry = new GridGeometry(gutter, right, days, hourHeight, span);
      arrangements = arranged();
    }
    double overflow = Math.max(0, geometry.height() - viewHeight);
    scrollBar.setMax(overflow);
    scrollBar.setVisibleAmount(
        viewHeight == 0
            ? 0
            : overflow * Math.max(viewHeight / geometry.height(), MIN_THUMB / viewHeight));
    scrollBar.setUnitIncrement(hourHeight / 2);
    scrollBar.setBlockIncrement(Math.max(hourHeight, viewHeight - hourHeight));
    scrollBar.setVisible(overflow > 0);
    if (!opened && !model.days().isEmpty() && viewHeight > 0) {
      opened = true;
      OptionalInt present = opensAtNow();
      // The name of the hour is as high above its line as below it; now has more before it.
      scrollTo(
          present.isPresent()
              ? geometry.y(present.getAsInt()) - viewHeight / 3
              : geometry.y(model.hours().start() * 60) - Math.ceil(em));
      if (isAmongLines()) {
        openWhereSomethingIs();
      }
    } else if (before != hourHeight) {
      scrollTo(geometry.y(middle) - viewHeight / 2);
    } else {
      scrollTo(scrollBar.getValue());
    }
    changes.remove(Change.SCROLL);

    positions.clear();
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
      getSkinnable().follow(GridCursor.on(cursor.day().get(), cursor.item().get()));
    }
  }

  /**
   * Goes to the whole hour before the first entry, or before now if that is earlier, with the name
   * of the hour in sight. No entry is cut by the top then, as none starts before it.
   */
  private void openWhereSomethingIs() {
    LocalDateTime now = getSkinnable().nowProperty().get();
    IntStream present =
        dayOf(now.toLocalDate()) >= 0
            ? IntStream.of(now.getHour() * 60 + now.getMinute())
            : IntStream.empty();
    IntStream.concat(
            present,
            arrangements.stream()
                .flatMap(day -> day.timed().placements().stream())
                .mapToInt(placed -> placed.from()))
        .min()
        .ifPresent(minute -> scrollTo(geometry.y(minute / 60 * 60) - Math.ceil(em)));
  }

  /** Computes what has a place on each day, with the hours as high as they are. */
  private List<DayArrangement> arranged() {
    CalendarHours look = model.hours().look();
    int columns = (int) Math.clamp(geometry.width(0) / (3 * em), 1, look.maxColumns());
    // One line of text and the space around it.
    double least = Math.ceil(1.36 * em) + 6;
    HourSpan span = geometry.hours();
    int minimum = (int) Math.clamp(Math.ceil(least / hourHeight * 60), 1, span.length());
    LayoutLimits limits = new LayoutLimits(model.hours().defaultLength(), minimum, columns, span);
    // The line of "+N" is one of the lines.
    return model.days().stream()
        .map(day ->
            haveOneLane()
                ? DayArrangement.inOneLane(day, limits, look.laneLines())
                : DayArrangement.of(day, limits, look.laneLines()))
        .toList();
  }

  /** Returns the height of a line for the numbers of what is outside the hours, if there is one. */
  private double edgeHeight(Function<DayArrangement, List<GridItem>> outside) {
    return arrangements.stream().map(outside).allMatch(List::isEmpty) ? 0 : laneHeight + 4;
  }

  /** Whether the deadlines without a time are among the whole days. */
  private boolean haveOneLane() {
    return model.hours().look().deadlines() == CalendarHours.Deadlines.WITH_ALL_DAY;
  }

  /** Returns the minute of the day that it is, if the grid opens there. */
  private OptionalInt opensAtNow() {
    LocalDateTime now = getSkinnable().nowProperty().get();
    return model.hours().look().openAt() == CalendarHours.OpenAt.NOW
            && dayOf(now.toLocalDate()) >= 0
        ? OptionalInt.of(now.getHour() * 60 + now.getMinute())
        : OptionalInt.empty();
  }

  /** Returns the number of lines that a lane needs, the same for every day. */
  private int lines(Function<DayArrangement, Lane> lane) {
    return arrangements.stream().map(lane).mapToInt(Lane::lines).max().orElse(0);
  }

  /** Whether the day has no heading, as its name is over the grid. */
  private boolean isUnnamed() {
    return (getSkinnable().dayNamedAboveProperty().get() || isAmongLines())
        && model.days().size() == 1;
  }

  private boolean isAmongLines() {
    return getSkinnable().amongLinesProperty().get();
  }

  /**
   * As many as there are. Without a heading, something always stands for the day alone, unless the
   * page has another place for it.
   */
  private int lines(Place place) {
    int lines = lines(day -> lane(day, place));
    return lines == 0
            && place == Place.ALL_DAY
            && isUnnamed()
            && !isAmongLines()
            && lines(DayArrangement::deadlines) == 0
        ? 1
        : lines;
  }

  /** Returns the height of a lane with so many lines; an empty one takes none. */
  private double laneEnd(int lines) {
    return lines == 0 ? 0 : lines * laneHeight + 4;
  }

  private void placeFrame() {
    int days = model.days().size();
    while (dayHeadings.size() < days) {
      DayHeading heading = new DayHeading(messages);
      dayHeadings.add(heading);
      headings.getChildren().add(heading);
      // It is measured below, maybe before the next CSS pass.
      heading.applyCss();
      Region line = part("day-line");
      dayLines.add(line);
      // Over the column of today and under the rest.
      getChildren().add(1 + shades.size(), line);
      Region shade = part("weekend-shade");
      shades.add(shade);
      getChildren().addFirst(shade);
    }
    todayColumn.setVisible(false);
    for (int i = 0; i < dayHeadings.size(); i++) {
      boolean used = i < days;
      dayHeadings.get(i).setVisible(used);
      dayLines.get(i).setVisible(used);
      shades.get(i).setVisible(used && model.isShaded(model.days().get(i)));
      if (used) {
        GridDay day = model.days().get(i);
        shades.get(i).resizeRelocate(geometry.x(i), 0, geometry.width(i), height);
        dayHeadings.get(i).show(day, model.today());
        dayHeadings.get(i).setUnnamed(isUnnamed());
        dayHeadings
            .get(i)
            .resizeRelocate(
                geometry.x(i), 0, geometry.width(i), isUnnamed() ? top - 1 : headingHeight);
        dayLines.get(i).resizeRelocate(geometry.x(i), headingHeight, 1, height - headingHeight);
        // Among several days only: a lone one is the whole width.
        if (day.date().equals(model.today()) && days > 1) {
          todayColumn.setVisible(true);
          todayColumn.resizeRelocate(geometry.x(i), 0, geometry.width(i), height);
        }
      }
    }
    chooseHeadings();
    headings.resizeRelocate(0, 0, width, headingHeight);
    lanes.resizeRelocate(0, headingHeight, width, top - headingHeight);
    lanesLine.resizeRelocate(0, top - 1, width, 1);
    viewport.resizeRelocate(0, top, width, viewHeight);
    clip.setWidth(width);
    clip.setHeight(viewHeight);
    laterLane.setVisible(laterHeight > 0);
    laterLine.setVisible(laterHeight > 0);
    laterLane.resizeRelocate(0, top + viewHeight, width, laterHeight);
    laterLine.resizeRelocate(0, top + viewHeight, width, 1);
    double barWidth = scrollBar.prefWidth(-1);
    scrollBar.resizeRelocate(width - barWidth, top, barWidth, viewHeight);

    double right = geometry.right();
    early.setVisible(model.hours().look().shadeOutside());
    late.setVisible(model.hours().look().shadeOutside());
    early.resizeRelocate(gutter, 0, right - gutter, geometry.y(model.hours().start() * 60));
    double end = geometry.y(model.hours().end() * 60);
    late.resizeRelocate(gutter, end, right - gutter, geometry.height() - end);
    for (int hour = 0; hour < 24; hour++) {
      double y = geometry.y(hour * 60);
      // None where the hours begin and end anyway, and no name of midnight.
      boolean first = hour * 60 == geometry.hours().from();
      boolean last = hour * 60 == geometry.hours().to();
      boolean inside = hour * 60 > geometry.hours().from() && hour * 60 < geometry.hours().to();
      hourLines.get(hour).setVisible(inside);
      hourLines.get(hour).resizeRelocate(gutter - 4, y, right - gutter + 4, 1);
      Label name = hourNames.get(hour);
      name.setVisible(hour > 0 && (inside || first || last));
      double nameWidth = Math.ceil(name.prefWidth(-1));
      double nameHeight = Math.ceil(name.prefHeight(-1));
      // Those at the edges are whole.
      double nameTop =
          first ? 0 : last ? geometry.height() - nameHeight : y - Math.round(nameHeight / 2);
      name.resizeRelocate(gutter - 8 - nameWidth, nameTop, nameWidth, nameHeight);
    }
  }

  /** The same form for all the days: the longest that fits everywhere. */
  private void chooseHeadings() {
    int days = model.days().size();
    for (DayHeading.Form form : DayHeading.Form.values()) {
      if (form == DayHeading.Form.FULL && days > 1) {
        continue;
      }
      boolean fits = true;
      for (int i = 0; i < days; i++) {
        fits &= dayHeadings.get(i).use(form, geometry.width(i));
      }
      if (fits) {
        return;
      }
    }
  }

  private void placeLanes(boolean styled) {
    laneChips.begin();
    double y = 0;
    for (Place place : List.of(Place.ALL_DAY, Place.DEADLINES)) {
      Label name = place == Place.ALL_DAY ? allDayName : deadlinesName;
      int lines = lines(place);
      name.setVisible(lines > 0);
      if (lines == 0) {
        continue;
      }
      double nameWidth = Math.ceil(name.prefWidth(-1));
      name.resizeRelocate(gutter - 8 - nameWidth, y + 2, nameWidth, laneHeight - 2);
      for (int i = 0; i < arrangements.size(); i++) {
        Lane lane = lane(arrangements.get(i), place);
        double x = geometry.x(i) + CHIP_GAP + 1;
        double chipWidth = Math.max(0, geometry.width(i) - 2 * CHIP_GAP - 1);
        for (int line = 0; line < lane.shown().size(); line++) {
          GridItem item = lane.shown().get(line);
          laneChips.want(
              new Spot(i, item),
              Look.whole(item.isDeadline() ? Place.DEADLINES : place),
              x,
              y + 2 + line * laneHeight,
              chipWidth,
              laneHeight - 2);
        }
        if (!lane.hidden().isEmpty()) {
          laneChips.more(
              i,
              lane.hidden(),
              x,
              y + 2 + lane.shown().size() * laneHeight,
              chipWidth,
              laneHeight - 2);
        }
      }
      y += laneEnd(lines);
    }
    laterMarks.begin();
    for (int i = 0; i < arrangements.size(); i++) {
      placeOutside(laneChips, Place.EARLIER, i, arrangements.get(i).earlier(), y + 2);
      placeOutside(laterMarks, Place.LATER, i, arrangements.get(i).later(), 3);
    }
    laterMarks.end(styled);
    laneChips.end(styled);
  }

  /** Puts the number of what is before or after the hours of a day at their edge. */
  private void placeOutside(ChipPool pool, Place place, int day, List<GridItem> items, double y) {
    if (!items.isEmpty()) {
      pool.more(
          day,
          items,
          place,
          geometry.x(day) + CHIP_GAP + 1,
          y,
          Math.max(0, geometry.width(day) - 2 * CHIP_GAP - 1),
          laneHeight - 2);
    }
  }

  private static Lane lane(DayArrangement day, Place place) {
    return place == Place.ALL_DAY ? day.allDay() : day.deadlines();
  }

  /** Draws the entries of the hours in sight. */
  private void placeHours(boolean styled) {
    double from = scrolled();
    double to = from + viewHeight;
    hours.resizeRelocate(0, -from, width, geometry.height());
    chips.begin();
    for (int i = 0; i < arrangements.size(); i++) {
      DayArrangement day = arrangements.get(i);
      List<Overflow<GridItem>> overflows = day.timed().overflows();
      double left = geometry.x(i) + CHIP_GAP + 1;
      double room = geometry.width(i) - 2 * CHIP_GAP - 1;
      double strip = overflows.isEmpty() ? 0 : Math.min(Math.round(2.4 * em), room * 0.4);
      double columnsWidth = Math.max(0, room - strip);
      for (Placement<GridItem> placed : day.timed().placements()) {
        double y = geometry.y(placed.from());
        double bottom = geometry.y(placed.to());
        if (bottom <= from || y >= to) {
          continue;
        }
        double x = Math.round(columnsWidth * placed.column() / placed.columns());
        double end =
            Math.round(columnsWidth * (placed.column() + placed.span()) / placed.columns());
        DayPart<GridItem> part = placed.part();
        chips.want(
            new Spot(i, part.key()),
            Look.of(part, geometry.hours()),
            left + x,
            y + 1,
            Math.max(1, end - x - 1),
            Math.max(1, bottom - y - 1));
      }
      double markHeight = Math.ceil(1.36 * em) + 5;
      for (Overflow<GridItem> overflow : overflows) {
        double y = geometry.y(overflow.from()) + 1;
        double bottom = geometry.y(overflow.to());
        if (bottom <= from || y >= to) {
          continue;
        }
        // It stays in sight as long as what it stands for.
        double at = Math.max(y, Math.min(from + 2, bottom - markHeight));
        chips.more(i, overflow.keys(), left + room - strip + 1, at, strip - 1, markHeight);
      }
    }
    chips.end(styled);
  }

  private void placeNow() {
    LocalDateTime now = getSkinnable().nowProperty().get();
    int day = dayOf(now.toLocalDate());
    int minute = now.getHour() * 60 + now.getMinute();
    HourSpan span = geometry.hours();
    boolean shown =
        model.hours().look().showNow() && day >= 0 && minute >= span.from() && minute < span.to();
    nowLine.setVisible(shown);
    nowDot.setVisible(shown);
    if (shown) {
      double y = geometry.y(minute);
      double x = geometry.x(day);
      nowLine.resizeRelocate(x, y, geometry.width(day), 2);
      nowDot.resizeRelocate(x - Math.floor(NOW_DOT / 2), y - 4, NOW_DOT, NOW_DOT);
    }
  }

  /** Draws what is moved over the rest, in the whole width of its day. */
  private void placeGhosts(boolean styled) {
    int inHours = 0;
    int inLanes = 0;
    for (DateGestures.Ghost ghost : gestures.ghosts()) {
      for (int i = 0; i < arrangements.size(); i++) {
        LocalDate date = model.days().get(i).date();
        double x = geometry.x(i) + CHIP_GAP + 1;
        double chipWidth = Math.max(1, geometry.width(i) - 2 * CHIP_GAP - 1);
        if (ghost.place() != Place.HOURS) {
          if (ghost.slot().start().toLocalDate().equals(date)) {
            EntryChip chip = ghost(laneGhosts, inLanes++, lanes);
            chip.show(ghost.shown(), ghost.place());
            // Without any lane, it is over the heading of the day.
            double lowest = top - 1 - headingHeight - laneHeight;
            double y = Math.min(lowest, laneTop(ghost.place()) + 2 + lineOf(ghost) * laneHeight);
            place(chip, ghost, x, y, chipWidth, laneHeight - 2, styled);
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
          double y = geometry.y(part.get().start());
          double chipHeight =
              Math.max(Math.ceil(1.36 * em) + 5, geometry.y(part.get().end()) - y - 1);
          y = Math.min(y, geometry.height() - chipHeight - 1);
          place(chip, ghost, x, y + 1, chipWidth, chipHeight, styled);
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
    DateWords words = new DateWords(messages, model.today());
    ClockTime start = when.start().orElseThrow();
    double room = Math.max(1, geometry.width(day) - 2 * CHIP_GAP - 1);
    drawing.setText(words.time(start, when.end()));
    if (drawing.prefWidth(-1) > room) {
      drawing.setText(
          words.time(start, Optional.empty())
              + "\n"
              + words.time(when.end().orElseThrow(), Optional.empty()));
    }
    double y = geometry.y(start.toMinutes());
    drawing.resizeRelocate(
        geometry.x(day) + CHIP_GAP + 1, y + 1, room, geometry.y(drawn.endMinutes()) - y - 1);
  }

  private int dayOf(LocalDate date) {
    return model.days().stream().map(GridDay::date).toList().indexOf(date);
  }

  private EntryChip ghost(List<EntryChip> ghosts, int index, Pane parent) {
    if (index == ghosts.size()) {
      EntryChip chip = new EntryChip(messages);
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

  private double laneTop(Place place) {
    return place == Place.ALL_DAY || haveOneLane() ? 0 : laneEnd(lines(Place.ALL_DAY));
  }

  /** What is moved in a lane stays on its line. */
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
      double most = Math.max(1, Math.min(width - 2 * CHIP_GAP, 40 * em));
      double noticeWidth = Math.min(most, Math.ceil(notice.prefWidth(-1)));
      double noticeHeight = Math.ceil(notice.prefHeight(noticeWidth));
      notice.resizeRelocate(
          Math.round((width - noticeWidth) / 2),
          Math.max(0, height - noticeHeight - 12),
          noticeWidth,
          noticeHeight);
    }
  }

  private double scrolled() {
    return Math.round(scrollBar.getValue());
  }

  private void scrollTo(double y) {
    // Fractions are kept, as a trackpad sends less than a pixel at a time.
    scrollBar.setValue(Math.clamp(y, 0, scrollBar.getMax()));
  }

  /** Returns how many times a chip was given another text so far. */
  int bindings() {
    return chips.bindings() + laneChips.bindings();
  }

  // --- The cursor ------------------------------------------------------------

  /** The hours are named once, and the days with each model. */
  private void datesChanged() {
    modelChanged();
    nameHours();
  }

  private void modelChanged() {
    TimeGridModel.Hours before = model.hours();
    List<LocalDate> shown = model.days().stream().map(GridDay::date).toList();
    model = getSkinnable().modelProperty().get();
    opened &= !isAmongLines() || shown.equals(model.days().stream().map(GridDay::date).toList());
    // Who chooses another place to open at, or other hours, sees it at once.
    opened &=
        model.hours().look().openAt() == before.look().openAt()
            && model.hours().span().equals(before.span());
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
    Optional<LocalDate> day = cursor().day();
    for (int i = 0; day.isPresent() && i < arrangements.size(); i++) {
      if (model.days().get(i).date().equals(day.get())) {
        return i;
      }
    }
    return -1;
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
    laterMarks.mark(cursor, positions, gestures::isAway);
    int day = day();
    for (int i = 0; i < dayHeadings.size(); i++) {
      dayHeadings.get(i).mark(i == day && cursor.item().isEmpty());
    }
  }

  private void bringCursorIntoView() {
    stop()
        .filter(stop -> stop.place() == Place.HOURS)
        .ifPresent(stop -> bringIntoView(stop.at(), stop.to()));
  }

  private void bringIntoView(double fromMinute, double toMinute) {
    double from = geometry.y(fromMinute);
    double to = geometry.y(toMinute) + 1;
    if (from < scrolled() || to - from > viewHeight) {
      scrollTo(from);
    } else if (to > scrolled() + viewHeight) {
      scrollTo(to - viewHeight);
    }
  }

  /** Goes to an entry of a day, to the day itself above the first one. */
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
    for (int i = 0; i < model.days().size(); i++) {
      if (model.days().get(i).date().equals(model.today())) {
        return i;
      }
    }
    return 0;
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
      case UP -> moveInDay(-1);
      case DOWN -> moveInDay(1);
      case LEFT -> moveToDay(ends ? -arrangements.size() : -1);
      case RIGHT -> moveToDay(ends ? arrangements.size() : 1);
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
        && (event.getCode() == KeyCode.UP || event.getCode() == KeyCode.DOWN)
        && drawn == null
        && !gestures.isHolding()
        && getSkinnable().onCreate().isPresent();
  }

  /**
   * Draws the range of a new entry: Shift with Up and Down moves one edge, the arrows alone the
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
      case UP, DOWN, PAGE_UP, PAGE_DOWN ->
          show(
              event.isShiftDown()
                  ? reach.extended(minutes(event), step(), span())
                  : reach.moved(minutes(event), span()));
      case LEFT, RIGHT -> {
        int step = event.getCode() == KeyCode.LEFT ? -1 : 1;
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
      case UP -> -step();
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
        && present < geometry.minuteAt(scrolled() + viewHeight)) {
      minute = present;
    }
    return Math.clamp(minute - minute % step(), span().from(), span().to() - step());
  }

  /** Shows a range that the keyboard draws, and says it. */
  private void show(DrawnReach value) {
    reach = value;
    drawn = value.slot();
    When when = drawn.when();
    DateWords words = new DateWords(messages, model.today());
    String told =
        messages.text(
            "calendar.draw.range",
            words.full(value.day()),
            words.time(when.start().orElseThrow(), when.end()));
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
    boolean vertical = event.getCode() == KeyCode.UP || event.getCode() == KeyCode.DOWN;
    boolean horizontal = event.getCode() == KeyCode.LEFT || event.getCode() == KeyCode.RIGHT;
    Optional<Stop> stop = stop().filter(at -> !at.more());
    if (!vertical && !horizontal
        || horizontal && event.isShiftDown()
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
    if (horizontal) {
      gestures.stepDays(direction);
    } else {
      gestures.stepTime(direction, event.isShiftDown());
      GridItem held = stop.get().first();
      gestures.ghosts().stream()
          .filter(ghost -> ghost.origin() == held)
          .findFirst()
          .ifPresent(ghost -> {
            LocalDateTime start = ghost.slot().start();
            int from = start.getHour() * 60 + start.getMinute();
            long length =
                ChronoUnit.MINUTES.between(
                    start, ghost.slot().shownEnd(model.hours().defaultLength()));
            bringIntoView(from, Math.min(from + length, DayPart.DAY_MINUTES));
          });
    }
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
    if (event.getButton() != MouseButton.PRIMARY
        || arrangements.isEmpty()
        // The names of the hours and the scroll bar belong to no day.
        || event.getX() < gutter
        || event.getX() >= geometry.right()) {
      return;
    }
    LocalDate day = model.days().get(geometry.dayAt(event.getX())).date();
    EntryChip chip = ancestor(event, EntryChip.class);
    MoreMark mark = ancestor(event, MoreMark.class);
    if (chip != null) {
      getSkinnable().moveTo(GridCursor.on(day, chip.item()));
      if (isFlag(chip)) {
        blank = new Blank(day, event.getX(), event.getY(), minuteAt(event.getY()));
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
              minuteAt(event.getY()));
    } else if (mark != null) {
      getSkinnable()
          .moveTo(new GridCursor(Optional.of(day), Optional.of(mark.items().getFirst()), true));
    } else {
      getSkinnable().moveTo(GridCursor.on(day));
      if (isInHours(event) && getSkinnable().onCreate().isPresent()) {
        blank = new Blank(day, event.getX(), event.getY(), minuteAt(event.getY()));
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

  double hourHeight() {
    return hourHeight;
  }

  /** Where the numbers begin of what is earlier than the hours, which stand for no time. */
  private double earlierTop() {
    return top - 1 - earlierHeight;
  }

  private boolean isInHours(MouseEvent event) {
    return event.getY() >= top && event.getY() < top + viewHeight;
  }

  private void clicked(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY
        || !event.isStillSincePress()
        || arrangements.isEmpty()) {
      return;
    }
    EntryChip chip = ancestor(event, EntryChip.class);
    MoreMark mark = ancestor(event, MoreMark.class);
    if (chip != null && event.getClickCount() == chip.item().clicks(model.hours().gestures())) {
      getSkinnable().emit(chip.item().open());
    } else if (mark != null) {
      showHidden(mark);
    } else if (chip == null
        && event.getClickCount() == 2
        && model.hours().gestures().doubleClickCreates()
        && event.getX() >= gutter
        && event.getX() < geometry.right()
        && event.getY() < top + viewHeight
        && (event.getY() < earlierTop() || isInHours(event))) {
      LocalDate day = model.days().get(geometry.dayAt(event.getX())).date();
      create(
          isInHours(event)
              ? model.hours().entryAt(day, minuteAt(event.getY()))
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
      EntryChip chip = ancestor(event, EntryChip.class);
      if (chip == null) {
        return;
      }
      getSkinnable()
          .moveTo(
              GridCursor.on(model.days().get(geometry.dayAt(event.getX())).date(), chip.item()));
    }
    GridCursor cursor = getSkinnable().selectionProperty().get();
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
    EntryChip chip = ancestor(event, EntryChip.class);
    boolean edge = chip != null && partAt(chip, event) != DateGestures.Part.WHOLE;
    getSkinnable().setCursor(edge ? Cursor.V_RESIZE : null);
  }

  /** Returns what a drag from there would hold. */
  private DateGestures.Part partAt(EntryChip chip, MouseEvent event) {
    if (chip.where() != Place.HOURS) {
      return DateGestures.Part.WHOLE;
    }
    double y = chip.sceneToLocal(event.getSceneX(), event.getSceneY()).getY();
    double zone = Math.min(EDGE, chip.getHeight() / 4);
    DateGestures.Part part =
        y < zone && !chip.continuesBefore()
            ? DateGestures.Part.START
            : y >= chip.getHeight() - zone && !chip.continuesAfter()
                ? DateGestures.Part.END
                : DateGestures.Part.WHOLE;
    return part == DateGestures.Part.WHOLE || gestures.edges(chip.item()).contains(part)
        ? part
        : DateGestures.Part.WHOLE;
  }

  /** Returns the minute of the day at a height of the control, inside the hours in sight. */
  private double minuteAt(double y) {
    return geometry.minuteAt(Math.clamp(y - top, 0, viewHeight) + scrolled());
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
   * Shows the entries of a list where the pointer is: at a time in the hours, on the day alone
   * above them, where a lane that is empty takes no room.
   */
  private void placeComing() {
    if (arrangements.isEmpty()) {
      return;
    }
    boolean inside =
        pointerX >= gutter && pointerX < geometry.right() && pointerY >= 0 && pointerY < height;
    boolean inHours = inside && pointerY >= (earlierHeight > 0 ? earlierTop() : top);
    if (inside) {
      LocalDate day = model.days().get(geometry.dayAt(pointerX)).date();
      gestures.bring(
          coming,
          inHours
              ? model.hours().blockAt(coming, day, minuteAt(pointerY), fine)
              : new TimeBlock(day, Optional.empty()));
    } else {
      gestures.sendAway();
    }
    scrollIf(inHours && scrollPace() != 0);
  }

  /** Puts what the pointer holds where the pointer is now, also after the grid has scrolled. */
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
              blank.day(), blank.minute(), minuteAt(pointerY), model.hours().step(fine), span());
      if (!now.equals(drawn)) {
        drawn = now;
        changed(Change.GESTURE);
      }
      scrollIf(scrollPace() != 0);
      return;
    }
    if (!gestures.isHolding() || gestures.isHoldingWithKeys() || arrangements.isEmpty()) {
      return;
    }
    LocalDate day = model.days().get(geometry.dayAt(pointerX)).date();
    if (grip.place() != Place.HOURS && pointerY > top + laneHeight) {
      // Over the hours, where a date without time has no place.
      gestures.dragHome();
    } else {
      gestures.drag(day, minuteAt(pointerY) - grip.minute(), fine);
    }
    scrollIf(gestures.isHoldingTime() && scrollPace() != 0);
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

  /** Returns how fast a drag scrolls, from -1 at the top to 1 at the bottom. */
  private double scrollPace() {
    double zone = Math.min(SCROLL_ZONE, viewHeight / 4);
    double above = top + zone - pointerY;
    double below = pointerY - (top + viewHeight - zone);
    return above > 0 ? -Math.min(1, above / zone) : below > 0 ? Math.min(1, below / zone) : 0;
  }

  private void scrollAtTheEdge(long now) {
    // After a long pulse, not further than the eye can follow.
    double seconds = scrolledAt == 0 ? 0 : Math.min((now - scrolledAt) / 1e9, 0.05);
    scrolledAt = now;
    scrollTo(scrollBar.getValue() + scrollPace() * SCROLL_SPEED * hourHeight * seconds);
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

  private void scrolled(ScrollEvent event) {
    boolean atTheEnd =
        event.getDeltaY() > 0
            ? scrollBar.getValue() <= 0
            : scrollBar.getValue() >= scrollBar.getMax();
    if (isAmongLines() && atTheEnd) {
      return;
    }
    if (event.getDeltaY() != 0 && scrollBar.isVisible()) {
      scrollTo(scrollBar.getValue() - event.getDeltaY());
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
    menu.getItems().setAll(mark.items().stream().map(item -> menuItem(day, item)).toList());
    menu.show(mark, Side.BOTTOM, 0, 0);
  }

  private MenuItem menuItem(LocalDate day, GridItem item) {
    String title = item.title();
    if (title.codePointCount(0, title.length()) > MENU_TITLE) {
      title = title.substring(0, title.offsetByCodePoints(0, MENU_TITLE)).strip() + "…";
    }
    MenuItem line =
        new MenuItem(
            Stream.of(item.time(), item.keyword().map(KeywordMark::word).orElse(""), title)
                .filter(text -> !text.isEmpty())
                .collect(Collectors.joining("  ")));
    // A title may contain an underscore, which is not a mnemonic.
    line.setMnemonicParsing(false);
    line.setOnAction(_ -> {
      getSkinnable().moveTo(GridCursor.on(day, item));
      getSkinnable().emit(item.open());
    });
    return line;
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
    return laneChips.nodeOf(spot).or(() -> chips.nodeOf(spot)).or(() -> laterMarks.nodeOf(spot));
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
      case VERTICAL_SCROLLBAR -> scrollBar;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }

  // --- Sizes -----------------------------------------------------------------

  /** The days adapt to any size; those of the children say nothing about the grid. */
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
