package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.stamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.robot.Robot;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.EntryMatches;
import orgami.app.model.Filter;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.app.write.Change;
import orgami.app.write.SelectedEntry;
import orgami.app.write.TimeBlock;
import orgami.engine.operations.When;
import orgami.engine.preferences.Preferences;

/** The views with hours when they show only those of the working day, here from 8 to 18. */
@ExtendWith(HeadlessFx.class)
class WorkingDayTest extends ShownView<Control> {
  /** Which way the hours go. */
  private enum Way {
    DOWN,
    ALONG
  }

  private static final String HOURS =
      "agenda.day_start_hour = 8\nagenda.day_end_hour = 18\ncalendar.hours.only_working_day = ";
  private static final String ONLY = HOURS + "true\n";
  private static final String ALL = HOURS + "false\n";

  private static final String TEXT =
      entry("Run", MONDAY, "06:00-07:00")
          + entry("Swim", MONDAY, "07:15-08:00")
          + entry("TODO Water", MONDAY, "07:30-09:00")
          + entry("Choir", MONDAY, "10:00-11:30")
          + entry("Paint", MONDAY, "17:00-19:30")
          + entry("Film", MONDAY, "20:00-22:00")
          + entry("Market", MONDAY, "")
          + entry("Lamp", MONDAY.plusDays(1), "14:00-15:00");

  private static final CalendarChanges CHANGES =
      new CalendarChanges() {
        @Override
        public Optional<String> obstacle(SelectedEntry entry) {
          return Optional.empty();
        }

        @Override
        public void submit(Change change, Consumer<Result> done) {
          done.accept(new Result.Nothing());
        }
      };

  private final AtomicReference<When> created = new AtomicReference<>();
  private final List<Object> intents = new ArrayList<>();
  private volatile LocalDateTime now = MONDAY.atTime(12, 0);

  private static String entry(String title, LocalDate day, String time) {
    return "* " + title + "\n" + stamp(day, time) + "\n";
  }

  private TimeGridModel model(String settings, String text, int days) {
    Preferences preferences = SampleMonth.preferences(settings);
    return SampleGrid.model(
        SampleAgenda.outline(preferences, text),
        preferences,
        MONDAY,
        days,
        now.toLocalDate(),
        Filter.NONE,
        Language.ENGLISH);
  }

  private void show(Way way, String settings, int days) {
    boolean down = way == Way.DOWN;
    show(way, model(settings, TEXT, days), down ? 900 : 1000, down ? 700 : 420);
  }

  private void show(Way way, TimeGridModel model, double width, double height) {
    Messages messages = Messages.load(Language.ENGLISH);
    show(
        () -> {
          HoursView made =
              way == Way.DOWN
                  ? new TimeGridView(messages, () -> now)
                  : new WeekLineView(messages, () -> now);
          made.setHandler(intents::add);
          made.setOnCreate(created::set);
          made.setDateChanges(CHANGES);
          made.show(model, EntryMatches.SAME_FILES);
          return (Control) made;
        },
        width,
        height);
  }

  private void change(String settings, int days) {
    TimeGridModel model = model(settings, TEXT, days);
    on(() -> ((HoursView) view).show(model, EntryMatches.SAME_FILES));
  }

  private Optional<EntryChip> find(String title) {
    return visible(EntryChip.class).stream()
        .filter(chip -> chip.item().title().equals(title))
        .findFirst();
  }

  private EntryChip chip(String title) {
    return find(title).orElseThrow();
  }

  private String spoken(String title) {
    EntryChip chip = chip(title);
    return HeadlessFx.call(chip::getAccessibleText);
  }

  private Bounds hours() {
    return bounds(HeadlessFx.call(() -> view.lookup(".grid-viewport")));
  }

  private static double start(Way way, Bounds bounds) {
    return way == Way.DOWN ? bounds.getMinY() : bounds.getMinX();
  }

  private static double end(Way way, Bounds bounds) {
    return way == Way.DOWN ? bounds.getMaxY() : bounds.getMaxX();
  }

