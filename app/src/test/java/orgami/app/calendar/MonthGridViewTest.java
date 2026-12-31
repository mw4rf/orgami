package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.stamp;
import static orgami.app.calendar.SampleMonth.MARCH;
import static orgami.app.calendar.SampleMonth.model;

import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.StackPane;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.EntryMatches;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PulseRecorder;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.theme.Theme;
import orgami.engine.preferences.InterfacePreferences;

@ExtendWith(HeadlessFx.class)
class MonthGridViewTest extends ShownView<MonthGridView> {
  private static final double WIDTH = 900;
  private static final double HEIGHT = 700;

  private final List<RowIntent> intents = new ArrayList<>();
  private final List<LocalDate> asked = new ArrayList<>();

  // --- Help ------------------------------------------------------------------

  private void show(MonthGridModel model) {
    show(model, Language.ENGLISH, WIDTH, HEIGHT);
  }

  private void show(MonthGridModel model, Language language, double width, double height) {
    show(
        () -> {
          MonthGridView grid = new MonthGridView(Messages.load(language));
          grid.setHandler(intents::add);
          grid.setOnOtherMonth(asked::add);
          grid.show(model);
          return grid;
        },
        width,
        height);
  }

  private MonthCell cell(LocalDate day) {
    return visible(MonthCell.class).stream()
        .filter(cell -> cell.day().date().equals(day))
        .findFirst()
        .orElseThrow();
  }

  /** Clicks on a day where no entry can be. */
  private void clickNumber(LocalDate day) {
    click(HeadlessFx.call(() -> cellNow(day).lookup(".cell-number")));
  }

  private MonthCell cellNow(LocalDate day) {
    return view.lookupAll(".month-cell").stream()
        .map(MonthCell.class::cast)
        .filter(cell -> cell.day().date().equals(day))
        .findFirst()
        .orElseThrow();
  }

  /** Returns the chips on a day, from the top. */
  private List<EntryChip> chips(LocalDate day) {
    MonthCell cell = cell(day);
    return visible(EntryChip.class).stream().filter(chip -> chip.getParent() == cell).toList();
  }

  private static List<String> titles(List<EntryChip> chips) {
    return chips.stream().map(chip -> chip.item().row().plainTitle()).toList();
  }

  /** Returns the texts of a chip that are in sight, from the left. */
  private List<String> texts(EntryChip chip) {
    return visible(ChipText.class).stream()
        .filter(text -> text.getParent() == chip && !text.getText().isEmpty())
        .sorted((a, b) -> Double.compare(a.getLayoutX(), b.getLayoutX()))
        .map(Label::getText)
        .toList();
  }

  private String selected() {
    return HeadlessFx.call(() ->
        view.selectionProperty()
            .get()
            .row()
            .map(EntryRow::plainTitle)
            .orElse(view.selectionProperty().get().more() ? "+N" : "none"));
  }

  private LocalDate day() {
    return HeadlessFx.call(() -> view.selectionProperty().get().day().orElseThrow());
  }

  private ContextMenu menu() {
    return HeadlessFx.call(() ->
        Window.getWindows().stream()
            .filter(ContextMenu.class::isInstance)
            .map(ContextMenu.class::cast)
            .findFirst()
            .orElse(null));
  }

  private static String entry(String title, LocalDate day, String time) {
    return "* " + title + "\n" + stamp(day, time) + "\n";
  }

  private static String many(int entries) {
    StringBuilder text = new StringBuilder();
    for (int i = 1; i <= entries; i++) {
      text.append(entry("e" + i, MONDAY, i % 2 == 0 ? "09:00" : ""));
    }
    return text.toString();
  }

  private List<String> labels(String styleClass) {
    return HeadlessFx.call(() ->
        view.lookupAll("." + styleClass).stream()
            .filter(Node::isVisible)
            .map(node -> ((Label) node).getText())
            .toList());
  }

  // --- Weeks -----------------------------------------------------------------

