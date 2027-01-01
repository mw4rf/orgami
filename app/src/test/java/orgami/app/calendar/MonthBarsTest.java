package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.stamp;
import static orgami.app.calendar.SampleMonth.MARCH;
import static orgami.app.calendar.SampleMonth.model;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DayReminders;
import orgami.app.model.RowIntent;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.testing.FakeEventSource;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.engine.preferences.CalendarEntries;

/** The month of the journal layout: an entry of several days is one bar (plan/UI.md §3). */
@ExtendWith(HeadlessFx.class)
class MonthBarsTest extends ShownView<MonthGridView> {
  private final List<String> told = new ArrayList<>();

  // --- Help ------------------------------------------------------------------

  private static String entry(String title, LocalDate day, String time) {
    return "* " + title + "\n" + stamp(day, time) + "\n";
  }

  private static String range(String title, int from, int to) {
    return "* "
        + title
        + "\n"
        + stamp(MONDAY.plusDays(from), "")
        + "--"
        + stamp(MONDAY.plusDays(to), "")
        + "\n";
  }

  private static MonthGridModel of(String... entries) {
    return model(String.join("", entries), MARCH);
  }

  private void show(MonthGridModel model, Language language, double width, double height) {
    show(
        () -> {
          MonthGridView grid = new MonthGridView(Messages.load(language));
          grid.daysJoinedProperty().set(true);
          grid.setHandler(intent -> {
            if (intent instanceof RowIntent.Open(var row)) {
              told.add("entry " + row.plainTitle());
            }
          });
          grid.setOnOpenDay(day -> {
            told.add("day " + (day.toEpochDay() - MONDAY.toEpochDay()));
            grid.openDay(day, new SampleBand("A day"));
          });
          grid.setOnCloseDay(() -> {
            told.add("close");
            grid.closeDay();
          });
          grid.setOnCreate(_ -> told.add("create"));
          grid.show(model);
          return grid;
        },
        width,
        height);
  }

  private void show(MonthGridModel model) {
    show(model, Language.ENGLISH, 900, 700);
  }

  /** Says each line of some days from the Monday on: a title, "-" for a line left out, "+N". */
  private static List<String> lines(MonthLines lines, MonthGridModel model, int count) {
    int first = model.indexOf(MONDAY);
    return IntStream.range(first, first + count)
        .mapToObj(i -> {
          MonthLines.Day day = lines.days().get(i);
          List<String> texts = new ArrayList<>();
          for (MonthLines.Shown shown : day.shown()) {
            while (texts.size() < shown.line()) {
              texts.add("-");
            }
            texts.add(shown.item().title() + (shown.joined() ? "=" : ""));
          }
          if (!day.hidden().isEmpty()) {
            while (!day.beside() && texts.size() < day.moreLine()) {
              texts.add("-");
            }
            texts.add("+" + day.hidden().size());
          }
          return String.join(" ", texts);
        })
        .toList();
  }

  private static List<String> bars(MonthLines lines, MonthGridModel model) {
    int first = model.indexOf(MONDAY);
    return lines.bars().stream()
        .map(bar ->
            (bar.before() ? "<" : "")
                + bar.items().getFirst().title()
                + " "
                + (bar.first() - first)
                + "-"
                + (bar.last() - first)
                + (bar.after() ? ">" : "")
                + (bar.shortened() ? "+" : ""))
        .toList();
  }

  private List<EntryChip> bars() {
    return visible(EntryChip.class).stream()
        .filter(chip -> HeadlessFx.call(() -> chip.getStyleClass().contains("month-bar")))
        .toList();
  }

  private MonthCell cell(int day) {
    return visible(MonthCell.class).stream()
        .filter(cell -> cell.day().date().equals(MONDAY.plusDays(day)))
        .findFirst()
        .orElseThrow();
  }

  private GridCursor cursor() {
    return HeadlessFx.call(() -> view.selectionProperty().get());
  }

  private static ChipText text(EntryChip chip, String part) {
    return HeadlessFx.call(() -> (ChipText) chip.lookup(part));
  }

