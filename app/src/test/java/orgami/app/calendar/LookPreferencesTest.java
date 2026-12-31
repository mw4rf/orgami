package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.stamp;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Year;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.EntryMatches;
import orgami.app.model.Filter;
import orgami.app.platform.SystemEvent;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.engine.preferences.CalendarEntries;
import orgami.engine.preferences.Preferences;

/**
 * What the keys of {@code [calendar.month]}, {@code [calendar.list]}, {@code [calendar.year]} and
 * {@code [calendar.entries]} change in the views.
 */
@ExtendWith(HeadlessFx.class)
class LookPreferencesTest extends ShownView<Control> {
  /** A Wednesday. The first of the month is a Sunday, and the last a Tuesday. */
  private static final LocalDate TODAY = LocalDate.of(2026, 3, 11);

  private static final YearMonth MARCH = YearMonth.of(2026, 3);

  /** From a Monday to a Sunday: four weeks are all of it. */
  private static final YearMonth FEBRUARY = YearMonth.of(2027, 2);

  private static final String TEXT =
      entry("TODO Water", TODAY, "09:00-10:30")
          + entry("DONE Lamp", TODAY, "14:00-15:00")
          + entry("DONE Rake", TODAY, "")
          + entry("Boat", LocalDate.of(2026, 2, 25), "18:00-19:00")
          + entry("Tent", LocalDate.of(2026, 4, 2), "")
          + entry("Swim", TODAY.plusDays(3), "");

  private final Messages messages = Messages.load(Language.ENGLISH);
  private final List<LocalDate> asked = new ArrayList<>();
  private final List<LocalDate> opened = new ArrayList<>();

  private static String entry(String title, LocalDate day, String time) {
    return "* " + title + "\n" + stamp(day, time) + "\n";
  }

  // --- [calendar.month] ------------------------------------------------------

  private static MonthGridModel month(String settings, YearMonth month) {
    Preferences preferences = SampleMonth.preferences(settings);
    return SampleMonth.model(
        SampleAgenda.outline(preferences, TEXT),
        preferences,
        month,
        TODAY,
        Filter.NONE,
        Language.ENGLISH);
  }

  private MonthGridView showMonth(String settings) {
    MonthGridModel model = month(settings, MARCH);
    show(
        () -> {
          MonthGridView made = new MonthGridView(messages);
          made.setOnOtherMonth(asked::add);
          made.setOnOpenDay(opened::add);
          made.show(model);
          return made;
        },
        900,
        700);
    return (MonthGridView) view;
  }

  private void change(String settings) {
    change(month(settings, MARCH));
  }

  private void change(MonthGridModel model) {
    on(() -> ((MonthGridView) view).show(model, EntryMatches.SAME_FILES));
  }

  private List<LocalDate> cells() {
    return visible(MonthCell.class).stream().map(cell -> cell.day().date()).toList();
  }

  private MonthCell cell(LocalDate day) {
    return visible(MonthCell.class).stream()
        .filter(cell -> cell.day().date().equals(day))
        .findFirst()
        .orElseThrow();
  }

  /** Clicks on a day where no entry can be. */
  private void clickNumber(LocalDate day) {
    MonthCell cell = cell(day);
    click(HeadlessFx.call(() -> cell.lookup(".cell-number")));
  }

  private List<String> labels(String selector) {
    return HeadlessFx.call(() ->
        view.lookupAll(selector).stream()
            .filter(Node::isVisible)
            .map(node -> ((Label) node).getText())
            .toList());
  }

  private EntryChip chip(String title) {
    return visible(EntryChip.class).stream()
        .filter(chip -> chip.item().title().equals(title))
        .findFirst()
        .orElseThrow();
  }

  private List<String> texts(EntryChip chip) {
    return visible(ChipText.class).stream()
        .filter(text -> text.getParent() == chip && !text.getText().isEmpty())
        .sorted((a, b) -> Double.compare(a.getLayoutX(), b.getLayoutX()))
        .map(Label::getText)
        .toList();
  }

  @Test
  void theWeeksHaveTheirNumbersOrNot() {
    showMonth("");
    assertEquals(List.of("9", "10", "11", "12", "13", "14"), labels(".week-number"));
    double before = bounds(visible(MonthCell.class).getFirst()).getMinX();

    change("calendar.month.week_numbers = false");
    assertEquals(List.of(), labels(".week-number"));
    // The days take their place.
    assertTrue(before > 12);
    assertEquals(0, bounds(visible(MonthCell.class).getFirst()).getMinX());
    Snapshots.save("calendar-month-week-numbers", scene);
  }