  /** Four, five or six weeks of a month: the grid has six rows of the same height. */
  @ParameterizedTest
  @CsvSource({"2027-02, MONDAY", "2026-03, MONDAY", "2026-08, MONDAY", "2026-08, SUNDAY"})
  void aMonthHasSixWeeks(YearMonth month, DayOfWeek weekStart) {
    LocalDate today = month.atDay(9);
    show(model("* Nothing\n", month, weekStart, today));
    List<MonthCell> cells = visible(MonthCell.class);

    assertEquals(42, cells.size());
    for (int i = 0; i < 42; i++) {
      MonthCell cell = cells.get(i);
      Bounds at = bounds(cell);
      assertEquals(weekStart.plus(i), cell.day().date().getDayOfWeek());
      assertEquals(bounds(cells.get(i % 7)).getMinX(), at.getMinX());
      assertEquals(bounds(cells.get(i / 7 * 7)).getMinY(), at.getMinY());
      assertEquals(bounds(cells.getFirst()).getHeight(), at.getHeight(), 1);
      assertEquals(
          !YearMonth.from(cell.day().date()).equals(month), states(cell).contains("outside"));
      assertEquals(cell.day().date().equals(today), states(cell).contains("today"));
    }
    assertEquals(HEIGHT, bounds(cells.getLast()).getMaxY());
    assertEquals(WIDTH, bounds(cells.getLast()).getMaxX());
  }

  @Test
  void theWeeksAreNumberedAndTheirDaysNamed() {
    show(model("* Nothing\n", MARCH));
    assertEquals(List.of("9", "10", "11", "12", "13", "14"), labels("week-number"));
    assertEquals("Monday", labels("month-day-name").getFirst());

    on(() -> view.show(model("* Nothing\n", MARCH, DayOfWeek.SUNDAY, MONDAY)));
    assertEquals(List.of("10", "11", "12", "13", "14", "15"), labels("week-number"));
    assertEquals("Sunday", labels("month-day-name").getFirst());
  }

  @Test
  void theFirstDayOfAMonthSaysWhichOne() {
    show(model("* Nothing\n", MARCH));

    List<String> numbers = labels("cell-number");
    assertEquals("23", numbers.getFirst());
    assertEquals("1 Mar", numbers.get(6));
    assertEquals("1 Apr", numbers.get(37));
  }

  @Test
  void aGridWithoutAModelIsEmpty() {
    show(MonthGridModel.EMPTY);
    type(KeyCode.DOWN, KeyCode.RIGHT, KeyCode.PAGE_DOWN, KeyCode.HOME, KeyCode.ENTER);

    assertEquals(List.of(), visible(MonthCell.class));
    assertEquals(List.of(), asked);
    assertEquals(GridCursor.NONE, HeadlessFx.call(() -> view.selectionProperty().get()));
    assertEquals(0, HeadlessFx.call(() -> itemCount()));
  }

  private Object itemCount() {
    return view.queryAccessibleAttribute(AccessibleAttribute.ITEM_COUNT);
  }

  // --- Entries ---------------------------------------------------------------

  @Test
  void everyChipIsOnItsDay() {
    MonthGridModel model = SampleMonth.demo(YearMonth.of(2026, 9), Language.ENGLISH);
    show(model);

    int shown = 0;
    for (MonthDay day : model.days()) {
      List<GridItem> items = chips(day.date()).stream().map(EntryChip::item).toList();
      assertEquals(day.items().subList(0, items.size()), items);
      Bounds cell = bounds(cell(day.date()));
      for (EntryChip chip : chips(day.date())) {
        assertTrue(cell.contains(bounds(chip)), "inside its day");
      }
      shown += items.size();
    }
    assertTrue(shown > 5, shown + " chips");
  }

  @Test
  void anEntryWithATimeShowsItFirst() {
    show(
        model(
            "* TODO timed\n" + stamp(MONDAY, "09:00-10:30") + "\n" + entry("whole", MONDAY, ""),
            MARCH));
    // Wider than the window: the headless screen has no room for a keyword after a time.
    on(() -> view.setMinWidth(1400));

    assertEquals(List.of("9:00", "TODO", "timed"), texts(chips(MONDAY).getFirst()));
    assertEquals(List.of("whole"), texts(chips(MONDAY).getLast()));

    // Where there is no room for all, the keyword goes and the time stays.
    show(
        model("* TODO timed\n" + stamp(MONDAY, "09:00-10:30") + "\n", MARCH),
        Language.ENGLISH,
        700,
        600);
    assertEquals(List.of("9:00", "timed"), texts(chips(MONDAY).getFirst()));
    // Three letters of a title say nothing.
    on(() -> view.setMaxWidth(420));
    assertEquals(List.of("9:00"), texts(chips(MONDAY).getFirst()));
  }