  // --- The lines ---------------------------------------------------------------

  @Test
  void aRangeHasOneBarInEachWeekAboveTheEntriesOfOneDay() {
    MonthGridModel model =
        of(entry("a", MONDAY.plusDays(4), "08:00"), range("Fair", 3, 8), range("Trip", 4, 5));
    MonthLines lines = MonthLines.joined(model.days(), 5, false);
    assertEquals(List.of("Fair 3-6>", "Trip 4-5", "<Fair 7-8"), bars(lines, model));
    assertEquals(
        List.of("", "", "", "Fair=", "Fair= Trip= a", "Fair= Trip=", "Fair=", "Fair=", "Fair=", ""),
        lines(lines, model, 10));
    // The entry is the one of the day: the keyboard and a screen reader have it once each day.
    assertEquals(
        List.of(1, 2, 3, 4),
        lines.bars().getFirst().items().stream()
            .map(item -> item.reason().part().orElseThrow().day())
            .toList());
  }

  @Test
  void aBarKeepsItsLineAndIsHiddenWhole() {
    // On the third day the first line is free, and stays so.
    MonthGridModel model =
        of(range("One", 0, 1), range("Two", 1, 3), entry("a", MONDAY.plusDays(2), ""));
    assertEquals(
        List.of("One=", "One= Two=", "- Two= a", "- Two=", ""),
        lines(MonthLines.joined(model.days(), 3, false), model, 5));
    // With two lines the last one is for "+N", on every day of the bar.
    MonthLines low = MonthLines.joined(model.days(), 2, false);
    assertEquals(List.of("One=", "One= +1", "a +1", "- +1", ""), lines(low, model, 5));
    assertEquals(List.of("One 0-1"), bars(low, model));
    // Without the other entry the bar has the last line.
    MonthGridModel free = of(range("One", 0, 1), range("Two", 1, 3));
    assertEquals(
        List.of("One=", "One= Two=", "- Two=", "- Two=", ""),
        lines(MonthLines.joined(free.days(), 2, false), free, 5));
  }

  /** The weekend is not shown: a bar goes on over it, and has no piece in it. */
  @Test
  void aBarGoesOverTheDaysThatAreNotShown() {
    MonthGridModel model = of(range("Fair", 3, 8), range("Rest", 5, 6), range("Trip", 4, 5));
    MonthLines lines = MonthLines.joined(model.days(), 5, false, Set.of(5, 6));
    assertEquals(
        List.of("", "", "", "Fair=", "Fair= Trip=", "", "", "Fair=", "Fair=", ""),
        lines(lines, model, 10));
    assertTrue(bars(lines, model).stream().noneMatch(bar -> bar.contains("Rest")));
  }