  /** Returns where a minute is on the axis of time, if all the ten hours are in sight. */
  private double at(Way way, double minute) {
    Bounds hours = hours();
    double all = end(way, hours) - start(way, hours);
    double whole =
        way == Way.DOWN
            ? HeadlessFx.call(() -> ((TimeGridSkin) view.getSkin()).hourHeight()) * 10
            : HeadlessFx.call(() -> ((WeekLineSkin) view.getSkin()).hourWidth()) * 10;
    assertTrue(whole <= all, "all the hours are in sight");
    return start(way, hours) + (minute - 480) / 600 * whole;
  }

  private String text(MoreMark mark) {
    return HeadlessFx.call(() -> ((Label) mark.getChildrenUnmodifiable().getFirst()).getText());
  }

  private long shown(String selector) {
    return HeadlessFx.call(() -> view.lookupAll(selector).stream().filter(Node::isVisible).count());
  }

  // --- What is drawn -----------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void onlyTheWorkingDayIsShown(Way way) {
    show(way, ALL, 1);
    assertTrue(find("Water").isPresent());
    assertEquals(List.of(), visible(MoreMark.class));
    assertEquals(List.of("no", "no"), beyond("Water"));

    change(ONLY, 1);
    // From the first hour to the last, and nothing to scroll to.
    Bounds hours = hours();
    assertEquals(0, shown(".scroll-bar"));
    assertEquals(start(way, hours), at(way, 480), 0.01);
    assertTrue(end(way, hours) - at(way, 1080) < 10, "the hours fill the view");
    assertEquals(0, shown(".outside-hours") - emptyShades());

    // Cut at the edges.
    assertEquals(start(way, hours), start(way, bounds(chip("Water"))), 3);
    assertEquals(at(way, 540), end(way, bounds(chip("Water"))), 3);
    assertEquals(List.of("hours", "no"), beyond("Water"));
    assertEquals(at(way, 1020), start(way, bounds(chip("Paint"))), 3);
    assertEquals(at(way, 1080), end(way, bounds(chip("Paint"))), 3);
    assertEquals(List.of("no", "hours"), beyond("Paint"));
    assertEquals(List.of("no", "no"), beyond("Choir"));
    assertTrue(states(chip("Water")).contains("continues-before"));
    assertTrue(states(chip("Paint")).contains("continues-after"));
    assertTrue(spoken("Water").contains("begins before the hours shown"));
    assertTrue(spoken("Paint").contains("goes on after the hours shown"));
    assertTrue(spoken("Paint").contains("19:30"));

    // Counted at the edges, and nowhere else.
    for (String title : List.of("Run", "Swim", "Film")) {
      assertTrue(find(title).isEmpty(), title);
    }
    List<MoreMark> marks = visible(MoreMark.class);
    assertEquals(List.of("2 earlier", "1 later"), marks.stream().map(this::text).toList());
    assertEquals(
        List.of("Before the hours shown: 2 entries", "After the hours shown: 1 entry"),
        marks.stream().map(mark -> HeadlessFx.call(mark::getAccessibleText)).toList());
    assertTrue(end(way, bounds(marks.getFirst())) <= start(way, hours) + 1);
    assertTrue(start(way, bounds(marks.getLast())) >= end(way, hours));
    Snapshots.save("calendar-only-working-day-" + (way == Way.DOWN ? "day" : "line"), scene);