  @Test
  void aRangeIsOnEachOfItsDaysWithItsPart() {
    show(
        model("* trip\n" + stamp(MONDAY, "") + "--" + stamp(MONDAY.plusDays(2), "") + "\n", MARCH));

    for (int i = 0; i < 3; i++) {
      assertEquals(List.of((i + 1) + "/3", "trip"), texts(chips(MONDAY.plusDays(i)).getFirst()));
    }
    assertEquals(3, visible(EntryChip.class).size());
  }

  @Test
  void aDeadlineHasItsOwnStyle() {
    show(model("* due\nDEADLINE: " + stamp(MONDAY, "") + "\n" + entry("a", MONDAY, ""), MARCH));

    for (EntryChip chip : chips(MONDAY)) {
      boolean due = chip.item().row().plainTitle().equals("due");
      assertEquals(due, states(chip).contains("deadline"));
      assertEquals(due ? "deadline" : "entry", chip.getAccessibleRoleDescription());
    }
    assertEquals(2, chips(MONDAY).size());
  }

  // --- Overflow --------------------------------------------------------------

  @Test
  void aDayOfFortyEntriesListsEveryOne() {
    MonthGridModel model = model(many(40), MARCH);
    show(model);
    int shown = chips(MONDAY).size();
    MoreMark mark = visible(MoreMark.class).getFirst();

    assertEquals(1, visible(MoreMark.class).size());
    assertTrue(shown >= 2 && shown < 8, shown + " chips");
    assertEquals(40 - shown, mark.items().size());
    assertEquals("+" + (40 - shown), ((Label) mark.getChildrenUnmodifiable().getFirst()).getText());
    assertTrue(bounds(cell(MONDAY)).contains(bounds(mark)));
    assertTrue(bounds(mark).getMinY() >= bounds(chips(MONDAY).getLast()).getMaxY());

    click(mark);
    ContextMenu menu = menu();
    assertNotNull(menu);
    assertEquals("+N", selected());
    List<String> expected =
        model.days().get(model.indexOf(MONDAY)).items().stream()
            .map(item -> (item.time() + "  " + item.row().plainTitle()).strip())
            .toList();
    assertEquals(40, expected.size());
    assertEquals(expected, menu.getItems().stream().map(MenuItem::getText).toList());

    HeadlessFx.run(menu.getItems().getLast()::fire);
    String last = expected.getLast();
    assertEquals(
        List.of(last),
        intents.stream().map(intent -> ((RowIntent.Open) intent).row().plainTitle()).toList());
    // The entry chosen is selected, although it has no chip.
    assertEquals(last, selected());
    assertTrue(states(mark).contains("selected"));
  }

  @Test
  void theLastLineIsAMarkOnlyIfSomethingIsHidden() {
    show(model(many(40), MARCH));
    int lines = chips(MONDAY).size() + 1;

    on(() -> view.show(model(many(lines), MARCH)));
    assertEquals(lines, chips(MONDAY).size());
    assertEquals(List.of(), visible(MoreMark.class));

    on(() -> view.show(model(many(lines + 1), MARCH)));
    assertEquals(lines - 1, chips(MONDAY).size());
    assertEquals(2, visible(MoreMark.class).getFirst().items().size());
  }

  @Test
  void aHigherWindowGivesAChipToWhatWasHidden() {
    show(model(many(5), MARCH), Language.ENGLISH, WIDTH, 420);
    int before = chips(MONDAY).size();
    click(visible(MoreMark.class).getFirst());
    HeadlessFx.run(menu()::hide);
    assertEquals("+N", selected());

    on(() -> scene.getWindow().setHeight(1000));
    HeadlessFx.awaitLayout(scene);

    assertTrue(before < 5);
    assertEquals(5, chips(MONDAY).size());
    assertEquals(titles(chips(MONDAY)).get(before), selected());
  }

  @Test
  void theCompactDensityMakesRoomForMore() {
    show(model(many(40), MARCH));
    double height = bounds(chips(MONDAY).getFirst()).getHeight();

    on(() -> scene.getRoot().getStyleClass().add("compact"));

    assertTrue(bounds(chips(MONDAY).getFirst()).getHeight() < height);
  }

  // --- Keyboard --------------------------------------------------------------

