package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.stamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.robot.Robot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.EntryMatches;
import orgami.app.model.Filter;
import orgami.app.model.RowIntent;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.engine.operations.When;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.timestamp.ClockTime;

/**
 * What the keys of {@code [calendar.hours]} and {@code [calendar.gestures]} change in the two views
 * that have hours.
 */
@ExtendWith(HeadlessFx.class)
class HoursPreferencesTest extends ShownView<Control> {
  /** Which way the hours go. */
  private enum Way {
    DOWN,
    ALONG
  }

  private static final String BUSY =
      entry("TODO Water", MONDAY, "09:00-10:30")
          + entry("Choir", MONDAY, "09:15-10:30")
          + entry("Paint", MONDAY, "09:20-10:30")
          + entry("Read", MONDAY, "09:25-10:30")
          + entry("Market", MONDAY, "")
          + entry("Fair", MONDAY, "")
          + entry("Garden", MONDAY, "")
          + "* TODO Rent\nDEADLINE: "
          + stamp(MONDAY, "")
          + "\n"
          + entry("DONE Lamp", MONDAY.plusDays(1), "14:00-15:00")
          + entry("Boat", MONDAY.plusDays(2), "18:00-19:00");

  private final List<RowIntent> intents = new ArrayList<>();
  private final AtomicReference<When> created = new AtomicReference<>();
  private volatile LocalDateTime now = MONDAY.atTime(12, 0);

  private static String entry(String title, LocalDate day, String time) {
    return "* " + title + "\n" + stamp(day, time) + "\n";
  }

  private TimeGridModel model(String settings, LocalDate first, int days) {
    Preferences preferences = SampleMonth.preferences(settings);
    return SampleGrid.model(
        SampleAgenda.outline(preferences, BUSY),
        preferences,
        first,
        days,
        now.toLocalDate(),
        Filter.NONE,
        Language.ENGLISH);
  }

  private void show(Way way, String settings) {
    show(way, settings, MONDAY, 3);
  }

  private void show(Way way, String settings, LocalDate first, int days) {
    TimeGridModel model = model(settings, first, days);
    Messages messages = Messages.load(Language.ENGLISH);
    show(
        () -> {
          HoursView made =
              way == Way.DOWN
                  ? new TimeGridView(messages, () -> now)
                  : new WeekLineView(messages, () -> now);
          made.setHandler(intents::add);
          made.setOnCreate(created::set);
          made.show(model, EntryMatches.SAME_FILES);
          return (Control) made;
        },
        900,
        way == Way.DOWN ? 700 : 420);
  }

  private void change(String settings) {
    TimeGridModel model = model(settings, MONDAY, 3);
    on(() -> ((HoursView) view).show(model, EntryMatches.SAME_FILES));
  }

  private double start(Way way, Bounds bounds) {
    return way == Way.DOWN ? bounds.getMinY() : bounds.getMinX();
  }

  /** Returns how far down, or along, the hours in sight a minute of the day is, from 0 to 1. */
  private double place(Way way, int minute) {
    Node hours = HeadlessFx.call(() -> view.lookup(".grid-viewport"));
    Bounds sight = bounds(hours);
    double length = way == Way.DOWN ? sight.getHeight() : sight.getWidth();
    return (at(way, minute) - start(way, sight)) / length;
  }

  /** Returns where a minute of the day is on the axis of time. */
  private double at(Way way, int minute) {
    List<Node> lines =
        HeadlessFx.call(() ->
            view.lookupAll(".hour-line").stream()
                .sorted((a, b) ->
                    Double.compare(
                        start(way, a.getBoundsInParent()), start(way, b.getBoundsInParent())))
                .toList());
    double first = start(way, bounds(lines.get(0)));
    return first + (start(way, bounds(lines.get(1))) - first) * minute / 60;
  }

  private List<Node> visible(String selector) {
    return HeadlessFx.call(
        () -> view.lookupAll(selector).stream().filter(Node::isVisible).toList());
  }

  private List<String> titles(DayArrangement.Place... places) {
    return visible(EntryChip.class).stream()
        .filter(chip -> List.of(places).contains(chip.where()))
        .map(chip -> chip.item().title())
        .toList();
  }

  private void save(Way way, String key) {
    Snapshots.save("calendar-" + key + (way == Way.DOWN ? "-columns" : "-lines"), scene);
  }

  // --- [calendar.hours] ------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void aDayOpensAtItsStartOrAtTheTimeThatItIs(Way way) {
    show(way, "");
    double usual = place(way, 7 * 60);
    assertTrue(usual >= 0 && usual < 0.1, "the first hour of the day is the first in sight");