  @Test
  void aMonthHasSixWeeksOrThoseThatItNeeds() {
    showMonth("");
    double before = bounds(cell(TODAY)).getHeight();
    change("calendar.month.weeks = \"needed\"");
    assertEquals(6 * 7, cells().size());

    // March 2026 needs six, from the Sunday; February 2027 four; April 2026 five.
    change(month("calendar.month.weeks = \"needed\"", YearMonth.of(2026, 4)));
    assertEquals(5 * 7, cells().size());
    assertEquals(5, labels(".week-number").size());
    assertTrue(bounds(cells(5 * 7 - 1)).getHeight() > before);
    assertEquals(700, bounds(cells(5 * 7 - 1)).getMaxY());
    Snapshots.save("calendar-month-weeks", scene);

    change(month("calendar.month.weeks = \"needed\"", FEBRUARY));
    assertEquals(4 * 7, cells().size());
    assertEquals(FEBRUARY.atEndOfMonth(), cells().getLast());
    // The day after is in another month, which is asked for.
    on(() -> ((MonthGridView) view).goTo(FEBRUARY.atEndOfMonth()));
    type(KeyCode.DOWN);
    assertEquals(List.of(FEBRUARY.atEndOfMonth().plusDays(7)), asked);
  }

  private MonthCell cells(int index) {
    return visible(MonthCell.class).get(index);
  }

  @Test
  void theDaysOfOtherMonthsArePaleOrNotThere() {
    MonthGridView month = showMonth("");
    assertEquals(42, cells().size());
    assertEquals("Boat", chip("Boat").item().title());

    change("calendar.month.other_months = \"hidden\"");
    assertEquals(IntStream.rangeClosed(1, 31).mapToObj(MARCH::atDay).toList(), cells());
    assertTrue(
        month.modelProperty().get().days().stream()
            .filter(day -> !MARCH.equals(YearMonth.from(day.date())))
            .allMatch(day -> day.items().isEmpty()));
    Snapshots.save("calendar-month-other-months", scene);

    // The keyboard stays in the month until it leaves it.
    on(() -> month.goTo(MARCH.atDay(1)));
    type(KeyCode.HOME);
    assertEquals(MARCH.atDay(1), day(month));
    on(() -> month.goTo(MARCH.atEndOfMonth()));
    type(KeyCode.END);
    assertEquals(MARCH.atEndOfMonth(), day(month));
    assertEquals(List.of(), asked);
    type(KeyCode.RIGHT);
    assertEquals(List.of(MARCH.atEndOfMonth().plusDays(1)), asked);

    // Nothing can be dropped where there is no day: above the second Monday.
    Bounds monday = bounds(cell(MARCH.atDay(2)));
    double x = monday.getCenterX();
    assertEquals(
        Optional.of(MARCH.atDay(2)), HeadlessFx.call(() -> month.dayAt(x, monday.getCenterY())));
    assertEquals(Optional.empty(), HeadlessFx.call(() -> month.dayAt(x, monday.getMinY() - 10)));
    // A screen reader counts the days that are there, and what is on them.
    int chips = visible(EntryChip.class).size();
    assertEquals(
        31 + chips,
        HeadlessFx.call(() -> month.queryAccessibleAttribute(AccessibleAttribute.ITEM_COUNT)));
  }

  private static LocalDate day(MonthGridView month) {
    return HeadlessFx.call(() -> month.selectionProperty().get().day().orElseThrow());
  }

  @Test
  void anEntryOfAMonthHasItsEndOrNot() {
    showMonth("");
    assertEquals("9:00", chip("Water").item().time());

    change("calendar.month.show_end_time = true");
    assertEquals("9:00–10:30", chip("Water").item().time());
    assertTrue(texts(chip("Water")).contains("9:00–10:30"));
    Snapshots.save("calendar-month-show-end-time", scene);

    SystemEvent event =
        SystemEvent.timed(
            "Dentist",
            TODAY.atTime(LocalTime.of(11, 0)),
            TODAY.atTime(LocalTime.of(12, 0)),
            "Home",
            Optional.empty(),
            Optional.empty());
    change(
        new SystemEventItems(List.of(event), messages)
            .in(month("calendar.month.show_end_time = true", MARCH)));
    assertEquals("11:00–12:00", chip("Dentist").item().time());
  }

  @Test
  void aClickOpensADayOrOnlyGoesToIt() {
    MonthGridView month = showMonth("");
    LocalDate day = MARCH.atDay(18);
    clickNumber(day);
    assertEquals(List.of(day), opened);

    opened.clear();
    change("calendar.month.click_opens_day = false");
    clickNumber(day);
    assertEquals(day, day(month));
    assertEquals(List.of(), opened);
    // Enter still does.
    type(KeyCode.ENTER);
    assertEquals(List.of(day), opened);
  }

