package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.stamp;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.robot.Robot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.controls.MiniMonth;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.EntryMatches;
import orgami.app.model.Filter;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.app.write.Change;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.WorkspaceAgenda;

/**
 * What {@code weekend_days}, {@code shade_weekends} and the two {@code show_weekends} change in the
 * views of the calendar.
 */
@ExtendWith(HeadlessFx.class)
class WeekendsTest extends ShownView<Control> {
  private static final LocalDate WEDNESDAY = MONDAY.plusDays(2);
  private static final LocalDate FRIDAY = MONDAY.plusDays(4);
  private static final LocalDate SATURDAY = MONDAY.plusDays(5);
  private static final YearMonth MARCH = YearMonth.of(2026, 3);
  private static final String SHADED = "calendar.shade_weekends = true\n";
  private static final String NO_WEEK = "calendar.week.show_weekends = false\n";
  private static final String NO_MONTH = "calendar.month.show_weekends = false\n";

  private static final String TEXT =
      entry("TODO Water", MONDAY, "09:00-10:30")
          + entry("Choir", WEDNESDAY, "14:00-15:30")
          + entry("Paint", FRIDAY, "10:00-11:00")
          + entry("Hike", SATURDAY, "09:00-12:00")
          + entry("Fair", SATURDAY, "")
          + "* TODO Rent\nDEADLINE: "
          + stamp(MONDAY.plusDays(6), "")
          + "\n* Trip\n<2026-03-06 Fri>--<2026-03-09 Mon>\n";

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

  private final Messages messages = Messages.load(Language.ENGLISH);
  private final List<LocalDate> asked = new ArrayList<>();
  private volatile LocalDateTime now = WEDNESDAY.atTime(12, 0);

  private static String entry(String title, LocalDate day, String time) {
    return "* " + title + "\n" + stamp(day, time) + "\n";
  }

  /** As the page of the calendar asks for a week. */
  private TimeGridModel week(String settings, LocalDate first) {
    Preferences preferences = SampleMonth.preferences(settings);
    List<FileOutline> files = List.of(SampleAgenda.outline(preferences, TEXT));
    TimeGridRequest request =
        new TimeGridRequest(
                first,
                7,
                Filter.NONE,
                preferences,
                files,
                WorkspaceAgenda.of(files, preferences.agenda()),
                now.toLocalDate())
            .without(preferences.calendar().hiddenInWeek());
    return CompletableFuture.supplyAsync(() -> request.evaluate(messages, EntryColors.byCategory()))
        .join();
  }

  private void showWeek(boolean lines, String settings) {
    showWeek(lines, settings, 900, lines ? 420 : 700);
  }

  private void showWeek(boolean lines, String settings, double width, double height) {
    TimeGridModel model = week(settings, MONDAY);
    show(
        () -> {
          HoursView made =
              lines ? new WeekLineView(messages, () -> now) : new TimeGridView(messages, () -> now);
          made.setDateChanges(CHANGES);
          made.show(model, EntryMatches.SAME_FILES);
          return (Control) made;
        },
        width,
        height);
  }

  private void changeWeek(String settings) {
    TimeGridModel model = week(settings, MONDAY);
    on(() -> hours().show(model, EntryMatches.SAME_FILES));
  }

  private HoursView hours() {
    return (HoursView) view;
  }

  private LocalDate day() {
    return HeadlessFx.call(() ->
        view instanceof MonthGridView month
            ? month.selectionProperty().get().day().orElseThrow()
            : hours().selectionProperty().get().day().orElseThrow());
  }

  private List<Region> shades() {
    return visible(Region.class).stream()
        .filter(node -> node.getStyleClass().contains("weekend-shade"))
        .toList();
  }

  private static List<LocalDate> workdays() {
    return MONDAY.datesUntil(SATURDAY).toList();
  }

