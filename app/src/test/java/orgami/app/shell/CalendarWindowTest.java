package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.robot.Robot;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.calendar.Period.Kind;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.DateTimePopover;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarModel.Row;
import orgami.app.session.Session;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.shell.WindowState.ShownCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CalendarPage;
import orgami.app.work.Background;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.sync.GitSync;

/** The calendar views in the window. The day is Thursday 29 February 2024, at 14:05. */
@ExtendWith(HeadlessFx.class)
class CalendarWindowTest {
  private static final Path CASES = Path.of("..", "oracle", "cases");
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);
  private static final String LOG = "log.reschedule = \"time\"\nlog.redeadline = \"time\"";

  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path file;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
    files.today = TODAY;
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private static <T> T fx(Callable<T> question) {
    if (!Platform.isFxApplicationThread()) {
      return HeadlessFx.call(question);
    }
    try {
      return question.call();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private void on(Runnable action) {
    HeadlessFx.run(action);
    HeadlessFx.awaitLayout(scene);
  }

  private void show(Language language, WindowState state) {
    show(Messages.load(language), state);
  }

  private void show(Messages messages, WindowState state) {
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              state);
      workbench =
          new Workbench(window, session, Background.standard(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), 1000, 800);
    scene = fx(() -> window.stage().getScene());
    session.start();
  }

  private void settings(String settings) {
    files.preferences(settings + "\n[workspace]\nroots = [\"" + files.root() + "\"]\n");
  }

  private void open(String text, String settings) {
    file = files.write("a.org", text);
    settings(settings);
    show(Language.ENGLISH, WindowState.DEFAULT);
    awaitReady();
  }

  private void awaitReady() {
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private CalendarPage calendar() {
    return workbench.calendar();
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
  }

  private void awaitCalendar(String title) {
    HeadlessFx.waitUntil(
        title,
        () ->
            title().equals(title)
                && calendar().statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private String title() {
    return fx(() -> ((Labeled) scene.lookup(".view-title")).getText());
  }

  private String monthTitle() {
    return fx(() -> ((Labeled) scene.lookup(".month-title")).getText());
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(CalendarWindowTest::all))
        : Stream.of(node);
  }

  private static boolean has(Node node, String state) {
    return node.getPseudoClassStates().contains(PseudoClass.getPseudoClass(state));
  }

  /** The day that the month of the sidebar marks as the one shown. */
  private String current() {
    return fx(() ->
        scene.getRoot().lookupAll(".month-day").stream()
            .filter(day -> has(day, "current"))
            .map(day -> ((Label) day.lookup(".day-number")).getText())
            .reduce("", String::concat));
  }

  private Node inMonth(int day) {
    return fx(() ->
        scene.getRoot().lookupAll(".month-day").stream()
            .filter(node -> !has(node, "outside"))
            .filter(node -> ((Label) node.lookup(".day-number")).getText().equals("" + day))
            .findFirst()
            .orElseThrow());
  }

  private String selectedHeaderButton() {
    return fx(() ->
        scene.getRoot().lookupAll(".toggle-button").stream()
            .map(ToggleButton.class::cast)
            .filter(ToggleButton::isSelected)
            .map(ToggleButton::getText)
            .reduce("", String::concat));
  }

  private boolean isFocused(Node node) {
    return fx(node::isFocused);
  }

  private List<String> selected() {
    return fx(() ->
        workbench.selectedEntriesProperty().get().stream().map(entry -> entry.title()).toList());
  }

  private void awaitInspector(String title) {
    HeadlessFx.waitUntil(
        "inspector",
        () ->
            workbench
                .inspector()
                .model()
                .filter(model -> model.entry().info().title().equals(title))
                .isPresent());
  }

  private static byte[] bytes(Path file) {
    try {
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String oracle(String name, String text) {
    return new String(bytes(CASES.resolve(name).resolve(text)), StandardCharsets.UTF_8);
  }

  private void awaitOracle(String name) {
    byte[] expected = bytes(CASES.resolve(name).resolve("expected.org"));
    HeadlessFx.waitUntil("file", () -> Arrays.equals(expected, bytes(file)));
    assertArrayEquals(expected, bytes(file));
  }

  private List<String> banners() {
    return fx(() -> window.banners().banners().stream().map(Banner::title).toList());
  }

  private Node chip(String title) {
    HeadlessFx.awaitLayout(scene);
    return fx(() ->
        all(calendar().node())
            .filter(node -> node.getStyleClass().contains("entry-chip"))
            .filter(node -> !node.getStyleClass().contains("chip-ghost") && isInSight(node))
            .filter(node -> String.valueOf(node.getAccessibleText()).contains(title))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no chip " + title)));
  }

  private static boolean isInSight(Node node) {
    return node == null || node.isVisible() && isInSight(node.getParent());
  }

  // --- Reaching the views ----------------------------------------------------

  @Test
  void theHeaderShowsEachView() {
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n", "");
    for (var view :
        List.of(
            Map.entry("Week", "Week 9, February 2024"),
            Map.entry("Month", "February 2024"),
            Map.entry("Year", "2024"),
            Map.entry("Day", "Today, Thursday 29 February 2024"))) {
      Node button =
          fx(() ->
              scene.getRoot().lookupAll(".toggle-button").stream()
                  .filter(node -> ((ToggleButton) node).getText().equals(view.getKey()))
                  .findFirst()
                  .orElseThrow());
      HeadlessFx.click(button);
      awaitCalendar(view.getValue());
      assertEquals(view.getKey(), selectedHeaderButton());
      assertEquals("29", current());
    }
    run(CommandId.SHOW_LIST);
    HeadlessFx.waitUntil("list", () -> title().equals("Today"));
    assertEquals("List", selectedHeaderButton());
    assertEquals("", current());
  }

  /** The keyboard goes into the view, on to the next pane with Tab, and back. */
  @Test
  void theShortcutsShowEachViewAndGiveItTheKeyboard() {
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n", "");
    HeadlessFx.typeShortcut(KeyCode.DIGIT2);
    awaitCalendar("Week 9, February 2024");
    assertTrue(isFocused(calendar().grid()));
    HeadlessFx.typeShortcut(KeyCode.DIGIT3);
    awaitCalendar("February 2024");
    assertTrue(isFocused(calendar().month()));
    HeadlessFx.typeShortcut(KeyCode.DIGIT4);
    awaitCalendar("2024");
    assertTrue(isFocused(calendar().year()));
    HeadlessFx.typeShortcut(KeyCode.DIGIT1);
    awaitCalendar("Today, Thursday 29 February 2024");
    assertTrue(isFocused(calendar().grid()));

    HeadlessFx.type(KeyCode.TAB);
    assertFalse(isFocused(calendar().grid()));
    HeadlessFx.run(() -> {
      var robot = new Robot();
      robot.keyPress(KeyCode.SHIFT);
      robot.keyType(KeyCode.TAB);
      robot.keyRelease(KeyCode.SHIFT);
    });
    assertTrue(isFocused(calendar().grid()));

    HeadlessFx.typeShortcut(KeyCode.DIGIT5);
    HeadlessFx.waitUntil("list", () -> workbench.list().list().isFocused());
    assertEquals("Today", title());
  }

  @Test
  void theMenuShowsEachViewAndThreeDays() {
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n", "");
    for (var view :
        List.of(
            Map.entry("Show Three Days", "29 Feb – 2 Mar 2024"),
            Map.entry("Show Week", "Week 9, February 2024"),
            Map.entry("Show Month", "February 2024"),
            Map.entry("Show Year", "2024"),
            Map.entry("Show Day", "Today, Thursday 29 February 2024"))) {
      MenuItem item =
          fx(() ->
              all(scene.getRoot())
                  .filter(MenuBar.class::isInstance)
                  .flatMap(bar -> ((MenuBar) bar).getMenus().stream())
                  .flatMap(menu -> menu.getItems().stream())
                  .filter(line -> view.getKey().equals(line.getText()))
                  .findFirst()
                  .orElseThrow());
      assertFalse(fx(item::isDisable));
      HeadlessFx.run(item::fire);
      awaitCalendar(view.getValue());
    }
    run(CommandId.SHOW_THREE_DAYS);
    awaitCalendar("29 Feb – 2 Mar 2024");
    assertEquals(3, fx(() -> calendar().grid().modelProperty().get().days().size()));
    assertEquals("Day", selectedHeaderButton());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "show three; 29 Feb – 2 Mar 2024",
        "show week; Week 9, February 2024",
        "show month; February 2024",
        "show year; 2024",
        "show day; Today, Thursday 29 February 2024"
      })
  void thePaletteShowsEachView(String typed, String title) {
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n", "");
    HeadlessFx.typeShortcut(KeyCode.K);
    on(() -> ((TextField) scene.lookup(".palette-field")).setText(typed));
    HeadlessFx.type(KeyCode.ENTER);
    awaitCalendar(title);
  }

  // --- Periods ---------------------------------------------------------------

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "DAY; Yesterday, Wednesday 28 February 2024; 28; Saturday 2 March 2024; 2",
        "THREE_DAYS; 26 Feb – 28 Feb 2024; 26; 6 Mar – 8 Mar 2024; 6",
        "WEEK; Week 8, February 2024; 22; Week 11, March 2024; 14",
        "MONTH; January 2024; 29; April 2024; 29",
        "YEAR; 2023; 28; 2026; 28"
      })
  void eachViewGoesBackForwardAndToToday(
      Kind kind, String before, String dayBefore, String after, String dayAfter) {
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n", "");
    run(command(kind));
    String now = title();
    HeadlessFx.run(() -> button("Previous").fire());
    awaitCalendar(before);
    assertEquals(dayBefore, current());
    for (int i = 0; i < 3; i++) {
      run(CommandId.GO_FORWARD);
    }
    awaitCalendar(after);
    assertEquals(dayAfter, current());
    HeadlessFx.typeShortcut(KeyCode.T);
    awaitCalendar(now);
    assertEquals("29", current());
    assertEquals("February 2024", monthTitle());
  }

  private static CommandId command(Kind kind) {
    return CommandId.valueOf("SHOW_" + kind.name());
  }

  private Button button(String accessibleText) {
    return all(scene.getRoot())
        .filter(Button.class::isInstance)
        .map(Button.class::cast)
        .filter(node -> accessibleText.equals(node.getAccessibleText()))
        .findFirst()
        .orElseThrow();
  }

  /** The month of the sidebar and the calendar have one date. */
  @Test
  void theMonthOfTheSidebarAndTheViewsAreOneDate() {
    open("* Walk\n<2024-03-13 Wed 10:00-11:00>\n", "");
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 9, February 2024");

    HeadlessFx.click(inMonth(14));
    awaitCalendar("Week 7, February 2024");
    assertEquals("14", current());
    assertEquals(
        LocalDate.of(2024, 2, 14),
        fx(() -> calendar().grid().selectionProperty().get().day().orElseThrow()));

    // Another day of the same week, with the keyboard in the view.
    HeadlessFx.run(() -> calendar().grid().requestFocus());
    HeadlessFx.type(KeyCode.RIGHT, KeyCode.RIGHT);
    HeadlessFx.awaitLayout(scene);
    assertEquals("16", current());
    assertEquals("Week 7, February 2024", title());

    run(CommandId.SHOW_MONTH);
    awaitCalendar("February 2024");
    HeadlessFx.type(KeyCode.PAGE_DOWN);
    awaitCalendar("March 2024");
    assertEquals("March 2024", monthTitle());
    assertEquals("16", current());
    // A day of April, which March shows.
    HeadlessFx.type(KeyCode.DOWN, KeyCode.DOWN, KeyCode.DOWN);
    HeadlessFx.awaitLayout(scene);
    assertEquals("March 2024", title());
    assertEquals("April 2024", monthTitle());
    assertEquals("6", current());

    run(CommandId.SHOW_YEAR);
    awaitCalendar("2024");
    assertEquals(
        Optional.of(LocalDate.of(2024, 4, 6)), fx(() -> calendar().year().dayProperty().get()));
    HeadlessFx.type(KeyCode.PAGE_UP);
    awaitCalendar("2023");
    assertEquals("April 2023", monthTitle());
  }

  @Test
  void aDayOfTheYearOpensTheDay() {
    open("* Walk\n<2024-03-13 Wed 10:00-11:00>\n", "");
    run(CommandId.SHOW_YEAR);
    awaitCalendar("2024");
    HeadlessFx.type(KeyCode.RIGHT, KeyCode.ENTER);
    awaitCalendar("Tomorrow, Friday 1 March 2024");
    assertEquals("Day", selectedHeaderButton());
    assertTrue(isFocused(calendar().grid()));
  }

  /** Choosing a day from a list still shows the list of the day, which has a before and after. */
  @Test
  void theListOfADayGoesOnToTheCalendar() {
    open("* Walk\nSCHEDULED: <2024-02-14 Wed>\n", "");
    assertTrue(fx(() -> window.commands().get(CommandId.GO_BACK).disabled().get()));
    HeadlessFx.click(inMonth(13));
    HeadlessFx.waitUntil("day", () -> title().equals("Tuesday 13 February 2024"));
    assertEquals("List", selectedHeaderButton());
    run(CommandId.GO_FORWARD);
    HeadlessFx.waitUntil("next", () -> title().equals("Wednesday 14 February 2024"));
    assertEquals("14", current());
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 7, February 2024");
    assertEquals("14", current());
  }

  @Test
  void aCalendarOnTodayFollowsIt() {
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n", "");
    run(CommandId.SHOW_DAY);
    awaitCalendar("Today, Thursday 29 February 2024");
    goToDay(LocalDate.of(2024, 3, 1));
    awaitCalendar("Today, Friday 1 March 2024");
    assertEquals("1", current());

    run(CommandId.GO_BACK);
    awaitCalendar("Yesterday, Thursday 29 February 2024");
    goToDay(LocalDate.of(2024, 3, 2));
    awaitCalendar("Thursday 29 February 2024");
  }

  /** It is another day now. */
  private void goToDay(LocalDate day) {
    files.today = day;
    session.refresh();
    TestWorkspace.await(session, state -> state.today().equals(day));
  }

  // --- The selection ---------------------------------------------------------

  @Test
  void anEntryOfTheWeekIsInTheInspectorAndIsCompleted() {
    String input = oracle("repeat-plus-week", "input.org");
    open(input, "");
    run(CommandId.SHOW_WEEK);
    run(CommandId.GO_FORWARD);
    awaitCalendar("Week 10, March 2024");
    assertTrue(fx(() -> window.commands().get(CommandId.MARK_DONE).disabled().get()));
    // A repeat of the entry, which stands for it.
    HeadlessFx.click(chip("Walk"));
    assertEquals(List.of("Walk"), selected());
    awaitInspector("Walk");

    run(CommandId.MARK_DONE);
    awaitOracle("repeat-plus-week");
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> files.read(file).equals(input));
    assertTrue(fx(() -> window.commands().get(CommandId.UNDO).disabled().get()));
  }

  @Test
  void anEntryOfTheMonthLosesItsDate() {
    String input = oracle("schedule-remove", "input.org");
    open(input, LOG);
    run(CommandId.SHOW_MONTH);
    awaitCalendar("February 2024");
    HeadlessFx.click(chip("Walk"));
    assertEquals(List.of("Walk"), selected());
    awaitInspector("Walk");
    assertEquals("1", current());

    run(CommandId.REMOVE_SCHEDULED);
    awaitOracle("schedule-remove");
    // It is no longer in the month, and the user is still on its day.
    HeadlessFx.waitUntil("nothing selected", () -> selected().isEmpty());
    assertEquals("1", current());
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> files.read(file).equals(input));
    assertTrue(fx(() -> window.commands().get(CommandId.UNDO).disabled().get()));
  }

  /** The popover is on the entry, wherever the inspector is. */
  @ParameterizedTest
  @EnumSource(
      value = Kind.class,
      names = {"WEEK", "MONTH"})
  void theDateOfAnEntryIsChangedInThePopover(Kind kind) {
    open("* TODO Walk\nSCHEDULED: <2024-02-27 Tue 10:00-11:00>\n", "");
    run(CommandId.TOGGLE_INSPECTOR);
    run(command(kind));
    HeadlessFx.waitUntil(
        "chips", () -> calendar().statusProperty().get() == CalendarPage.Status.READY);
    Node chip = chip("Walk");
    HeadlessFx.click(chip);
    assertSame(chip, fx(() -> calendar().selectedNode()));
    run(CommandId.SCHEDULE);
    HeadlessFx.waitUntil(
        "popover", () -> all(scene.getRoot()).anyMatch(DateTimePopover.class::isInstance));
  }

  @Test
  void theSelectionOfAHiddenViewIsNotThatOfTheWindow() {
    open("* TODO Walk\nSCHEDULED: <2024-02-27 Tue 10:00-11:00>\n", "");
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 9, February 2024");
    HeadlessFx.click(chip("Walk"));
    assertEquals(List.of("Walk"), selected());
    run(CommandId.SHOW_YEAR);
    awaitCalendar("2024");
    assertEquals(List.of(), selected());
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 9, February 2024");
    assertEquals(List.of("Walk"), selected());
    run(CommandId.SHOW_LIST);
    HeadlessFx.waitUntil("list", () -> title().equals("Today"));
    assertEquals(List.of(), selected());
  }

  // --- Moving ----------------------------------------------------------------

  private double dayWidth() {
    return fx(() -> {
      List<Double> places =
          calendar().grid().lookupAll(".day-heading").stream()
              .filter(Node::isVisible)
              .map(Node::getLayoutX)
              .sorted()
              .toList();
      return places.get(1) - places.get(0);
    });
  }

  /** One hour is as high as an entry of an hour, but for the pixel between two entries. */
  private double hourHeight(Node chipOfTwoHours) {
    return Math.round(fx(() -> chipOfTwoHours.getLayoutBounds().getHeight()) / 2);
  }

  private String notice() {
    return fx(() -> {
      Labeled notice = (Labeled) calendar().grid().lookup(".grid-notice");
      return notice.isVisible() ? notice.getText() : "";
    });
  }

  private Node openWeek(String text, String settings) {
    open(text, settings);
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 9, February 2024");
    return chip("Walk");
  }

  @Test
  void anEntryDraggedInTheWeekIsWritten() {
    String input = oracle("move-schedule-keeps-length", "input.org");
    Node chip = openWeek(input, LOG);
    HeadlessFx.drag(chip, 2 * dayWidth(), 4.25 * hourHeight(chip));
    awaitOracle("move-schedule-keeps-length");
    HeadlessFx.waitUntil("the day of the entry", () -> current().equals("2"));
    assertEquals("", notice());
    assertEquals(List.of(), banners());
    assertEquals(List.of("Walk"), selected());

    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> files.read(file).equals(input));
    assertTrue(fx(() -> window.commands().get(CommandId.UNDO).disabled().get()));
  }

  /** What the gate refuses is said where the user looks, and in the banner of every change. */
  @Test
  void aRefusedDragSaysWhyInTheGridAndInABanner() {
    Node chip = openWeek("* Walk\n<2024-02-29 Thu 10:00-12:00>\n", "");
    // Another program has changed the file, and the session does not know it yet.
    String other = "* Run\n<2024-02-28 Wed 10:00-12:00>\n";
    files.write("a.org", other);
    HeadlessFx.drag(chip, dayWidth(), 0);
    HeadlessFx.waitUntil("banner", () -> !banners().isEmpty());
    HeadlessFx.waitUntil("notice", () -> !notice().isEmpty());
    assertEquals(List.of("a.org was not changed"), banners());
    assertEquals(other, files.read(file));
  }

  /** Waits for the sheet with one change and returns what it is about. */
  private String awaitChange() {
    HeadlessFx.waitUntil("sheet", () -> changeSheet().isPresent());
    return fx(() -> {
      List<ChangeSheet.Page> pages = changeSheet().orElseThrow().pages();
      assertEquals(1, pages.size());
      assertTrue(pages.getFirst().diff().isPresent());
      return pages.getFirst().about();
    });
  }

  private Optional<ChangeSheet> changeSheet() {
    return all(scene.getRoot())
        .filter(ChangeSheet.class::isInstance)
        .map(ChangeSheet.class::cast)
        .findFirst();
  }

  @Test
  void aDragInADryRunWritesNothingAndSaysSoAsAnyChange() {
    String text = "* Walk\n<2024-02-29 Thu 10:00-12:00>\n";
    Node chip = openWeek(text, "safety.dry_run = true");
    HeadlessFx.drag(chip, dayWidth(), 0);
    assertEquals("a.org: move of a date", awaitChange());
    assertEquals(List.of(), banners());
    assertEquals(text, files.read(file));
    HeadlessFx.awaitLayout(scene);
    assertEquals("", notice());
    assertFalse(isMoving(calendar().grid()));
  }

  /** Git may be changing the files: the entry goes back, and nothing is kept for later. */
  @Test
  void aDragDuringASynchronisationIsRefused() {
    CountDownLatch end = new CountDownLatch(1);
    files.git =
        new GitSync(
            _ -> {
              try {
                end.await(1, TimeUnit.MINUTES);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              throw new IOException("no git in this test");
            },
            GitSync.Limits.DEFAULT);
    String text = "* Walk\n<2024-02-29 Thu 10:00-12:00>\n";
    Node chip = openWeek(text, "[git]\nenabled = true\nrepository = \"" + files.root() + "\"");
    try {
      run(CommandId.SYNC);
      HeadlessFx.waitUntil("running", () -> session.syncProperty().get().running().isPresent());
      HeadlessFx.drag(chip, dayWidth(), 0);
      HeadlessFx.waitUntil("notice", () -> !notice().isEmpty());
      HeadlessFx.waitUntil("banner", () -> !banners().isEmpty());
      assertTrue(notice().startsWith("A synchronisation is running"), notice());
      assertEquals(1, banners().size());
      HeadlessFx.awaitLayout(scene);
      assertFalse(isMoving(calendar().grid()));
    } finally {
      end.countDown();
    }
    HeadlessFx.waitUntil("end", () -> session.syncProperty().get().running().isEmpty());
    assertEquals(text, files.read(file));

    HeadlessFx.drag(chip("Walk"), dayWidth(), 0);
    HeadlessFx.waitUntil(
        "written", () -> files.read(file).equals(text.replace("02-29 Thu", "03-01 Fri")));
  }

  /** Whether an entry is drawn where it goes. */
  private static boolean isMoving(Node view) {
    return fx(() -> view.lookupAll(".chip-ghost").stream().anyMatch(Node::isVisible));
  }

  // --- The files change ------------------------------------------------------

  @Test
  void aChangeOfTheFilesKeepsThePlaceTheDayAndTheSelection() {
    open("* Walk\n<2024-02-27 Tue 10:00-11:00>\n* Run\n<2024-02-28 Wed 10:00-11:00>\n", "");
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 9, February 2024");
    HeadlessFx.click(chip("Run"));
    ScrollBar bar = fx(() -> (ScrollBar) calendar().grid().lookup(".scroll-bar"));
    on(() -> bar.setValue(123));

    files.edit(file, "* Walk\n<2024-02-27 Tue 10:00-11:00>", "* Swim\n<2024-02-26 Mon>");
    files.refresh(session, file);
    HeadlessFx.waitUntil(
        "another model",
        () ->
            calendar().grid().modelProperty().get().rows().items().stream()
                .anyMatch(row -> ((EntryRow) row).plainTitle().equals("Swim")));
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of("Run"), selected());
    assertEquals("28", current());
    assertEquals(123, fx(bar::getValue));
    assertTrue(
        fx(() ->
            session.stateProperty().get().content().listedFiles().stream()
                .anyMatch(now ->
                    now.file() == workbench.selectedEntriesProperty().get().getFirst().file())));

    // The entry goes to another day, and the user with it.
    files.edit(file, "<2024-02-28 Wed 10:00-11:00>", "<2024-03-01 Fri 10:00-11:00>");
    files.refresh(session, file);
    HeadlessFx.waitUntil("day", () -> current().equals("1"));
    assertEquals(List.of("Run"), selected());
  }

  /** The colours are those of the preferences, also of those that change now. */
  @ParameterizedTest
  @CsvSource({"SHOW_WEEK, 'Week 9, February 2024'", "SHOW_MONTH, February 2024"})
  void anEntryHasTheColourThatThePreferencesSay(CommandId view, String title) {
    String colors = "\ntodo.keyword.TODO.color = \"pink\"\ntags.color.water = \"teal\"\n";
    open(
        "* TODO Walk :water:\nSCHEDULED: <2024-02-29 Thu 10:00-11:00>\n",
        "agenda.color_by = \"keyword\"" + colors);
    run(view);
    awaitCalendar(title);
    assertTrue(chip("Walk").getStyleClass().contains("tint-pink"));

    settings("agenda.color_by = \"tag\"" + colors);
    session.refresh();
    TestWorkspace.await(
        session, state -> state.preferences().agenda().colorBy() == AgendaPreferences.ColorBy.TAG);
    HeadlessFx.waitUntil("tag", () -> calendar().selectedNode().lookupAll(".tint-teal").size() > 0);
    assertTrue(chip("Walk").getStyleClass().contains("tint-teal"));
    assertEquals(title, title());
  }

  /** What is in sight stays until the rest is there, and only the last wish counts. */
  @Test
  void theViewStaysUntilTheNextIsReady() {
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n", "");
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 9, February 2024");
    HeadlessFx.run(() -> {
      window.commands().get(CommandId.SHOW_MONTH).run();
      window.commands().get(CommandId.GO_FORWARD).run();
      window.commands().get(CommandId.GO_FORWARD).run();
      assertEquals(CalendarPage.Status.LOADING, calendar().statusProperty().get());
      assertTrue(all(calendar().node()).anyMatch(node -> node == calendar().grid()));
    });
    awaitCalendar("April 2024");
    assertEquals(YearMonth.of(2024, 4), fx(() -> calendar().month().modelProperty().get().month()));
    assertTrue(isFocused(calendar().month()));
  }

  @Test
  void aCalendarThatCannotBeMadeSaysSoAndComesBack() {
    AtomicBoolean fails = new AtomicBoolean(true);
    Messages english = Messages.load(Language.ENGLISH);
    file = files.write("a.org", "* Walk\n<2024-02-29 Thu>\n");
    settings("");
    show(
        new Messages(
            Language.ENGLISH,
            key -> {
              if (fails.get() && key.equals("calendar.item.all-day")) {
                throw new IllegalArgumentException(key);
              }
              return english.text(key);
            }),
        WindowState.DEFAULT);
    awaitReady();
    run(CommandId.SHOW_MONTH);
    HeadlessFx.waitUntil("message", () -> contains("This view cannot be shown"));
    assertEquals(CalendarPage.Status.FAILED, fx(() -> calendar().statusProperty().get()));
    assertTrue(fx(() -> workbench.hasFailed()));

    fails.set(false);
    run(CommandId.SHOW_MONTH);
    awaitCalendar("February 2024");
    chip("Walk");
    assertFalse(contains("This view cannot be shown"));
    assertTrue(isFocused(calendar().month()));
  }

  /** The filters of the sidebar narrow the calendar, and a search comes back to it. */
  @Test
  void theCalendarStaysWhenItIsNarrowedAndAfterASearch() {
    files.write("b.org", "#+CATEGORY: House\n* Sweep\n<2024-02-28 Wed>\n");
    open("#+CATEGORY: Garden\n* Walk\n<2024-02-29 Thu>\n", "");
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 9, February 2024");
    chip("Walk");
    HeadlessFx.click(
        fx(() ->
            scene.getRoot().lookupAll(".sidebar-row").stream()
                .filter(node ->
                    node instanceof ListCell<?> cell
                        && cell.getItem() instanceof Row row
                        && row.label().equals("House"))
                .findFirst()
                .orElseThrow()));
    awaitCalendar("Week 9, February 2024 · House");
    chip("Sweep");
    assertThrows(AssertionError.class, () -> chip("Walk"));

    HeadlessFx.typeShortcut(KeyCode.F);
    on(() -> window.searchField().setText("walk"));
    HeadlessFx.waitUntil("search", () -> !title().startsWith("Week"));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitCalendar("Week 9, February 2024 · House");
  }

  // --- The next window -------------------------------------------------------

  private void restart() {
    WindowState state = fx(window::state);
    HeadlessFx.run(window.stage()::hide);
    try (StateFile kept = new StateFile(files.data())) {
      kept.save(state);
    }
    show(Language.ENGLISH, new StateFile(files.data()).read());
    awaitReady();
  }

  @Test
  void theNextWindowShowsTheSameDaysOnTheSameDay() throws IOException {
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n", "");
    run(CommandId.SHOW_WEEK);
    run(CommandId.GO_FORWARD);
    awaitCalendar("Week 10, March 2024");
    HeadlessFx.type(KeyCode.RIGHT);
    HeadlessFx.awaitLayout(scene);
    assertEquals("8", current());

    restart();
    awaitCalendar("Week 10, March 2024");
    assertEquals("8", current());
    assertEquals("Week", selectedHeaderButton());
    assertTrue(fx(() -> workbench.isComplete()));
    assertFalse(Files.readString(files.data().resolve("state.toml")).contains("Walk"));

    files.today = LocalDate.of(2024, 3, 20);
    restart();
    awaitCalendar("Week 12, March 2024");
    assertEquals("20", current());

    // Then a list, which the calendar does not hide.
    run(CommandId.SHOW_LIST);
    HeadlessFx.waitUntil("list", () -> title().equals("Today"));
    restart();
    HeadlessFx.waitUntil("list", () -> title().equals("Today"));
    HeadlessFx.waitUntil(
        "rows",
        () -> workbench.list().list().statusProperty().get() == AgendaListView.Status.READY);
    assertEquals("List", selectedHeaderButton());
  }

  // --- Nothing to show -------------------------------------------------------

  @Test
  void withoutAFolderThereIsNoCalendar() {
    show(Language.ENGLISH, showing(new ShownCalendar(Kind.WEEK, TODAY, TODAY)));
    TestWorkspace.await(session, now -> now.phase() instanceof NoWorkspace);
    HeadlessFx.awaitLayout(scene);
    for (CommandId id :
        List.of(
            CommandId.SHOW_DAY,
            CommandId.SHOW_THREE_DAYS,
            CommandId.SHOW_WEEK,
            CommandId.SHOW_MONTH,
            CommandId.SHOW_YEAR,
            CommandId.GO_BACK,
            CommandId.GO_FORWARD,
            CommandId.GO_TODAY)) {
      assertTrue(fx(() -> window.commands().get(id).disabled().get()), id.name());
    }
    assertTrue(contains("No folder yet"));
  }

  @Test
  void aFolderWithoutFileSaysSoInPlaceOfTheCalendar() throws IOException {
    Files.createDirectories(files.root());
    settings("");
    show(Language.ENGLISH, showing(new ShownCalendar(Kind.WEEK, TODAY, TODAY)));
    TestWorkspace.await(session, now -> now.phase() instanceof Ready);
    HeadlessFx.awaitLayout(scene);
    run(CommandId.SHOW_MONTH);
    HeadlessFx.awaitLayout(scene);
    assertTrue(contains("No Org file found"));
    assertTrue(fx(() -> window.commands().get(CommandId.GO_BACK).disabled().get()));

    // The first file is shown where the user was.
    files.refresh(session, files.write("a.org", "* Walk\n<2024-02-29 Thu 10:00-11:00>\n"));
    awaitCalendar("February 2024");
    chip("Walk");
  }

  /** An agenda without an entry is an empty grid: it is where one makes the first. */
  @Test
  void daysWithoutEntriesAreShown() {
    open("* Walk\n", "");
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 9, February 2024");
    assertEquals(7, fx(() -> calendar().grid().modelProperty().get().days().size()));
  }

  private boolean contains(String text) {
    return fx(() ->
        all(scene.lookup(".content-pane"))
            .anyMatch(node -> node instanceof Labeled label && text.equals(label.getText())));
  }

  private static WindowState showing(WindowState.Shown shown) {
    WindowState first = WindowState.DEFAULT;
    return new WindowState(
        first.width(),
        first.height(),
        first.position(),
        first.fullScreen(),
        first.panes(),
        first.sidebarGroups(),
        Optional.of(shown),
        first.captured());
  }

  // --- For the eye -----------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    files.write(
        "plans.org",
        """
        #+CATEGORY: Garden
        * TODO Order the seeds :shop:
        SCHEDULED: <2024-02-26 Mon>
        * DONE Turn the compost
        SCHEDULED: <2024-02-27 Tue 09:00-10:30>
        * TODO Prune the apple trees
        SCHEDULED: <2024-02-28 Wed 10:00-12:00>
        * Visit of the neighbours
        <2024-02-29 Thu 14:00-15:30>
        * TODO Water the greenhouse
        SCHEDULED: <2024-02-29 Thu 08:00 +1d>
        * TODO Reserve the tiller
        DEADLINE: <2024-03-01 Fri>
        """);
    files.write(
        "house.org",
        """
        #+CATEGORY: House
        * TODO Sweep the chimney
        SCHEDULED: <2024-02-29 Thu 14:30-16:00>
        * Painters
        <2024-02-27 Tue>--<2024-02-29 Thu>
        * TODO Read the meters
        SCHEDULED: <2024-01-05 Fri 11:00 +1w>
        """);
    settings("");
    show(language, WindowState.DEFAULT);
    awaitReady();
    for (Kind kind : List.of(Kind.WEEK, Kind.MONTH, Kind.YEAR, Kind.DAY)) {
      run(command(kind));
      HeadlessFx.waitUntil(
          "calendar", () -> calendar().statusProperty().get() == CalendarPage.Status.READY);
      if (kind != Kind.YEAR) {
        HeadlessFx.click(chip("Visit"));
      }
      HeadlessFx.awaitLayout(scene);
      Snapshots.save(
          "window-" + kind.word() + "-" + (language == Language.FRENCH ? "fr" : "en"), scene);
    }
  }
}