  @Test
  void theArrowsGoByDayAndByWeek() {
    show(model("* Nothing\n", MARCH, DayOfWeek.MONDAY, MONDAY));

    type(KeyCode.RIGHT);
    assertEquals(MONDAY, day());
    type(KeyCode.RIGHT);
    assertEquals(MONDAY.plusDays(1), day());
    type(KeyCode.DOWN);
    assertEquals(MONDAY.plusDays(8), day());
    type(KeyCode.LEFT, KeyCode.UP);
    assertEquals(MONDAY, day());
    type(KeyCode.LEFT);
    assertEquals(MONDAY.minusDays(1), day());
    type(KeyCode.HOME);
    assertEquals(MONDAY.minusDays(7), day());
    type(KeyCode.END);
    assertEquals(MONDAY.minusDays(1), day());
    HeadlessFx.typeShortcut(KeyCode.END);
    assertEquals(MARCH.atEndOfMonth(), day());
    HeadlessFx.typeShortcut(KeyCode.HOME);
    assertEquals(MARCH.atDay(1), day());
    assertEquals(List.of(), asked);
  }

  @Test
  void theEndsOfTheWeekAreThoseOfTheSettings() {
    show(model("* Nothing\n", MARCH, DayOfWeek.SUNDAY, MONDAY));

    type(KeyCode.RIGHT, KeyCode.HOME);
    assertEquals(MONDAY.minusDays(1), day());
    type(KeyCode.END);
    assertEquals(MONDAY.plusDays(5), day());
  }

  @Test
  void theKeyboardStartsAtTheFirstDayWhereTodayIsNot() {
    show(model("* Nothing\n", MARCH));

    type(KeyCode.DOWN);

    assertEquals(MARCH.atDay(1), day());
  }

  @Test
  void pageKeysAskForTheOtherMonths() {
    show(model("* Nothing\n", MARCH));
    HeadlessFx.typeShortcut(KeyCode.END);

    type(KeyCode.PAGE_DOWN);
    assertEquals(List.of(LocalDate.of(2026, 4, 30)), asked);
    assertEquals(MARCH.atEndOfMonth(), day());
    // Before the answer: from the day asked for.
    type(KeyCode.PAGE_DOWN);
    assertEquals(LocalDate.of(2026, 5, 30), asked.getLast());

    on(() -> view.show(model("* Nothing\n", YearMonth.of(2026, 4))));
    // The month between the two is not the one awaited: the day stays, as it is in sight.
    assertEquals(MARCH.atEndOfMonth(), day());
    on(() -> view.show(model("* Nothing\n", YearMonth.of(2026, 5))));
    assertEquals(LocalDate.of(2026, 5, 30), day());

    type(KeyCode.PAGE_UP);
    assertEquals(LocalDate.of(2026, 4, 30), asked.getLast());
  }

  /** An arrow only goes to such a day. */
  @Test
  void aPageKeyAsksForTheOtherMonthAlsoIfItsDayIsInSight() {
    show(model("* Nothing\n", MARCH));
    LocalDate inSight = LocalDate.of(2026, 4, 3);
    clickNumber(inSight.minusMonths(1));

    type(KeyCode.PAGE_DOWN);
    assertEquals(List.of(inSight), asked);

    clickNumber(inSight.minusDays(7));
    type(KeyCode.DOWN);
    assertEquals(inSight, day());
    assertEquals(1, asked.size());
  }

  @Test
  void anArrowOutOfTheSixWeeksAsksForTheirMonth() {
    show(model("* Nothing\n", MARCH));
    clickNumber(LocalDate.of(2026, 2, 23));

    type(KeyCode.LEFT);

    assertEquals(List.of(LocalDate.of(2026, 2, 22)), asked);
    on(() -> view.show(model("* Nothing\n", YearMonth.of(2026, 2))));
    assertEquals(LocalDate.of(2026, 2, 22), day());
  }

  @Test
  void enterGoesIntoTheDayAndEscapeOutOfIt() {
    show(model(many(40) + entry("x", MONDAY.plusDays(1), ""), MARCH));
    List<String> titles = titles(chips(MONDAY));
    clickNumber(MONDAY);
    assertEquals("none", selected());

    type(KeyCode.ENTER);
    assertEquals(titles.getFirst(), selected());
    assertEquals(List.of(), intents);
    type(KeyCode.DOWN);
    assertEquals(titles.get(1), selected());
    for (int i = 0; i < 9; i++) {
      type(KeyCode.DOWN);
    }
    assertEquals("+N", selected());
    type(KeyCode.ENTER);
    assertEquals(40, menu().getItems().size());
    HeadlessFx.run(menu()::hide);
    type(KeyCode.UP);
    assertEquals(titles.getLast(), selected());
    type(KeyCode.ESCAPE);
    assertEquals("none", selected());
    assertEquals(MONDAY, day());

    type(KeyCode.ENTER, KeyCode.UP);
    assertEquals("none", selected());
    type(KeyCode.ENTER, KeyCode.RIGHT);
    assertEquals("none", selected());
    assertEquals(MONDAY.plusDays(1), day());
    type(KeyCode.ENTER, KeyCode.ENTER);
    assertEquals(1, intents.size());
    assertEquals("x", ((RowIntent.Open) intents.getFirst()).row().plainTitle());
    // Nothing to go into.
    type(KeyCode.RIGHT, KeyCode.ENTER);
    assertEquals("none", selected());
  }