  /** Moves the entry of the cursor, and returns the days on which it was held. */
  private List<LocalDate> held(KeyCode... keys) {
    List<LocalDate> places = new ArrayList<>();
    on(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.ALT);
      for (KeyCode key : keys) {
        robot.keyType(key);
        places.add(ghost());
      }
      robot.keyType(KeyCode.ESCAPE);
      robot.keyRelease(KeyCode.ALT);
    });
    return places;
  }

  // --- The shade ---------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theDaysOfTheWeekendAreShadedInAWeek(boolean lines) {
    showWeek(lines, "");
    assertEquals(0, shades().size());

    changeWeek(SHADED);
    List<Region> shades = shades();
    assertEquals(2, shades.size());
    List<DayHeading> days = visible(DayHeading.class);
    for (Region shade : shades) {
      Bounds bounds = bounds(shade);
      long covered =
          days.subList(5, 7).stream()
              .map(this::bounds)
              .filter(day -> bounds.contains(day.getCenterX(), day.getCenterY()))
              .count();
      assertEquals(1, covered);
    }
    Snapshots.save("calendar-shade-weekends-" + (lines ? "lines" : "columns"), scene);

    changeWeek(SHADED + "calendar.weekend_days = [\"friday\"]");
    assertEquals(1, shades().size());
    Bounds friday = bounds(days.get(4));
    assertTrue(bounds(shades().getFirst()).contains(friday.getCenterX(), friday.getCenterY()));
    changeWeek(SHADED + "calendar.weekend_days = []");
    assertEquals(0, shades().size());
  }

  /** It is not the grey of the hours outside the day, nor the column of today. */
  @Test
  void theShadeIsLikeNoOther() {
    now = SATURDAY.atTime(12, 0);
    showWeek(false, SHADED);
    Region shade = shades().getFirst();
    HeadlessFx.run(() -> {
      for (String other : List.of(".outside-hours", ".today-column")) {
        Region found = (Region) view.lookup(other);
        assertFalse(
            shade
                .getBackground()
                .getFills()
                .getFirst()
                .getFill()
                .equals(found.getBackground().getFills().getFirst().getFill()));
      }
      assertTrue(shade.getOpacity() > 0);
    });
  }

  @Test
  void theDaysOfTheWeekendAreShadedInAMonth() {
    showMonth("");
    assertEquals(0, shades().size());
    changeMonth(SHADED);
    assertEquals(12, shades().size());
    for (Region shade : shades()) {
      LocalDate day = ((MonthCell) shade.getParent()).day().date();
      assertTrue(
          Set.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY).contains(day.getDayOfWeek()), day + "");
    }
    Snapshots.save("calendar-shade-weekends-month", scene);
    changeMonth(SHADED + "calendar.weekend_days = [\"friday\"]");
    assertEquals(6, shades().size());
  }

  @Test
  void theDaysOfTheWeekendAreShadedInAYear() {
    show(
        () -> {
          YearView made = new YearView(messages);
          made.show(year(""));
          return made;
        },
        1000,
        760);
    assertEquals(0, shades().size());
    on(() -> ((YearView) view).show(year(SHADED)));
    assertEquals(104, shades().size());
    Snapshots.save("calendar-shade-weekends-year", scene);
  }

  private static YearModel year(String settings) {
    Preferences preferences = SampleMonth.preferences(settings);
    return YearRequestTest.model(
        SampleAgenda.outline(preferences, TEXT), preferences, Year.of(2026), MONDAY, Filter.NONE);
  }

  @Test
  void theDaysOfTheWeekendAreShadedInTheSmallMonth() {
    MiniMonth month = HeadlessFx.call(() -> new MiniMonth(messages, WEDNESDAY));
    scene = Snapshots.show(HeadlessFx.call(() -> new StackPane(month)), 260, 260);
    assertEquals(0, shadesOf(month));
    on(() -> month.setShaded(Set.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)));
    assertEquals(12, shadesOf(month));
    Snapshots.save("calendar-shade-weekends-small", scene);
    on(() -> month.setShaded(Set.of()));
    assertEquals(0, shadesOf(month));
  }

  private static long shadesOf(Node month) {
    return HeadlessFx.call(
        () -> month.lookupAll(".weekend-shade").stream().filter(Node::isVisible).count());
  }

  // --- A week without them -----------------------------------------------------

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aWeekIsWithoutItsWeekend(boolean lines) {
    showWeek(lines, "");
    assertEquals(7, visible(DayHeading.class).size());
    Bounds before = bounds(visible(DayHeading.class).getFirst());

    changeWeek(NO_WEEK);
    assertEquals(
        workdays(), hours().modelProperty().get().days().stream().map(GridDay::date).toList());
    List<DayHeading> days = visible(DayHeading.class);
    assertEquals(5, days.size());
    // The others take their place.
    Bounds after = bounds(days.getFirst());
    assertTrue(
        lines ? after.getHeight() > before.getHeight() : after.getWidth() > before.getWidth());
    assertEquals(
        Set.of("Water", "Choir", "Paint", "Trip"),
        Set.copyOf(visible(EntryChip.class).stream().map(chip -> chip.item().title()).toList()));
    // Nor is what is hidden told by a screen reader.
    HeadlessFx.run(() -> {
      int count = (int) view.queryAccessibleAttribute(AccessibleAttribute.ITEM_COUNT);
      for (int i = 0; i < count; i++) {
        Node item = (Node) view.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, i);
        assertFalse(item != null && item.getAccessibleText().contains("Saturday"));
      }
    });
    Snapshots.save("calendar-week-without-weekends-" + (lines ? "lines" : "columns"), scene);

    changeWeek(NO_WEEK + "calendar.weekend_days = [\"wednesday\"]");
    assertEquals(6, visible(DayHeading.class).size());
    assertFalse(
        hours().modelProperty().get().days().stream()
            .anyMatch(day -> day.date().equals(WEDNESDAY)));
    // Today has no line of the time if it is not there.
    assertEquals(0, nowLines());
    changeWeek(NO_WEEK + "calendar.weekend_days = []");
    assertEquals(7, visible(DayHeading.class).size());
    assertEquals(1, nowLines());
  }

  private long nowLines() {
    return visible(Node.class).stream()
        .filter(node -> node.getStyleClass().contains("now-line"))
        .count();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theLineOfNowIsOnItsDayAfterOnesThatAreHidden(boolean lines) {
    now = FRIDAY.atTime(12, 0);
    showWeek(lines, NO_WEEK + "calendar.weekend_days = [\"tuesday\"]");
    Bounds friday = bounds(visible(DayHeading.class).get(3));
    Bounds line = bounds(HeadlessFx.call(() -> view.lookup(".now-line")));
    if (!lines) {
      assertEquals(friday.getCenterX(), line.getCenterX(), 2);
    }
    assertEquals(1, nowLines());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theKeysPassOverHiddenDays(boolean lines) {
    KeyCode next = lines ? KeyCode.DOWN : KeyCode.RIGHT;
    showWeek(lines, NO_WEEK + "calendar.weekend_days = [\"wednesday\", \"sunday\"]");
    on(() -> hours().goTo(MONDAY));
    type(next);
    assertEquals(MONDAY.plusDays(1), day());
    type(next);
    assertEquals(MONDAY.plusDays(3), day());
    type(next, next, next, next);
    assertEquals(SATURDAY, day());

    // A date that is not there takes nobody to another one.
    on(() -> hours().goTo(WEDNESDAY));
    assertEquals(SATURDAY, day());
    on(hours()::leave);
    assertEquals(Optional.empty(), HeadlessFx.call(() -> hours().selectionProperty().get().day()));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void anEntryIsMovedOverHiddenDaysAndNeverToOne(boolean lines) {
    KeyCode next = lines ? KeyCode.DOWN : KeyCode.RIGHT;
    showWeek(lines, NO_WEEK + "calendar.weekend_days = [\"tuesday\", \"saturday\", \"sunday\"]");
    click(
        visible(EntryChip.class).stream()
            .filter(chip -> chip.item().title().equals("Water"))
            .findFirst()
            .orElseThrow());
    LocalDate thursday = MONDAY.plusDays(3);
    assertEquals(
        List.of(WEDNESDAY, thursday, FRIDAY, FRIDAY, thursday),
        held(next, next, next, next, lines ? KeyCode.UP : KeyCode.LEFT));
  }

  private LocalDate ghost() {
    DateGestures gestures =
        switch (view) {
          case TimeGridView grid -> grid.gestures();
          case WeekLineView grid -> grid.gestures();
          case MonthGridView grid -> grid.gestures();
          default -> throw new AssertionError(view);
        };
    return gestures.ghosts().getFirst().slot().start().toLocalDate();
  }

  @ParameterizedTest
  @CsvSource({"false, 320, 500", "true, 460, 300"})
  void aNarrowWeekFits(boolean lines, double width, double height) {
    showWeek(lines, NO_WEEK + SHADED, width, height);
    List<DayHeading> days = visible(DayHeading.class);
    assertEquals(5, days.size());
    for (DayHeading day : days) {
      Bounds bounds = bounds(day);
      assertTrue(bounds.getMinX() >= 0 && bounds.getMaxX() <= width);
    }
  }

  // --- A month without them ----------------------------------------------------

  private MonthGridModel month(String settings, YearMonth month) {
    Preferences preferences = SampleMonth.preferences(settings);
    return SampleMonth.model(
        SampleAgenda.outline(preferences, TEXT),
        preferences,
        month,
        now.toLocalDate(),
        Filter.NONE,
        Language.ENGLISH);
  }

  private void showMonth(String settings) {
    showMonth(settings, 900);
  }

  private void showMonth(String settings, double width) {
    MonthGridModel model = month(settings, MARCH);
    show(
        () -> {
          MonthGridView made = new MonthGridView(messages);
          made.setOnOtherMonth(asked::add);
          made.setDateChanges(CHANGES);
          made.show(model);
          return made;
        },
        width,
        700);
  }

  private void changeMonth(String settings) {
    changeMonth(month(settings, MARCH));
  }

  private void changeMonth(MonthGridModel model) {
    on(() -> ((MonthGridView) view).show(model, EntryMatches.SAME_FILES));
  }

  private List<LocalDate> cells() {
    return visible(MonthCell.class).stream().map(cell -> cell.day().date()).toList();
  }

  private List<String> labels(String selector) {
    return HeadlessFx.call(() ->
        view.lookupAll(selector).stream()
            .filter(Node::isVisible)
            .map(node -> ((Label) node).getText())
            .toList());
  }

  @Test
  void aMonthIsWithoutItsWeekends() {
    showMonth("");
    assertEquals(42, cells().size());
    double before = bounds(visible(MonthCell.class).getFirst()).getWidth();
    List<String> weeks = labels(".week-number");

    changeMonth(NO_MONTH);
    assertEquals(30, cells().size());
    assertTrue(
        cells().stream().allMatch(day -> day.getDayOfWeek().compareTo(DayOfWeek.FRIDAY) <= 0));
    assertEquals(weeks, labels(".week-number"));
    assertTrue(bounds(visible(MonthCell.class).getFirst()).getWidth() > before);
    // To the edge, without a gap for the days that are not there.
    double end =
        visible(MonthCell.class).stream()
            .mapToDouble(cell -> bounds(cell).getMaxX())
            .max()
            .orElseThrow();
    assertEquals(900, end, 1);
    assertFalse(
        visible(EntryChip.class).stream()
            .anyMatch(chip -> Set.of("Hike", "Fair", "Rent").contains(chip.item().title())));
    Snapshots.save("calendar-month-without-weekends", scene);

    changeMonth(NO_MONTH + "calendar.weekend_days = [\"wednesday\"]");
    assertEquals(36, cells().size());
    assertFalse(cells().contains(WEDNESDAY));
    // All the days of the week are no weekend, but a month without a day.
    changeMonth(
        NO_MONTH
            + "calendar.weekend_days = [\"monday\", \"tuesday\", \"wednesday\", \"thursday\","
            + " \"friday\", \"saturday\", \"sunday\"]");
    assertEquals(42, cells().size());
  }

  @Test
  void aMonthWithoutWeekendsHasTheWeeksThatItNeeds() {
    // The first is a Sunday, whose week has no other day of the month.
    showMonth(NO_MONTH + "calendar.month.weeks = \"needed\"");
    assertEquals(MONDAY, cells().getFirst());
    assertEquals(5 * 5, cells().size());
    assertEquals(List.of("10", "11", "12", "13", "14"), labels(".week-number"));

    changeMonth(NO_MONTH + "calendar.month.other_months = \"hidden\"");
    assertEquals(22, cells().size());
    assertEquals(
        IntStream.rangeClosed(1, 31)
            .mapToObj(MARCH::atDay)
            .filter(day -> day.getDayOfWeek().compareTo(DayOfWeek.FRIDAY) <= 0)
            .toList(),
        cells());
  }

  @Test
  void theKeysPassOverTheWeekendsOfAMonth() {
    showMonth(NO_MONTH);
    MonthGridView month = (MonthGridView) view;
    on(() -> month.goTo(FRIDAY));
    type(KeyCode.RIGHT);
    assertEquals(MONDAY.plusDays(7), day());
    type(KeyCode.LEFT);
    assertEquals(FRIDAY, day());
    type(KeyCode.HOME);
    assertEquals(MONDAY, day());
    type(KeyCode.END);
    assertEquals(FRIDAY, day());
    type(KeyCode.DOWN);
    assertEquals(FRIDAY.plusDays(7), day());
    assertEquals(List.of(), asked);

    // The first is a Sunday: before the Monday is the last Friday of the month before.
    on(() -> month.goTo(MONDAY));
    type(KeyCode.LEFT);
    assertEquals(LocalDate.of(2026, 2, 27), day());
    // The same day of the month after is a Saturday: the next one that is there.
    asked.clear();
    changeMonth(NO_MONTH);
    on(() -> month.goTo(LocalDate.of(2026, 3, 4)));
    type(KeyCode.PAGE_DOWN);
    assertEquals(List.of(LocalDate.of(2026, 4, 6)), asked);
    changeMonth(month(NO_MONTH, YearMonth.of(2026, 4)));
    assertEquals(LocalDate.of(2026, 4, 6), day());

    on(month::leave);
    assertEquals(Optional.empty(), HeadlessFx.call(() -> month.selectionProperty().get().day()));
  }

  @Test
  void anEntryOfAMonthIsNotMovedToAHiddenDay() {
    showMonth(NO_MONTH);
    click(
        visible(EntryChip.class).stream()
            .filter(chip -> chip.item().title().equals("Paint"))
            .findFirst()
            .orElseThrow());
    assertEquals(List.of(MONDAY.plusDays(7)), held(KeyCode.RIGHT));
    // Every place under the names of the days is a day that is there.
    Set<LocalDate> found =
        HeadlessFx.call(() ->
            IntStream.range(0, 900)
                .mapToObj(x -> ((MonthGridView) view).dayAt(x, 200))
                .flatMap(Optional::stream)
                .collect(Collectors.toSet()));
    assertEquals(5, found.size());
    assertTrue(found.stream().allMatch(day -> day.getDayOfWeek().compareTo(DayOfWeek.FRIDAY) <= 0));
  }

  @Test
  void aNarrowMonthFits() {
    showMonth(NO_MONTH + SHADED, 300);
    for (MonthCell cell : visible(MonthCell.class)) {
      assertTrue(bounds(cell).getMaxX() <= 300);
      assertTrue(bounds(cell).getWidth() > 30);
    }
  }
}