    change(ALL, 1);
    assertEquals(2, shown(".outside-hours") - emptyShades());
    assertEquals(List.of(), visible(MoreMark.class));
  }

  private long emptyShades() {
    return HeadlessFx.call(() ->
        view.lookupAll(".outside-hours").stream()
            .filter(Node::isVisible)
            .filter(node ->
                node.getLayoutBounds().getWidth() == 0 || node.getLayoutBounds().getHeight() == 0)
            .count());
  }

  /** Whether an entry goes on beyond the start and the end of its chip. */
  private List<String> beyond(String title) {
    EntryChip chip = chip(title);
    String text = HeadlessFx.call(chip::getAccessibleText);
    return List.of(
        text.contains("begins before the hours shown") ? "hours" : "no",
        text.contains("goes on after the hours shown") ? "hours" : "no");
  }

  @ParameterizedTest
  @EnumSource
  void aWeekHasTheNumbersOfItsDays(Way way) {
    show(way, model(ONLY + "calendar.shade_weekends = true", TEXT, 7), 1000, 560);
    assertEquals(2, visible(MoreMark.class).size());
    assertTrue(find("Lamp").isPresent());
    Snapshots.save(
        "calendar-only-working-day-week-" + (way == Way.DOWN ? "columns" : "lines"), scene);
  }

  @ParameterizedTest
  @EnumSource
  void theLineOfNowIsThereInTheHoursOnly(Way way) {
    show(way, ONLY, 1);
    assertEquals(1, shown(".now-line"));
    now = MONDAY.atTime(7, 59);
    show(way, ONLY, 1);
    assertEquals(0, shown(".now-line"));
    change(ALL, 1);
    assertEquals(1, shown(".now-line"));
    now = MONDAY.atTime(18, 0);
    show(way, ONLY, 1);
    assertEquals(0, shown(".now-line"));
    assertEquals(0, shown(".now-time"));
  }

  @ParameterizedTest
  @CsvSource({"DOWN, 330, 420", "DOWN, 300, 700", "ALONG, 460, 300", "ALONG, 600, 260"})
  void aNarrowWeekFits(Way way, double width, double height) {
    show(way, model(ONLY + "calendar.week.show_weekends = false", TEXT, 5), width, height);
    List<MoreMark> marks = visible(MoreMark.class);
    assertEquals(2, marks.size());
    for (MoreMark mark : marks) {
      Bounds bounds = bounds(mark);
      assertTrue(bounds.getMinX() >= 0 && bounds.getMaxX() <= width, bounds + "");
      assertTrue(bounds.getMinY() >= 0 && bounds.getMaxY() <= height, bounds + "");
      Label label = (Label) mark.getChildrenUnmodifiable().getFirst();
      assertTrue(
          HeadlessFx.call(() -> label.prefWidth(-1) <= mark.getWidth() + 1), "the number is whole");
    }
    if (width == 330 || width == 460) {
      Snapshots.save(
          "calendar-only-working-day-narrow-" + (way == Way.DOWN ? "columns" : "lines"), scene);
    }
  }

  // --- The keyboard ------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void theNumbersAreReachedAndOpenedWithTheKeys(Way way) {
    show(way, ONLY, 2);
    KeyCode next = way == Way.DOWN ? KeyCode.DOWN : KeyCode.RIGHT;
    on(() -> ((HoursView) view).goTo(MONDAY));
    List<String> passed = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      type(next);
      passed.add(selected());
    }
    assertEquals(List.of("Market", "+Run", "Water", "Choir", "Paint", "+Film"), passed);
    type(KeyCode.ENTER);
    assertEquals(1, popups());
    type(KeyCode.ESCAPE);
    assertEquals(List.of(), intents);
  }

  private String selected() {
    GridCursor cursor = HeadlessFx.call(() -> ((HoursView) view).selectionProperty().get());
    return (cursor.more() ? "+" : "") + cursor.item().orElseThrow().title();
  }

  private static long popups() {
    return HeadlessFx.call(
        () -> Window.getWindows().stream().filter(PopupWindow.class::isInstance).count());
  }

  @ParameterizedTest
  @EnumSource
  void aClickOnANumberOpensItsEntries(Way way) {
    show(way, ONLY, 1);
    click(visible(MoreMark.class).getFirst());
    assertEquals(1, popups());
    type(KeyCode.ESCAPE);
    // Nothing is made on the place of the numbers.
    Bounds later = bounds(visible(MoreMark.class).getLast());
    double x = way == Way.DOWN ? later.getMinX() + 1 : later.getCenterX();
    double y = way == Way.DOWN ? later.getMaxY() + 2 : later.getMaxY() + 20;
    fire(view, MouseEvent.MOUSE_CLICKED, x, y, 2);
    Bounds earlier = bounds(visible(MoreMark.class).getFirst());
    fire(
        view,
        MouseEvent.MOUSE_CLICKED,
        way == Way.DOWN ? earlier.getMinX() : earlier.getCenterX(),
        way == Way.DOWN ? earlier.getMaxY() + 1 : earlier.getMaxY() + 20,
        2);
    assertNull(created.get());
  }

  private void fire(Node node, EventType<MouseEvent> type, double x, double y, int clicks) {
    on(() -> {
      var inScene = view.localToScene(x, y);
      var screen = view.localToScreen(x, y);
      Event.fireEvent(
          node,
          new MouseEvent(
              type,
              inScene.getX(),
              inScene.getY(),
              screen.getX(),
              screen.getY(),
              MouseButton.PRIMARY,
              clicks,
              false,
              false,
              false,
              false,
              type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED,
              false,
              false,
              true,
              false,
              type != MouseEvent.MOUSE_DRAGGED,
              new PickResult(node, inScene.getX(), inScene.getY())));
    });
  }

  private void drag(Way way, Node node, double fromMinute, double toMinute) {
    Bounds day = bounds(visible(DayHeading.class).getLast());
    double across = way == Way.DOWN ? day.getCenterX() : day.getCenterY();
    for (var step :
        List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_DRAGGED, MouseEvent.MOUSE_DRAGGED)) {
      double minute = step == MouseEvent.MOUSE_PRESSED ? fromMinute : toMinute;
      double along = at(way, minute);
      fire(node, step, way == Way.DOWN ? across : along, way == Way.DOWN ? along : across, 1);
    }
  }

  // --- Gestures ----------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "DOWN, 600, 1300, 600, 1080",
    "ALONG, 600, 1300, 600, 1080",
    "DOWN, 600, 100, 480, 615",
    "ALONG, 600, 100, 480, 615"
  })
  void aNewEntryIsDrawnWithinTheHours(Way way, int from, int to, int start, int end) {
    show(way, ONLY, 2);
    Node grid = HeadlessFx.call(() -> view.lookup(".grid-viewport"));
    drag(way, grid, from + 1, to);
    Bounds last = bounds(visible(DayHeading.class).getLast());
    fire(
        grid,
        MouseEvent.MOUSE_RELEASED,
        way == Way.DOWN ? last.getCenterX() : at(way, to),
        way == Way.DOWN ? at(way, to) : last.getCenterY(),
        1);

    assertEquals(start, created.get().start().orElseThrow().toMinutes());
    assertEquals(end, created.get().end().orElseThrow().toMinutes());
  }

  @ParameterizedTest
  @CsvSource({
    "DOWN, 1400, 17:00-18:00", "ALONG, 1400, 17:00-18:00", "DOWN, 0, 08:00-09:00",
    "ALONG, 0, 08:00-09:00", "DOWN, 660, 10:30-11:30", "ALONG, 660, 10:30-11:30"
  })
  void anEntryIsNotDraggedBeyondTheHours(Way way, int to, String expected) {
    show(way, ONLY, 2);
    drag(way, chip("Lamp"), 870, to);
    assertEquals(expected, ghost());
    type(KeyCode.ESCAPE);
  }

  private String ghost() {
    return HeadlessFx.call(this::ghostNow);
  }

  private String ghostNow() {
    List<DateGestures.Ghost> ghosts = gestures().ghosts();
    if (ghosts.isEmpty()) {
      return "unmoved";
    }
    Slot slot = ghosts.getFirst().slot();
    return slot.start().toLocalTime() + "-" + slot.end().orElseThrow().toLocalTime();
  }

  private DateGestures gestures() {
    return view instanceof TimeGridView grid ? grid.gestures() : ((WeekLineView) view).gestures();
  }

  @ParameterizedTest
  @EnumSource
  void theKeysDoNotMoveAnEntryBeyondTheHours(Way way) {
    show(way, ONLY, 2);
    KeyCode later = way == Way.DOWN ? KeyCode.DOWN : KeyCode.RIGHT;
    KeyCode earlier = way == Way.DOWN ? KeyCode.UP : KeyCode.LEFT;
    click(chip("Lamp"));
    assertEquals(List.of("17:00-18:00", "08:00-09:00"), held(later, 30, earlier, 60));
    // What is beyond an edge already goes no further, and may come back.
    click(chip("Paint"));
    assertEquals(List.of("unmoved", "16:30-19:00"), held(later, 3, earlier, 2));
  }

  /** Moves the entry of the cursor one way and then another, and returns where it was held. */
  private List<String> held(KeyCode first, int times, KeyCode second, int more) {
    List<String> places = new ArrayList<>();
    on(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.ALT);
      for (int i = 0; i < times; i++) {
        robot.keyType(first);
      }
      places.add(ghostNow());
      for (int i = 0; i < more; i++) {
        robot.keyType(second);
      }
      places.add(ghostNow());
      robot.keyType(KeyCode.ESCAPE);
      robot.keyRelease(KeyCode.ALT);
    });
    return places;
  }

  @ParameterizedTest
  @EnumSource
  void aRangeOfTheKeysStaysInTheHours(Way way) {
    show(way, ONLY, 2);
    KeyCode later = way == Way.DOWN ? KeyCode.DOWN : KeyCode.RIGHT;
    on(() -> ((HoursView) view).goTo(MONDAY.plusDays(1)));
    on(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.SHIFT);
      for (int i = 0; i < 80; i++) {
        robot.keyType(later);
      }
      robot.keyRelease(KeyCode.SHIFT);
    });
    type(KeyCode.ENTER);
    assertTrue(created.get().start().orElseThrow().toMinutes() >= 480);
    assertEquals(1080, created.get().end().orElseThrow().toMinutes());
  }

  @ParameterizedTest
  @EnumSource
  void entriesOfAListComeIntoTheHours(Way way) {
    show(way, ONLY, 2);
    EntryChip lamp = chip("Lamp");
    ComingEntries coming = new ComingEntries(List.of(lamp.item().row()), lamp.item().tint(), 60);
    Bounds day = bounds(visible(DayHeading.class).getLast());
    double along = at(way, 1075);
    on(() ->
        ((HoursView) view)
            .bring(
                coming,
                way == Way.DOWN ? day.getCenterX() : along,
                way == Way.DOWN ? along : day.getCenterY(),
                false));
    TimeBlock block = HeadlessFx.call(() -> ((HoursView) view).takeIn().orElseThrow());
    assertEquals(1020, block.start().orElseThrow().toMinutes());
  }

  @Test
  void aCutEndHasNoHandle() {
    show(Way.ALONG, ONLY, 2);
    click(chip("Paint"));
    assertEquals(1, shown(".bar-handle"));
    click(chip("Choir"));
    assertEquals(2, shown(".bar-handle"));
  }

  @ParameterizedTest
  @EnumSource
  void aDoubleClickStartsAnEntryInTheHours(Way way) {
    show(way, ONLY + "calendar.gestures.new_entry_with_end = true", 2);
    Bounds day = bounds(visible(DayHeading.class).getLast());
    double along = at(way, 1078);
    Node grid = HeadlessFx.call(() -> view.lookup(".grid-viewport"));
    fire(
        grid,
        MouseEvent.MOUSE_CLICKED,
        way == Way.DOWN ? day.getCenterX() : along,
        way == Way.DOWN ? along : day.getCenterY(),
        2);
    assertEquals(1065, created.get().start().orElseThrow().toMinutes());
    assertEquals(1080, created.get().end().orElseThrow().toMinutes());
  }

  @Test
  void aDayWithoutAnythingOutsideHasNoPlaceForNumbers() {
    show(Way.DOWN, model(ONLY, entry("Choir", MONDAY, "10:00-11:30"), 1), 900, 700);
    assertEquals(700, hours().getMaxY(), 1);
    assertFalse(find("Choir").isEmpty());
  }
}