  // --- Pointer ---------------------------------------------------------------

  @Test
  void aClickSelectsAndADoubleClickOpens() {
    show(model(entry("a", MONDAY, "09:00") + entry("b", MONDAY.plusDays(1), ""), MARCH));
    EntryChip chip = chips(MONDAY).getFirst();
    click(chip);
    assertEquals("a", selected());
    assertEquals(MONDAY, day());
    assertTrue(states(chip).contains("selected"));
    assertEquals(List.of(), intents);

    HeadlessFx.run(() -> {
      Bounds at = chip.localToScreen(chip.getLayoutBounds());
      Robot robot = new Robot();
      robot.mouseMove(at.getCenterX(), at.getCenterY());
      robot.mouseClick(MouseButton.PRIMARY);
      robot.mouseClick(MouseButton.PRIMARY);
    });
    assertEquals(1, intents.size());
    assertEquals("a", ((RowIntent.Open) intents.getFirst()).row().plainTitle());
  }

  @Test
  void aClickBesideTheEntriesGoesToTheDay() {
    show(model(entry("a", MONDAY, "09:00"), MARCH));
    click(chips(MONDAY).getFirst());

    clickNumber(MONDAY);
    assertEquals("none", selected());
    assertEquals(MONDAY, day());
    assertTrue(states(cell(MONDAY)).contains("cursor"));

    // The number of a week belongs to no day.
    click(HeadlessFx.call(() -> view.lookupAll(".week-number").iterator().next()));
    assertEquals(MONDAY, day());
  }

  /** For the drag between days. */
  @Test
  void theDayAtAPlaceIsThatOfTheCell() {
    show(model("* Nothing\n", MARCH));

    for (MonthCell cell : visible(MonthCell.class)) {
      Bounds at = bounds(cell);
      Optional<LocalDate> day = Optional.of(cell.day().date());
      assertEquals(day, HeadlessFx.call(() -> view.dayAt(at.getMinX(), at.getMinY())));
      assertEquals(day, HeadlessFx.call(() -> view.dayAt(at.getMaxX() - 1, at.getMaxY() - 1)));
    }
    assertEquals(Optional.empty(), HeadlessFx.call(() -> view.dayAt(2, HEIGHT / 2)));
    assertEquals(Optional.empty(), HeadlessFx.call(() -> view.dayAt(WIDTH / 2, 2)));
  }

  // --- Another model -----------------------------------------------------------

  @Test
  void anEntryIsSelectedFromOutside() {
    show(model(entry("a", MONDAY, "09:00") + entry("b", MONDAY.plusDays(9), ""), MARCH));

    on(() -> assertTrue(view.select(row -> row.plainTitle().equals("b"))));
    assertEquals("b", selected());
    assertFalse(HeadlessFx.call(() -> view.select(row -> false)));
    on(() -> view.goTo(MONDAY));
    assertEquals(MONDAY, day());
    on(() -> view.goTo(MONDAY.plusDays(90)));
    assertEquals(MONDAY, day());
  }

  @Test
  void theSelectionStaysWhenTheFilesChange(@TempDir Path directory) {
    try (TestWorkspace files = new TestWorkspace(directory)) {
      files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
      Path file = files.write("a.org", entry("a", MONDAY, "09:00") + entry("b", MONDAY, "11:00"));
      Session session = files.open();
      MonthGridModel first = evaluate(HeadlessFx.call(() -> session.stateProperty().get()));
      show(first);
      on(() -> view.select(row -> row.plainTitle().equals("b")));

      files.edit(file, stamp(MONDAY, "11:00"), stamp(MONDAY.plusDays(3), "15:00"));
      SessionState state = files.refresh(session, file);
      MonthGridModel second = evaluate(state);
      EntryMatches matches =
          CompletableFuture.supplyAsync(
                  () -> EntryMatches.between(first.rows(), state.content().listedFiles()))
              .join();
      int before = HeadlessFx.call(() -> skin().bindings());
      on(() -> view.show(second, matches));

      assertEquals("b", selected());
      assertEquals(MONDAY.plusDays(3), day());
      // Only the chip that has another text is written.
      assertEquals(1, HeadlessFx.call(() -> skin().bindings()) - before);

      on(() -> view.show(model("* c\n", MARCH.plusMonths(4))));
      assertEquals(GridCursor.NONE, HeadlessFx.call(() -> view.selectionProperty().get()));
    }
  }