  /** Whatever the lines, each entry of a day is shown once or counted once. */
  @Test
  void nothingIsLostAndNothingIsOverAnother() {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < 40; i++) {
      int from = i * 7 % 25 - 5;
      text.append(
          i % 3 == 0
              ? entry("e" + i, MONDAY.plusDays(from), i % 2 == 0 ? "09:00" : "")
              : range("r" + i, from, from + 1 + i % 9));
    }
    MonthGridModel model = of(text.toString());
    for (int lines = 1; lines < 12; lines++) {
      for (boolean beside : new boolean[] {false, true}) {
        MonthLines all = MonthLines.joined(model.days(), lines, beside);
        for (int i = 0; i < model.days().size(); i++) {
          int index = i;
          MonthLines.Day day = all.days().get(i);
          List<GridItem> found = new ArrayList<>(day.hidden());
          day.shown().forEach(shown -> found.add(shown.item()));
          List<GridItem> items = model.days().get(i).items();
          assertEquals(items.size(), found.size());
          assertTrue(found.containsAll(items));
          List<Integer> used =
              day.shown().stream().map(MonthLines.Shown::line).sorted().distinct().toList();
          assertEquals(day.shown().size(), used.size(), "one entry on a line");
          int most = used.isEmpty() ? -1 : used.getLast();
          assertTrue(most < (day.hidden().isEmpty() || day.beside() ? lines : day.moreLine()));
          assertTrue(day.hidden().isEmpty() || day.moreLine() < lines);
          assertEquals(
              day.shown().stream().filter(MonthLines.Shown::joined).count(),
              all.bars().stream()
                  .filter(bar -> bar.first() <= index && index <= bar.last())
                  .count());
        }
      }
    }
  }

  @Test
  void aDayWithOneLineHasItsFirstEntryAndTheNumberOfTheOthers() {
    MonthGridModel model =
        of(
            range("Fair", 1, 4),
            entry("a", MONDAY, "08:00"),
            entry("b", MONDAY, "09:00"),
            entry("c", MONDAY.plusDays(2), ""),
            entry("d", MONDAY.plusDays(5), ""));
    MonthLines lines = MonthLines.joined(model.days(), 1, true);
    assertEquals(
        List.of("a +1", "Fair=", "Fair= +1", "Fair=", "Fair=", "d", ""), lines(lines, model, 7));
    assertEquals(List.of("Fair 1-2>+", "<Fair 3-4"), bars(lines, model));
    // Not even a short title has room beside a number.
    MonthLines narrow = MonthLines.joined(model.days(), 1, false);
    assertEquals(List.of("+2", "Fair=", "+2", "Fair=", "Fair=", "d", ""), lines(narrow, model, 7));
  }

  // --- The month ---------------------------------------------------------------

  @Test
  void aBarIsDrawnOnceOverItsDays() {
    show(
        of(range("Trip along the coast with everybody", 2, 8), entry("a", MONDAY.plusDays(2), "")));
    List<EntryChip> bars = bars();
    assertEquals(2, bars.size());
    Bounds first = bounds(bars.getFirst());
    assertEquals(bounds(cell(2)).getMinX(), first.getMinX(), 4);
    assertEquals(bounds(cell(6)).getMaxX(), first.getMaxX(), 1);
    Bounds second = bounds(bars.getLast());
    assertEquals(bounds(cell(7)).getMinX(), second.getMinX(), 2);
    assertEquals(bounds(cell(8)).getMaxX(), second.getMaxX(), 4);
    for (EntryChip bar : bars) {
      assertEquals("Trip along the coast with everybody", text(bar, ".chip-title").getText());
      assertTrue(HeadlessFx.call(() -> bar.lookup(".chip-title").isVisible()));
      assertEquals("", text(bar, ".chip-time").getText(), "the bar says which days");
    }
    // The chips of the days are there for the pointer and for a screen reader only.
    for (int day = 2; day <= 8; day++) {
      MonthCell cell = cell(day);
      EntryChip chip =
          visible(EntryChip.class).stream()
              .filter(one -> one.getParent() == cell && one.item().title().startsWith("Trip"))
              .findFirst()
              .orElseThrow();
      assertEquals(0, HeadlessFx.call(chip::getOpacity));
      assertTrue(chip.getAccessibleText().contains((day - 1) + "/7"), chip.getAccessibleText());
    }

    on(() -> view.daysJoinedProperty().set(false));
    assertEquals(List.of(), bars());
    assertTrue(
        visible(EntryChip.class).stream()
            .allMatch(chip -> HeadlessFx.call(() -> chip.getOpacity() == 1)));
  }

  @Test
  void aBarHasTheTimeAtWhichItBegins() {
    show(
        of(
            "* Watch\n"
                + stamp(MONDAY, "21:00")
                + "--"
                + stamp(MONDAY.plusDays(1), "06:30")
                + "\n"));
    assertEquals("21:00", text(bars().getFirst(), ".chip-time").getText());
  }

  @Test
  void anEventOfTheSystemHasABarToo() {
    MonthGridModel model = of("* Nothing\n");
    SystemEvent event =
        SystemEvent.allDay(
            "Holidays",
            MONDAY,
            MONDAY.plusDays(3),
            "Home",
            Optional.of("#336699"),
            Optional.empty());
    show(new SystemEventItems(List.of(event), Messages.load(Language.ENGLISH)).in(model));
    assertEquals(1, bars().size());
    assertEquals(bounds(cell(3)).getMaxX(), bounds(bars().getFirst()).getMaxX(), 4);
  }

  @Test
  void aReminderOfTheSystemIsALineAfterTheEventsAndIsCountedInTheNumber() {
    Messages messages = Messages.load(Language.ENGLISH);
    SystemEvent event =
        SystemEvent.timed(
            "Concert",
            MONDAY.atTime(20, 0),
            MONDAY.atTime(22, 0),
            "Home",
            Optional.empty(),
            Optional.empty());
    FakeEventSource source =
        new FakeEventSource()
            .with(
                SystemReminder.onDay("Bread", MONDAY, "Errands"),
                SystemReminder.at("Call", MONDAY.atTime(9, 0), "Errands"),
                SystemReminder.at("Post", MONDAY.plusDays(2).atTime(9, 0), "Errands"));
    MonthGridModel entries = of(range("Trip", 0, 1), entry("Shop", MONDAY, ""));
    MonthGridModel events = new SystemEventItems(List.of(event), messages).in(entries);
    MonthGridModel model =
        new SystemReminderItems(
                source,
                entries.days().getFirst().date(),
                entries.days().getLast().date(),
                entries.today(),
                DayReminders.Rule.DEFAULT,
                messages,
                CalendarEntries.DEFAULTS)
            .in(events);
    assertEquals(
        List.of("Trip= Concert Shop Call Bread", "Trip=", "Post"),
        lines(MonthLines.joined(model.days(), 5, false), model, 3));
    assertEquals(
        List.of("Trip= Concert +3", "Trip="),
        lines(MonthLines.joined(model.days(), 3, false), model, 2));
    assertEquals(
        List.of("Concert Trip Shop +2", "Trip"),
        lines(MonthLines.separate(model.days(), 4), model, 2));

    show(model);
    assertEquals(1, bars().size());
    EntryChip post =
        visible(EntryChip.class).stream()
            .filter(chip -> chip.item().title().equals("Post"))
            .findFirst()
            .orElseThrow();
    assertEquals("9:00", text(post, ".chip-time").getText());
    assertTrue(states(post).contains("reminder"));
  }

  @Test
  void aClickOnABarSelectsTheEntryAndOpensTheDayUnderIt() {
    show(of(range("Trip", 1, 4)));
    MonthCell cell = cell(3);
    click(HeadlessFx.call(() -> cell.lookup(".entry-chip")));
    assertEquals(Optional.of(MONDAY.plusDays(3)), cursor().day());
    assertEquals("Trip", cursor().item().orElseThrow().title());
    assertEquals(List.of("day 3"), told);
    assertTrue(states(bars().getFirst()).contains("selected"));
    type(KeyCode.ESCAPE, KeyCode.RIGHT);
    assertEquals(Optional.of(MONDAY.plusDays(4)), cursor().day());
    assertFalse(states(bars().getFirst()).contains("selected"));
    type(KeyCode.ENTER, KeyCode.ENTER);
    assertTrue(states(bars().getFirst()).contains("selected"), "the keyboard goes there each day");
    type(KeyCode.ENTER);
    assertEquals(List.of("day 3", "day 4", "entry Trip"), told);
  }

  /** The band of the first click may have moved the bar away from under the second one. */
  @Test
  void aDoubleClickOnABarOpensTheEntry() {
    show(of(range("Trip", 22, 24)));
    MonthCell cell = cell(23);
    Node chip = HeadlessFx.call(() -> cell.lookup(".entry-chip"));
    HeadlessFx.run(() -> {
      Bounds at = chip.localToScreen(chip.getLayoutBounds());
      Robot robot = new Robot();
      robot.mouseMove(at.getCenterX(), at.getCenterY());
      robot.mouseClick(MouseButton.PRIMARY);
      scene.getRoot().applyCss();
      scene.getRoot().layout();
      robot.mouseClick(MouseButton.PRIMARY);
    });
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of("day 23", "entry Trip"), told);
  }

  @Test
  void inOneLineTheNumberIsBesideTheEntry() {
    MonthGridModel model =
        of(
            entry("Quarterly review of the plans", MONDAY, "08:00"),
            entry("b", MONDAY, "09:00"),
            range("Trip along the coast", 1, 4),
            entry("c", MONDAY.plusDays(2), ""));
    show(model, Language.ENGLISH, 700, 330);
    MonthCell monday = cell(0);
    EntryChip chip =
        visible(EntryChip.class).stream()
            .filter(one -> one.getParent() == monday)
            .findFirst()
            .orElseThrow();
    assertTrue(HeadlessFx.call(() -> chip.lookup(".chip-title").isVisible()));
    List<MoreMark> marks = visible(MoreMark.class);
    assertEquals(2, marks.size());
    assertEquals(bounds(chip).getMinY(), bounds(marks.getFirst()).getMinY());
    assertTrue(bounds(chip).getMaxX() < bounds(marks.getFirst()).getMinX());
    assertTrue(bounds(marks.getFirst()).getMaxX() < bounds(monday).getMaxX());
    assertEquals(2, bars().size());
    assertTrue(bounds(bars().getFirst()).getMaxX() < bounds(marks.getLast()).getMinX());
    assertTrue(bounds(bars().getLast()).getMinX() > bounds(marks.getLast()).getMaxX());
    // From the day to its entry, then to the number.
    on(() -> view.goTo(MONDAY));
    on(view::requestFocus);
    type(KeyCode.ENTER, KeyCode.ENTER, KeyCode.DOWN);
    assertTrue(cursor().more());

    // Narrow: the number alone.
    on(view::closeDay);
    on(() -> view.setMaxWidth(330));
    List<MoreMark> alone = visible(MoreMark.class);
    assertEquals(2, alone.getFirst().items().size());
  }

  /** In a low window the weeks are scrolled rather than drawn over one another. */
  @Test
  void aWeekHasRoomForALineHoweverLowTheViewIs() {
    show(of(range("Trip", 1, 10)), Language.ENGLISH, 700, 180);
    assertTrue(visible(ScrollBar.class).size() == 1);
    assertTrue(bounds(bars().getFirst()).getMaxY() <= bounds(cell(7)).getMinY());
    on(() -> view.goTo(MONDAY.plusDays(28)));
    type(KeyCode.LEFT, KeyCode.RIGHT);
    assertTrue(bounds(cell(28)).getMaxY() <= 181, "the keyboard brings its day in sight");
  }

  // --- To be looked at -----------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Language.class)
  void images(Language language) {
    MonthGridModel model =
        of(
            range("TODO Trip along the coast", 2, 9),
            range("Fair", 4, 5),
            range("Works in the kitchen", 24, 33),
            entry("Choir", MONDAY.plusDays(4), "09:00"),
            entry("Ferns", MONDAY.plusDays(5), ""),
            entry("Reading group", MONDAY.plusDays(3), "18:30"),
            entry("Market", MONDAY.plusDays(3), "17:00"));
    String name = "month-bars-" + language.name().toLowerCase(Locale.ROOT);
    show(model, language, 980, 700);
    Snapshots.save(name, scene);
    show(model, language, 620, 330);
    Snapshots.save(name + "-one-line", scene);
  }

  @ParameterizedTest
  @CsvSource({"980", "620"})
  void imagesOfAnOpenDay(double width) {
    show(
        of(range("Trip along the coast", 2, 9), entry("Choir", MONDAY.plusDays(4), "09:00")),
        Language.ENGLISH,
        width,
        600);
    MonthCell cell = cell(4);
    click(HeadlessFx.call(() -> cell.lookup(".entry-chip")));
    Snapshots.save("month-bars-open-" + (int) width, scene);
  }
}