    // It is followed at once, and does not hold the user afterwards.
    change("calendar.hours.open_at = \"now\"");
    assertEquals(1 / 3.0, place(way, 12 * 60), 0.01);
    save(way, "hours-open-at");
    change("calendar.hours.open_at = \"now\"\ncalendar.hours.show_now = false");
    assertEquals(1 / 3.0, place(way, 12 * 60), 0.01);

    change("");
    assertEquals(usual, place(way, 7 * 60), 0.01);
  }

  @ParameterizedTest
  @EnumSource
  void daysWithoutTodayOpenAtTheirStart(Way way) {
    show(way, "calendar.hours.open_at = \"now\"", MONDAY.plusDays(1), 2);

    double first = place(way, 7 * 60);
    assertTrue(first >= 0 && first < 0.1);
  }

  @ParameterizedTest
  @EnumSource
  void theHoursOutsideTheDayAreShadedOrNot(Way way) {
    show(way, "");
    assertEquals(2, visible(".outside-hours").size());

    change("calendar.hours.shade_outside = false");
    assertEquals(0, visible(".outside-hours").size());
    save(way, "hours-shade-outside");
  }

  @ParameterizedTest
  @EnumSource
  void theLineOfNowIsThereOrNot(Way way) {
    show(way, "");
    assertEquals(1, visible(".now-line").size());

    change("calendar.hours.show_now = false");
    assertEquals(0, visible(".now-line").size());
    assertEquals(0, visible(way == Way.DOWN ? ".now-dot" : ".now-time").size());
    save(way, "hours-show-now");
  }

  @Test
  void theLaneHasAsManyLinesAsWanted() {
    show(Way.DOWN, "");
    assertEquals(List.of("Market", "Fair", "Garden"), titles(DayArrangement.Place.ALL_DAY));

    change("calendar.hours.lane_lines = 2");
    // The line of what is hidden is one of the two.
    assertEquals(List.of("Market"), titles(DayArrangement.Place.ALL_DAY));
    assertEquals(
        List.of(2), visible(MoreMark.class).stream().map(mark -> mark.items().size()).toList());
    save(Way.DOWN, "hours-lane-lines");
  }

  @Test
  void deadlinesHaveTheirLaneOrAreAmongTheWholeDays() {
    show(Way.DOWN, "");
    assertEquals(2, visible(".lane-name").size());

    change("calendar.hours.deadlines = \"with-all-day\"");
    assertEquals(1, visible(".lane-name").size());
    List<EntryChip> lane =
        visible(EntryChip.class).stream()
            .filter(chip -> chip.where() != DayArrangement.Place.HOURS)
            .toList();
    assertEquals(
        List.of("Market", "Fair", "Garden", "Rent"),
        lane.stream().map(chip -> chip.item().title()).toList());
    // It still looks like a deadline, and has the line after the others.
    assertTrue(states(lane.getLast()).contains("deadline"));
    assertTrue(bounds(lane.getLast()).getMinY() > bounds(lane.get(2)).getMinY());
    save(Way.DOWN, "hours-deadlines");
  }

  @ParameterizedTest
  @EnumSource
  void noMoreEntriesThanWantedAreSideBySide(Way way) {
    show(way, "");
    assertEquals(0, hiddenHours());

    change("calendar.hours.max_columns = 2");
    assertEquals(
        2, titles(DayArrangement.Place.HOURS).stream().filter(BUSY_TIME::contains).count());
    assertEquals(2, hiddenHours());
    save(way, "hours-max-columns");
  }

  private static final List<String> BUSY_TIME = List.of("Water", "Choir", "Paint", "Read");

  /** Returns how many entries of the busy time have no chip. */
  private long hiddenHours() {
    return visible(MoreMark.class).stream()
        .flatMap(mark -> mark.items().stream())
        .filter(item -> BUSY_TIME.contains(item.title()))
        .count();
  }

  // --- [calendar.gestures] ---------------------------------------------------

  private void fire(Node node, EventType<MouseEvent> type, Point2D at, int clicks, boolean alt) {
    on(() -> {
      Point2D inScene = view.localToScene(at);
      Point2D screen = view.localToScreen(at);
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
              alt,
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

  /** Returns a place of the last day at a minute. */
  private Point2D empty(Way way, int minute) {
    Bounds day = bounds(visible(DayHeading.class).getLast());
    return way == Way.DOWN
        ? new Point2D(day.getCenterX(), at(way, minute))
        : new Point2D(at(way, minute), day.getCenterY());
  }

  private Node hours() {
    return HeadlessFx.call(() -> view.lookup(".grid-viewport"));
  }

  @ParameterizedTest
  @CsvSource({
    "DOWN, '', false, 09:00-10:15",
    "ALONG, '', false, 09:00-10:15",
    "DOWN, '', true, 09:00-10:10",
    "DOWN, drag_step_minutes = 30, false, 09:00-10:00",
    "ALONG, drag_step_minutes = 60, false, 09:00-10:00",
    "DOWN, fine_step_minutes = 1, true, 09:00-10:11",
    "ALONG, fine_step_minutes = 1, true, 09:00-10:11"
  })
  void aRangeIsDrawnByTheStepsWanted(Way way, String key, boolean alt, String expected) {
    show(way, key.isEmpty() ? "" : "calendar.gestures." + key);
    // With Alt the drawing began before the finer steps: its first step is the usual one.
    fire(hours(), MouseEvent.MOUSE_PRESSED, empty(way, 540), 1, alt);
    fire(hours(), MouseEvent.MOUSE_DRAGGED, empty(way, 560), 1, alt);
    // A bit more than the middle of a pixel, whatever its size.
    fire(hours(), MouseEvent.MOUSE_DRAGGED, empty(way, 611), 1, alt);
    fire(hours(), MouseEvent.MOUSE_RELEASED, empty(way, 611), 1, alt);

    When when = created.get();
    assertEquals(expected, time(when.start().orElseThrow()) + "-" + time(when.end().orElseThrow()));
  }

  private static String time(ClockTime time) {
    return "%02d:%02d".formatted(time.toMinutes() / 60, time.toMinutes() % 60);
  }

  @ParameterizedTest
  @EnumSource
  void theKeysTakeTheStepWanted(Way way) {
    show(way, "calendar.gestures.drag_step_minutes = 30");
    KeyCode on = way == Way.DOWN ? KeyCode.DOWN : KeyCode.RIGHT;
    on(() -> ((HoursView) view).goTo(MONDAY));
    on(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.SHIFT);
      robot.keyType(on);
      robot.keyType(on);
      robot.keyRelease(KeyCode.SHIFT);
    });
    type(KeyCode.ENTER);

    When when = created.get();
    assertEquals(60, when.end().orElseThrow().toMinutes() - when.start().orElseThrow().toMinutes());
  }

  @ParameterizedTest
  @EnumSource
  void aDoubleClickStartsAnEntryOrNot(Way way) {
    show(way, "");
    fire(hours(), MouseEvent.MOUSE_CLICKED, empty(way, 620), 2, false);
    assertEquals(620 - 620 % 15, created.get().start().orElseThrow().toMinutes());
    assertTrue(created.get().end().isEmpty());

    change("calendar.gestures.new_entry_with_end = true\nagenda.default_event_minutes = 45");
    fire(hours(), MouseEvent.MOUSE_CLICKED, empty(way, 620), 2, false);
    assertEquals(615, created.get().start().orElseThrow().toMinutes());
    assertEquals(660, created.get().end().orElseThrow().toMinutes());

    created.set(null);
    change("calendar.gestures.double_click_creates = false");
    fire(hours(), MouseEvent.MOUSE_CLICKED, empty(way, 620), 2, false);
    assertNull(created.get());
  }

  @ParameterizedTest
  @EnumSource
  void anEntryIsOpenedWithOneClickOrTwo(Way way) {
    show(way, "");
    EntryChip chip =
        visible(EntryChip.class).stream()
            .filter(found -> found.item().title().equals("Lamp"))
            .findFirst()
            .orElseThrow();
    Bounds bounds = bounds(chip);
    Point2D middle = new Point2D(bounds.getCenterX(), bounds.getCenterY());
    fire(chip, MouseEvent.MOUSE_CLICKED, middle, 1, false);
    assertEquals(List.of(), intents);
    fire(chip, MouseEvent.MOUSE_CLICKED, middle, 2, false);
    assertEquals(1, intents.size());

    change("calendar.gestures.open_with = \"click\"");
    intents.clear();
    fire(chip, MouseEvent.MOUSE_CLICKED, middle, 1, false);
    // The second click of who is used to two asks for nothing more.
    fire(chip, MouseEvent.MOUSE_CLICKED, middle, 2, false);
    assertEquals(1, intents.size());
    assertTrue(intents.getFirst() instanceof RowIntent.Open);
  }
}