  private static MonthGridModel evaluate(SessionState state) {
    MonthGridRequest request = MonthGridRequest.of(MARCH, Filter.NONE, state);
    return CompletableFuture.supplyAsync(
            () -> request.evaluate(Messages.load(Language.ENGLISH), EntryColors.byCategory()))
        .join();
  }

  private MonthGridSkin skin() {
    return (MonthGridSkin) view.getSkin();
  }

  // --- Five hundred entries ----------------------------------------------------

  /** Durations are printed for the report; a busy machine must not fail the test. */
  @Test
  void fiveHundredEntriesHaveTheNodesOfWhatIsVisible() {
    LocalDate first = LocalDate.of(2026, 2, 23);
    MonthGridModel model = model(SampleMonth.entries(500, first), MARCH);
    assertEquals(500, model.days().stream().mapToInt(day -> day.items().size()).sum());
    MonthGridModel april = model(SampleMonth.entries(500, first.plusDays(35)), MARCH.plusMonths(1));
    MonthGridModel same = model(SampleMonth.entries(500, first), MARCH);
    show(model);
    long nodes = nodes();
    int chips = visible(EntryChip.class).size();

    PulseRecorder.Work months =
        PulseRecorder.record(scene, 60, 300, pulse -> view.show(pulse % 2 == 0 ? april : model));
    on(() -> view.show(model));
    int before = HeadlessFx.call(() -> skin().bindings());
    PulseRecorder.Work reload =
        PulseRecorder.record(scene, 20, 100, pulse -> view.show(pulse % 2 == 0 ? same : model));
    // The same texts: no chip is written again.
    assertEquals(before, HeadlessFx.call(() -> skin().bindings()));
    PulseRecorder.Work cursor =
        PulseRecorder.record(scene, 60, 300, pulse -> view.goTo(first.plusDays(pulse % 42)));
    PulseRecorder.Work sizes =
        PulseRecorder.record(scene, 60, 300, pulse -> view.setMaxHeight(300 + (pulse * 7) % 400));

    System.out.println("MonthGridView: 500 entries, another month per pulse: " + months);
    System.out.println("MonthGridView: 500 entries, same month read again per pulse: " + reload);
    System.out.println("MonthGridView: 500 entries, another day per pulse: " + cursor);
    System.out.println("MonthGridView: 500 entries, another height per pulse: " + sizes);
    System.out.println("MonthGridView: " + chips + " chips, " + nodes + " nodes");

    // Four times as many entries: a full month has not one node more.
    show(model(SampleMonth.entries(500, first), MARCH));
    long full = nodes();
    show(model(SampleMonth.entries(2000, first), MARCH));
    assertEquals(full, nodes());
    assertTrue(chips <= 42 * 5, chips + " chips");
  }

  // --- Screen readers and logs ---------------------------------------------------

  @Test
  void aScreenReaderFindsTheDaysAndTheirEntries() {
    show(
        model("* due\nDEADLINE: " + stamp(MONDAY, "") + "\n" + entry("a", MONDAY, "09:00"), MARCH));
    HeadlessFx.run(() -> {
      assertEquals(AccessibleRole.LIST_VIEW, view.getAccessibleRole());
      assertEquals("Calendar, March 2026", view.getAccessibleText());
      assertFalse(view.getAccessibleHelp().isEmpty());
      assertEquals(44, itemCount());
      Node day = item(7);
      assertEquals(AccessibleRole.LIST_ITEM, day.getAccessibleRole());
      assertEquals("Monday 2 March 2026, 2 entries", day.getAccessibleText());
      assertEquals("day", day.getAccessibleRoleDescription());
      assertEquals("a, Monday 2 March 2026, 9:00, demo", item(8).getAccessibleText());
      assertEquals("due, deadline, Monday 2 March 2026, demo", item(9).getAccessibleText());
      assertEquals("Tuesday 3 March 2026, no entries", item(10).getAccessibleText());
      for (int i = 0; i < 44; i++) {
        assertEquals(i, item(i).queryAccessibleAttribute(AccessibleAttribute.INDEX));
      }
      assertNull(item(44));
      assertNull(item(-1));
      assertNull(view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM));
    });