  // --- [calendar.list] -------------------------------------------------------

  private static TimelineModel list(String settings) {
    Preferences preferences = SampleMonth.preferences(settings);
    return SampleTimeline.model(
        SampleAgenda.outline(preferences, TEXT),
        preferences,
        TimelinePeriod.around(TODAY, 7),
        TODAY,
        Filter.NONE,
        Language.ENGLISH);
  }

  @Test
  void theListHasTheDaysWithoutAnythingOrNot() {
    TimelineModel usual = list("");
    assertEquals(
        List.of(TODAY, TODAY.plusDays(3)), usual.days().stream().map(TimelineDay::date).toList());

    TimelineModel all = list("calendar.list.empty_days = true");
    assertEquals(
        TODAY.minusDays(7).datesUntil(TODAY.plusDays(8)).toList(),
        all.days().stream().map(TimelineDay::date).toList());
    assertEquals(3, all.days().get(7).items().size());
    show(
        () -> {
          TimelineView made = new TimelineView(messages);
          made.show(all);
          return made;
        },
        700,
        500);
    Snapshots.save("calendar-list-empty-days", scene);
  }

  // --- [calendar.year] -------------------------------------------------------

  @Test
  void theColoursOfTheYearHaveTheStepsWanted() {
    LocalDate day = LocalDate.of(2026, 5, 4);
    String text =
        entry("a", day, "").repeat(2)
            + entry("b", day.plusDays(1), "").repeat(5)
            + entry("c", day.plusDays(2), "").repeat(11);
    assertEquals(List.of(2, 3, 4), densities(year("", text), day));

    YearModel other = year("calendar.year.steps = [2, 4, 6, 10]", text);
    assertEquals(List.of(1, 2, 4), densities(other, day));
    show(
        () -> {
          YearView made = new YearView(messages);
          made.show(other);
          return made;
        },
        980,
        700);
    assertEquals(
        1,
        visible(YearDay.class).stream().filter(node -> states(node).contains("density-4")).count());
    Snapshots.save("calendar-year-steps", scene);
  }

  private static YearModel year(String settings, String text) {
    Preferences preferences = SampleMonth.preferences(settings);
    return YearRequestTest.model(
        SampleAgenda.outline(preferences, text), preferences, Year.of(2026), TODAY, Filter.NONE);
  }

  private static List<Integer> densities(YearModel model, LocalDate first) {
    return first.datesUntil(first.plusDays(3)).map(model::density).toList();
  }

  // --- [calendar.entries] ----------------------------------------------------

  private boolean isStruck(EntryChip chip) {
    return HeadlessFx.call(() -> ((Text) chip.lookup(".chip-title .text")).isStrikethrough());
  }

  @Test
  void aFinishedEntryIsPaleOrStruckThroughOrLikeTheOthers() {
    showMonth("");
    assertTrue(states(chip("Lamp")).contains("done"));
    assertFalse(isStruck(chip("Lamp")));
    assertFalse(states(chip("Water")).contains("done"));

    change("calendar.entries.done_look = \"strike\"");
    assertFalse(states(chip("Lamp")).contains("done"));
    assertTrue(isStruck(chip("Lamp")));
    assertFalse(isStruck(chip("Water")));
    Snapshots.save("calendar-entries-done-look", scene);

    change("calendar.entries.done_look = \"normal\"");
    assertFalse(states(chip("Lamp")).contains("done"));
    assertFalse(isStruck(chip("Lamp")));
  }

  @Test
  void anEntryHasItsTimeAndItsKeywordOrNot() {
    showMonth("");
    assertEquals(List.of("9:00", "Water"), texts(chip("Water")));

    change("calendar.entries.show = [\"keyword\"]");
    assertEquals(List.of("TODO", "Water"), texts(chip("Water")));
    assertEquals(List.of("DONE", "Rake"), texts(chip("Rake")));

    change("calendar.entries.show = []");
    assertEquals(List.of("Water"), texts(chip("Water")));
    assertEquals(List.of("Rake"), texts(chip("Rake")));
    // A screen reader still says all of it.
    assertTrue(chip("Water").getAccessibleText().contains("TODO"));
    assertTrue(chip("Water").getAccessibleText().contains("9:00–10:30"));
    Snapshots.save("calendar-entries-show", scene);

    change("calendar.entries.show = [\"time\"]");
    assertEquals(List.of("9:00", "Water"), texts(chip("Water")));
    // What is moved says when it will be.
    assertEquals("11:00", chip("Water").item().at("11:00").shownTime());
    CalendarEntries none =
        SampleMonth.preferences("calendar.entries.show = []").calendar().entries();
    assertFalse(none.shows(CalendarEntries.Detail.TIME));
  }
}