    clickNumber(MONDAY);
    HeadlessFx.run(() -> assertFocus(item(7)));
    type(KeyCode.ENTER);
    HeadlessFx.run(() -> assertFocus(item(8)));
  }

  private Node item(int index) {
    return (Node) view.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, index);
  }

  private void assertFocus(Node node) {
    assertEquals(node, view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM));
    assertEquals(List.of(node), view.queryAccessibleAttribute(AccessibleAttribute.SELECTED_ITEMS));
    assertEquals(true, node.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
  }

  @Test
  void theHiddenEntriesHaveANameToo() {
    show(model(many(40), MARCH));
    MoreMark mark = visible(MoreMark.class).getFirst();
    int chips = chips(MONDAY).size();

    assertEquals((40 - chips) + " more entries", mark.getAccessibleText());
    assertEquals(8 + chips, mark.queryAccessibleAttribute(AccessibleAttribute.INDEX));
    assertEquals(mark, HeadlessFx.call(() -> item(8 + chips)));
  }

  @Test
  void noDescriptionOfANodeHasTextOfAnEntry() {
    show(model("* TODO Secretword :secrettag:\n" + stamp(MONDAY, "09:00") + "\n", MARCH));
    click(chips(MONDAY).getFirst());

    List<String> texts =
        HeadlessFx.call(() ->
            Stream.concat(
                    // JavaFX puts a Text in each label, and describes it with its content.
                    all(view).filter(node -> !(node instanceof Text)).map(Node::toString),
                    Stream.of(
                        view.selectionProperty().get().toString(),
                        view.modelProperty().get().toString()))
                .toList());

    assertTrue(texts.size() > 40, texts.size() + " nodes");
    assertTrue(texts.stream().noneMatch(text -> text.toLowerCase(Locale.ROOT).contains("secret")));
  }

  /** The colours are the tokens of orgami.css, which have both appearances. */
  @Test
  void theStylesheetNamesNoColor() {
    String css =
        TestWorkspace.resource("/orgami/app/theme/months.css").replaceAll("(?s)/\\*.*?\\*/", "");

    assertTrue(css.contains(".month-grid"));
    assertFalse(css.matches("(?s).*(#[0-9a-fA-F]{3}|rgba?\\(|hsba?\\(|white|black).*"));
  }

  // --- Images for the review -----------------------------------------------------

  @Test
  void snapshots() {
    for (Language language : Language.values()) {
      String name = "month-" + language.name().toLowerCase(Locale.ROOT);
      MonthGridModel demo = SampleMonth.demo(YearMonth.of(2026, 9), language);
      show(demo, language, 980, 700);
      Snapshots.save(name, scene);
      show(demo, language, 420, 600);
      Snapshots.save(name + "-narrow", scene);
    }
  }

  /** The same signs as in the time grid: they are of the chip. */
  @Test
  void aRepeatIsToldFromItsDate() {
    String text =
        "* Choir\n<2026-03-02 Mon 09:00 +2d>\n* TODO Rent\nDEADLINE: <2026-03-03 Tue +1w>\n";
    show(model(text, MARCH, DayOfWeek.MONDAY, MONDAY));
    EntryChip date = chips(MONDAY).getFirst();
    EntryChip repeat = chips(MONDAY.plusDays(2)).getFirst();

    assertFalse(states(date).contains("repeat"));
    assertNull(HeadlessFx.call(() -> date.lookup(".chip-repeat")));
    assertTrue(states(repeat).contains("repeat"));
    assertTrue(HeadlessFx.call(() -> repeat.lookup(".chip-repeat").isVisible()));
    assertTrue(
        HeadlessFx.call(
            () -> repeat.lookup(".chip-bar").getOpacity() < date.lookup(".chip-bar").getOpacity()));
    assertEquals(List.of("9:00", "Choir"), texts(repeat));
    assertTrue(
        HeadlessFx.call(repeat::getAccessibleText).contains("repeat of Monday 2 March 2026"));
    // A keyword comes before the sign. A deadline has no bar: its frame says it.
    EntryChip rent = chips(MONDAY.plusDays(8)).getLast();
    assertEquals(List.of("TODO", "Rent"), texts(rent));
    assertFalse(HeadlessFx.call(() -> rent.lookup(".chip-repeat").isVisible()));
    assertTrue(states(rent).contains("repeat"));
    assertTrue(ShownView.hasDashedFrame(rent));
    assertFalse(ShownView.hasDashedFrame(chips(MONDAY.plusDays(1)).getFirst()));
    assertFalse(ShownView.hasDashedFrame(repeat));
    assertTrue(HeadlessFx.call(rent::getAccessibleText).contains("repeat of Tuesday 3 March 2026"));
    Snapshots.save("month-repeats", scene);

    // With room for both there are both.
    show(model(text, MARCH, DayOfWeek.MONDAY, MONDAY), Language.ENGLISH, 1000, HEIGHT);
    EntryChip wide = chips(MONDAY.plusDays(8)).getLast();
    assertEquals(List.of("TODO", "Rent"), texts(wide));
    assertTrue(HeadlessFx.call(() -> wide.lookup(".chip-repeat").isVisible()));

    // The time and the title come before the sign.
    show(model(text, MARCH, DayOfWeek.MONDAY, MONDAY), Language.ENGLISH, 420, 600);
    EntryChip narrow = chips(MONDAY.plusDays(2)).getFirst();
    assertFalse(HeadlessFx.call(() -> narrow.lookup(".chip-repeat").isVisible()));
    Snapshots.save("month-repeats-narrow", scene);
  }

  /** The agenda has only a reminder of it: a repeat of a late date, due today. */
  @Test
  void aLateRepeatDueTodayLooksLikeARepeat() {
    show(
        model(SampleGrid.LATE, MARCH, DayOfWeek.MONDAY, SampleGrid.LATE_TODAY),
        Language.ENGLISH,
        980,
        1000);
    List<EntryChip> today = chips(SampleGrid.LATE_TODAY);

    assertEquals(List.of("Water", "Walk", "Rent", "Shop", "Report"), titles(today));
    for (EntryChip chip : today) {
      boolean late = !List.of("Walk", "Shop").contains(chip.item().row().plainTitle());
      assertEquals(late, states(chip).contains("repeat"));
    }
    assertEquals(DayArrangement.Place.DEADLINES, today.get(2).where());
    assertEquals(DayArrangement.Place.ALL_DAY, today.get(0).where());
    Snapshots.save("month-late-repeats", scene);
  }

  @Test
  void snapshotsOfACrowdedMonth() {
    LocalDate first = LocalDate.of(2026, 2, 23);
    String trip =
        "* Conference\n"
            + stamp(MONDAY.plusDays(1), "09:00")
            + "--"
            + stamp(MONDAY.plusDays(3), "17:00")
            + "\n";
    show(
        model(trip + SampleMonth.entries(230, first), MARCH, DayOfWeek.MONDAY, MONDAY.plusDays(9)),
        Language.ENGLISH,
        980,
        700);
    Snapshots.save("month-crowded", scene);

    // The ring is for who comes with the keyboard: here from a field.
    on(() -> view.goTo(MONDAY.plusDays(1)));
    HeadlessFx.run(() -> {
      TextField field = new TextField();
      field.setManaged(false);
      ((StackPane) scene.getRoot()).getChildren().addFirst(field);
      field.requestFocus();
    });
    type(KeyCode.TAB);
    assertTrue(HeadlessFx.call(view::isFocusVisible));
    Snapshots.save("month-focus-day", scene);
    type(KeyCode.ENTER, KeyCode.DOWN);
    Snapshots.save("month-focus-entry", scene);

    on(() -> Theme.apply(scene, compact()));
    Snapshots.save("month-compact", scene);

    show(model(SampleMonth.entries(500, first), MARCH));
    click(visible(MoreMark.class).get(8));
    Scene list = menu().getScene();
    HeadlessFx.run(() -> Theme.apply(list, TestWorkspace.PANES));
    Snapshots.save("month-list", list);
  }

  private static InterfacePreferences compact() {
    InterfacePreferences standard = TestWorkspace.PANES;
    return new InterfacePreferences(
        standard.theme(),
        standard.userStylesheet(),
        standard.language(),
        InterfacePreferences.Density.COMPACT,
        standard.palette(),
        standard.layout(),
        standard.fontScale(),
        standard.menuBarItem(),
        standard.notifications(),
        standard.globalCaptureShortcut(),
        standard.sidebar(),
        standard.strip());
  }
}
