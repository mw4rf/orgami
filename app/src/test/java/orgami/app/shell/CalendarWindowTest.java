package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.Region;
import javafx.scene.robot.Robot;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.calendar.Period.Kind;
import orgami.app.calendar.TimeGridView;
import orgami.app.calendar.TimelineModel;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.ConfirmSheet;
import orgami.app.controls.DateTimePopover;
import orgami.app.controls.RequirementsSheet;
import orgami.app.editor.EditorControl;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.session.Session;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.shell.WindowState.ShownCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.testing.Typeface;
import orgami.app.views.CalendarPage;
import orgami.app.views.CaptureSheet;
import orgami.app.views.DayNotePane;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.sync.GitSync;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.store.FileLook;
import orgami.store.OrderedFiles;
import orgami.store.WritePolicy;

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
              TestWorkspace.PANES,
              messages,
              new Commands(messages, Map.of()),
              state);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), 1000, 800);
    scene = fx(() -> window.stage().getScene());
    session.start();
  }

  private void settings(String settings) {
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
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
    return OrderedFiles.read(file);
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
    return EntryWindow.isInSight(node);
  }

  private WindowHeader header() {
    return (WindowHeader) scene.lookup(".window-header");
  }

  // --- Reaching the views ----------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void theHeaderShowsEachView(Typeface font) {
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n", font.in("[ui]\n"));
    // The buttons are there where they have room, which the font decides.
    double width = Math.max(1000, Math.ceil(fx(() -> header().widthForViews())));
    HeadlessFx.run(() -> window.stage().setWidth(width));
    HeadlessFx.waitUntil("width", () -> scene.getWidth() == width);
    HeadlessFx.awaitLayout(scene);
    for (var view :
        List.of(
            Map.entry("Week", "Week 9, February 2024"),
            Map.entry("Month", "February 2024"),
            Map.entry("Year", "2024"),
            Map.entry("List", "February 2024"),
            Map.entry("Day", "Today, Thursday 29 February 2024"))) {
      Node button =
          fx(() ->
              scene.getRoot().lookupAll(".toggle-button").stream()
                  .filter(node ->
                      isInSight(node) && ((ToggleButton) node).getText().equals(view.getKey()))
                  .findFirst()
                  .orElseThrow());
      HeadlessFx.click(button);
      awaitCalendar(view.getValue());
      assertEquals(view.getKey(), selectedHeaderButton());
      assertEquals("29", current());
    }
    run(CommandId.SHOW_LAST_LIST);
    HeadlessFx.waitUntil("list", () -> title().equals("Today"));
    assertEquals("", selectedHeaderButton());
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
    HeadlessFx.typeShortcut(KeyCode.DIGIT5);
    awaitCalendar("February 2024");
    assertTrue(isFocused(calendar().timeline()));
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

    run(CommandId.SHOW_LAST_LIST);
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
            Map.entry("Show List", "February 2024"),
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
        "show list; February 2024",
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
        "YEAR; 2023; 28; 2026; 28",
        "LIST; February 2024; 22; March 2024; 14"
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
    assertEquals("", selectedHeaderButton());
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

  // --- The editor ------------------------------------------------------------

  private static final String HEAD = "* TODO Walk\nSCHEDULED: <2024-02-27 Tue 10:00-11:00>\n";
  private static final String NOTE = "Bring water.\n";

  private boolean isEditing() {
    return fx(() -> workbench.notes().node().getScene() != null);
  }

  private void awaitText(String text) {
    HeadlessFx.waitUntil("editor", this::isEditing);
    HeadlessFx.awaitLayout(scene);
    assertEquals(text, fx(() -> workbench.notes().editor().text()));
  }

  private static void doubleClick(Node node) {
    HeadlessFx.run(() -> {
      Bounds bounds = node.localToScreen(node.getLayoutBounds());
      var robot = new Robot();
      robot.mouseMove(bounds.getCenterX(), bounds.getCenterY());
      robot.mouseClick(MouseButton.PRIMARY);
      robot.mouseClick(MouseButton.PRIMARY);
    });
  }

  private void typeNote(String text) {
    on(() -> ((EditorControl) workbench.notes().node().lookup(".org-editor")).type(text));
  }

  /** Enter and a double click open the entry; the calendar comes back as it was left. */
  @ParameterizedTest
  @EnumSource(
      value = Kind.class,
      names = {"DAY", "THREE_DAYS", "WEEK", "MONTH", "LIST"})
  void anEntryIsOpenedInTheEditor(Kind kind) {
    open("* Run\n<2024-02-28 Wed 10:00-11:00>\n" + HEAD + NOTE, "");
    HeadlessFx.click(inMonth(27));
    run(command(kind));
    HeadlessFx.waitUntil(
        "view",
        () ->
            calendar().kind() == kind
                && calendar().statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.awaitLayout(scene);
    String shown = title();
    Supplier<Node> walk = () -> kind == Kind.LIST ? line("Walk") : chip("Walk");
    HeadlessFx.click(walk.get());
    HeadlessFx.type(KeyCode.ENTER);
    awaitText(NOTE);
    assertEquals(List.of("Walk"), selected());

    HeadlessFx.type(KeyCode.ESCAPE);
    awaitCalendar(shown);
    assertFalse(isEditing());
    assertEquals(kind, fx(() -> calendar().kind()));
    assertEquals("27", current());
    assertEquals(List.of("Walk"), selected());
    assertTrue(isFocused(focusOf(kind)));

    doubleClick(walk.get());
    awaitText(NOTE);
  }

  private Node focusOf(Kind kind) {
    return switch (kind) {
      case DAY, THREE_DAYS, WEEK -> calendar().grid();
      case MONTH -> calendar().month();
      case YEAR -> calendar().year();
      case LIST -> calendar().timeline();
    };
  }

  @Test
  void aRowOfAListIsOpenedInTheEditor() {
    open(HEAD + NOTE, "");
    HeadlessFx.click(inMonth(27));
    HeadlessFx.waitUntil("row", () -> workbench.list().list().listProperty().get().size() > 0);
    on(() -> workbench.list().list().requestFocus());
    on(() -> assertTrue(workbench.list().list().select(row -> row.plainTitle().equals("Walk"))));
    HeadlessFx.type(KeyCode.ENTER);
    awaitText(NOTE);
  }

  /** What is typed is saved, and the calendar takes the keyboard then. */
  @Test
  void aCalendarTakesThePlaceOfTheEditor() {
    open(HEAD + NOTE, "");
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 9, February 2024");
    HeadlessFx.click(chip("Walk"));
    HeadlessFx.type(KeyCode.ENTER);
    awaitText(NOTE);
    assertTrue(fx(() -> window.commands().get(CommandId.GO_FORWARD).disabled().get()));
    assertTrue(fx(() -> window.commands().get(CommandId.TOGGLE_CLOSED_ENTRIES).disabled().get()));
    on(() -> {
      EditorControl control = (EditorControl) workbench.notes().node().lookup(".org-editor");
      control.select(
          control.document().pointAt(NOTE.length() - 1),
          control.document().pointAt(NOTE.length() - 1));
    });
    typeNote(" Slowly.");
    run(CommandId.SHOW_MONTH);
    awaitCalendar("February 2024");
    assertFalse(isEditing());
    assertTrue(isFocused(calendar().month()));
    assertEquals("27", current());
    assertEquals(HEAD + "Bring water. Slowly.\n", files.read(file));
  }

  /** The user who keeps an unsaved text has gone nowhere in the calendar either. */
  @ParameterizedTest
  @EnumSource(
      value = CommandId.class,
      names = {"SHOW_MONTH", "GO_TODAY"})
  void theCalendarStaysWhereItIsIfTheEditorIsNotLeft(CommandId command) {
    open(HEAD + NOTE, "[safety]\ndry_run = true\n");
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 9, February 2024");
    HeadlessFx.click(chip("Walk"));
    HeadlessFx.type(KeyCode.ENTER);
    awaitText(NOTE);
    typeNote("x");
    run(command);
    HeadlessFx.waitUntil("question", () -> window.sheets().openProperty().get());
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("answer", () -> !window.sheets().openProperty().get());
    assertTrue(isEditing());
    assertEquals(Kind.WEEK, fx(() -> calendar().kind()));
    assertEquals(LocalDate.of(2024, 2, 27), fx(() -> calendar().date()));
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
    run(CommandId.SHOW_LAST_LIST);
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
      Labeled notice = (Labeled) calendar().node().lookup(".grid-notice");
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

  /** The month goes the same way, with the same words. */
  @Test
  void anEntryDraggedInTheMonthIsWritten() {
    String input = oracle("move-day-body", "input.org");
    open(input, "");
    run(CommandId.SHOW_MONTH);
    awaitCalendar("February 2024");
    Node chip = chip("Walk");
    double width = fx(() -> chip.getParent().getLayoutBounds().getWidth());
    HeadlessFx.drag(chip, 3 * width, 0);
    awaitOracle("move-day-body");
    HeadlessFx.waitUntil("the day of the entry", () -> current().equals("2"));
    assertEquals(List.of("Walk"), selected());
    assertEquals("", notice());

    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> files.read(file).equals(input));
    HeadlessFx.waitUntil("back", () -> current().equals("28"));

    // Another program has changed the file, and the session does not know it yet.
    String other = "* Run\n<2024-02-28 Wed 10:00-12:00>\n";
    files.write("a.org", other);
    HeadlessFx.drag(chip("Walk"), -width, 0);
    HeadlessFx.waitUntil("notice", () -> !notice().isEmpty());
    HeadlessFx.waitUntil("banner", () -> !banners().isEmpty());
    assertEquals(List.of("a.org was not changed"), banners());
    assertEquals(other, files.read(file));
  }

  /** Another program has made the same move, and the session does not know it yet. */
  @ParameterizedTest
  @EnumSource(
      value = Kind.class,
      names = {"WEEK", "MONTH"})
  void aMoveThatChangesNothingWaitsForNothingAndSaysNothing(Kind kind) {
    String text =
        "* TODO Walk\nSCHEDULED: <2024-02-28 Wed 10:00-12:00>\n:PROPERTIES:\n:ID: walk\n:END:\n";
    String moved = text.replace("28 Wed", "29 Thu");
    open(text, "");
    run(command(kind));
    HeadlessFx.waitUntil(
        "chips", () -> calendar().statusProperty().get() == CalendarPage.Status.READY);
    Node chip = chip("Walk");
    double day =
        kind == Kind.WEEK ? dayWidth() : fx(() -> chip.getParent().getLayoutBounds()).getWidth();
    double left = leftOf(chip);
    files.write("a.org", moved);

    HeadlessFx.drag(chip, day, 0);
    HeadlessFx.waitUntil("nothing waits", () -> !hasGhost());
    assertEquals(left, leftOf(chip("Walk")), 1);
    assertEquals("", notice());
    assertEquals(List.of(), banners());
    assertEquals(List.of(), session.writer().incidents());
    assertTrue(fx(() -> window.commands().get(CommandId.UNDO).disabled().get()));
    assertEquals(moved, files.read(file));

    files.refresh(session, file);
    HeadlessFx.waitUntil("the day of the entry", () -> current().equals("29"));
    assertEquals(left + day, leftOf(chip("Walk")), 1);
    assertFalse(fx(this::hasGhost));
    assertEquals(List.of("Walk"), selected());
  }

  private double leftOf(Node chip) {
    return fx(() -> chip.localToScene(chip.getLayoutBounds()).getMinX());
  }

  /** Whether an entry is drawn where it was dropped, until the file has it there. */
  private boolean hasGhost() {
    return all(calendar().node())
        .anyMatch(node -> node.getStyleClass().contains("chip-ghost") && isInSight(node));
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
    HeadlessFx.waitUntil("nothing waits", () -> !isMoving(calendar().grid()));
    assertEquals("", notice());
  }

  @Test
  void aDragOfTheMonthInADryRunShowsTheChangeAndWritesNothing() {
    String text = "* Walk\n<2024-02-28 Wed 10:00-12:00>\n";
    open(text, "safety.dry_run = true");
    run(CommandId.SHOW_MONTH);
    awaitCalendar("February 2024");
    Node chip = chip("Walk");
    double left = leftOf(chip);
    HeadlessFx.drag(chip, fx(() -> chip.getParent().getLayoutBounds()).getWidth(), 0);
    assertEquals("a.org: move of a date", awaitChange());
    HeadlessFx.waitUntil("nothing waits", () -> !isMoving(calendar().month()));
    assertEquals(left, leftOf(chip("Walk")), 1);
    assertEquals("", notice());
    assertEquals(List.of(), banners());
    assertEquals(text, files.read(file));
  }

  @Test
  void theLastChangeIsTheMoveThatWasJustMade() {
    Node chip = openWeek("* Walk\n<2024-02-28 Wed 10:00-12:00>\n", "");
    HeadlessFx.drag(chip, dayWidth(), 0);
    HeadlessFx.waitUntil("moved", () -> current().equals("29"));
    assertEquals("* Walk\n<2024-02-29 Thu 10:00-12:00>\n", files.read(file));
    run(CommandId.SHOW_LAST_CHANGE);
    assertEquals("a.org: move of a date", awaitChange());
    assertEquals(
        List.of("<2024-02-28 Wed 10:00-12:00>", "<2024-02-29 Thu 10:00-12:00>"),
        fx(() ->
            changeSheet().orElseThrow().pages().getFirst().diff().orElseThrow().lines().stream()
                .filter(line -> line.kind() != LineDiff.Kind.KEPT)
                .map(line -> line.text().strip())
                .toList()));
  }

  private static ContextMenu menu() {
    return fx(() ->
        Window.getWindows().stream()
            .filter(ContextMenu.class::isInstance)
            .map(ContextMenu.class::cast)
            .filter(ContextMenu::isShowing)
            .findFirst()
            .orElseThrow(() -> new AssertionError("no menu")));
  }

  private static void requestMenu(Node node, boolean withKeys) {
    HeadlessFx.run(() -> {
      Bounds bounds = node.localToScene(node.getLayoutBounds());
      double x = bounds.getCenterX();
      double y = bounds.getMinY() + 3;
      Event.fireEvent(
          node,
          new ContextMenuEvent(
              ContextMenuEvent.CONTEXT_MENU_REQUESTED,
              x,
              y,
              x,
              y,
              withKeys,
              new PickResult(node, x, y)));
    });
  }

  private static void choose(ContextMenu menu, String title) {
    HeadlessFx.run(() ->
        menu.getItems().stream()
            .filter(item -> title.equals(item.getText()))
            .findFirst()
            .orElseThrow()
            .fire());
    HeadlessFx.run(menu::hide);
  }

  @ParameterizedTest
  @EnumSource(
      value = Kind.class,
      names = {"WEEK", "MONTH", "LIST"})
  void aLetterOfTheMenuGivesTheState(Kind kind) {
    String date = "<2024-02-29 Thu 08:00-09:00>\n";
    open("#+TODO: OPEN(o) | SHUT(s)\n* OPEN Run\n" + date, "");
    run(command(kind));
    HeadlessFx.waitUntil(
        "view",
        () ->
            calendar().kind() == kind
                && calendar().statusProperty().get() == CalendarPage.Status.READY);
    Node run = kind == Kind.LIST ? line("Run") : chip("Run");
    HeadlessFx.click(run);
    requestMenu(run, false);
    menu();
    HeadlessFx.type(KeyCode.S);
    HeadlessFx.waitUntil(
        "state", () -> files.read(file).startsWith("#+TODO: OPEN(o) | SHUT(s)\n* SHUT Run\n"));
  }

  private RequirementsSheet awaitValues() {
    HeadlessFx.waitUntil(
        "values",
        () -> fx(() -> all(scene.getRoot()).anyMatch(RequirementsSheet.class::isInstance)));
    return fx(() ->
        all(scene.getRoot())
            .filter(RequirementsSheet.class::isInstance)
            .map(RequirementsSheet.class::cast)
            .findFirst()
            .orElseThrow());
  }

  /** The menu of the rows, for the entry under the pointer: the one that was selected is not. */
  @ParameterizedTest
  @EnumSource(
      value = Kind.class,
      names = {"DAY", "WEEK", "MONTH", "LIST"})
  void theMenuOfAnEntryIsThatOfTheRows(Kind kind) {
    String run = "* TODO Run\n<2024-02-29 Thu 08:00-09:00>\n";
    String walk = "* TODO Walk\n<2024-02-29 Thu 10:00-12:00>\n";
    open(run + walk, "todo.keyword.DONE.requires = [\"Effort\"]");
    run(command(kind));
    HeadlessFx.waitUntil(
        "view",
        () ->
            calendar().kind() == kind
                && calendar().statusProperty().get() == CalendarPage.Status.READY);
    Function<String, Node> entry = title -> kind == Kind.LIST ? line(title) : chip(title);
    HeadlessFx.click(entry.apply("Run"));
    HeadlessFx.waitUntil("selected", () -> selected().equals(List.of("Run")));
    requestMenu(entry.apply("Walk"), false);
    assertEquals(List.of("Walk"), selected());
    ContextMenu shown = menu();
    assertTrue(
        fx(() ->
            shown.getItems().stream()
                .anyMatch(item -> "Delete Entry…".equals(item.getText()) && !item.isDisable())));

    // What the state wants is asked for, as anywhere else.
    choose(shown, "DONE");
    RequirementsSheet sheet = awaitValues();
    assertEquals(run + walk, files.read(file));
    TextField effort =
        fx(() ->
            all(sheet)
                .filter(TextField.class::isInstance)
                .map(TextField.class::cast)
                .findFirst()
                .orElseThrow());
    HeadlessFx.run(() -> effort.setText("1:00"));
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    String done =
        run + "* DONE Walk\n:PROPERTIES:\n:Effort:   1:00\n:END:\n<2024-02-29 Thu 10:00-12:00>\n";
    HeadlessFx.waitUntil("done", () -> files.read(file).equals(done));
  }

  @Test
  void theKeyboardAsksForTheMenuOfTheSelectedEntry() {
    Node chip = openWeek("* TODO Walk\n<2024-02-29 Thu 10:00-12:00>\n", "");
    HeadlessFx.click(chip);
    HeadlessFx.waitUntil("selected", () -> selected().equals(List.of("Walk")));
    requestMenu(calendar().grid(), true);
    choose(menu(), "DONE");
    HeadlessFx.waitUntil("done", () -> files.read(file).startsWith("* DONE Walk\n"));
  }

  @Test
  void aStateThatWantsValuesAsksForThemFromTheWeek() {
    String text = "* TODO Walk\n<2024-02-29 Thu 10:00-12:00>\n";
    Node chip = openWeek(text, "todo.keyword.DONE.requires = [\"Effort\"]");
    HeadlessFx.click(chip);
    HeadlessFx.waitUntil("selected", () -> selected().equals(List.of("Walk")));
    run(CommandId.MARK_DONE);
    awaitValues();
    assertEquals(text, files.read(file));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil(
        "closed",
        () -> fx(() -> all(scene.getRoot()).noneMatch(RequirementsSheet.class::isInstance)));
    assertEquals(text, files.read(file));
  }

  /** It is kept, says which entry stayed, and goes once that one is moved after all. */
  @Test
  void theBannerOfARefusedMoveNamesTheEntryAndGoesWithIt() {
    Node chip = openWeek("* Walk\n<2024-02-28 Wed 10:00-12:00>\n", "");
    String other = "* Walk\n<2024-02-28 Wed 10:00-12:00>\nA line.\n";
    files.write("a.org", other);
    HeadlessFx.drag(chip, dayWidth(), 0);
    HeadlessFx.waitUntil("banner", () -> !banners().isEmpty());
    Banner banner = fx(() -> window.banners().banners().getFirst());
    assertEquals(Banner.Tone.REFUSAL, banner.tone());
    assertEquals("“Walk”: move of a date", banner.about());
    assertEquals(Optional.of(file), banner.subject().file());
    assertEquals(1, banner.subject().concern().entries().size());

    files.refresh(session, file);
    HeadlessFx.waitUntil("read", () -> !fx(this::hasGhost));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil("the new text", () -> selectedIsOf(other));
    assertEquals(List.of("a.org was not changed"), banners());
    HeadlessFx.drag(chip("Walk"), dayWidth(), 0);
    HeadlessFx.waitUntil("moved", () -> files.read(file).equals(other.replace("28 Wed", "29 Thu")));
    HeadlessFx.waitUntil("settled", () -> banners().isEmpty());
  }

  private boolean selectedIsOf(String text) {
    return fx(() ->
        workbench.selectedEntriesProperty().get().stream()
            .anyMatch(entry -> entry.file().document().text().equals(text)));
  }

  /**
   * A move and a command on the same entry, the second one asked for while the first is written:
   * the entry is not as the second one knew it, which is refused and says so. Nothing is mixed.
   */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void ofAMoveAndACommandAtOnceTheFirstIsMade(boolean moveFirst) {
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch go = new CountDownLatch(1);
    files.policy =
        _ ->
            (_, _) -> {
              asked.countDown();
              await(go);
              return new WritePolicy.Answer.Allow();
            };
    String before = "* Plan\n** Walk\n<2024-02-28 Wed 10:00-12:00>\n";
    Node chip = openWeek(before, "");
    HeadlessFx.click(chip);
    HeadlessFx.waitUntil("selected", () -> selected().equals(List.of("Walk")));
    Runnable move = () -> HeadlessFx.drag(chip, dayWidth(), 0);
    Runnable command = () -> run(CommandId.PROMOTE);
    try {
      (moveFirst ? move : command).run();
      await(asked);
      (moveFirst ? command : move).run();
    } finally {
      go.countDown();
    }
    HeadlessFx.waitUntil("banner", () -> !banners().isEmpty());
    assertEquals(List.of("a.org was not changed"), banners());
    assertEquals(
        moveFirst ? before.replace("28 Wed", "29 Thu") : before.replace("** Walk", "* Walk"),
        files.read(file));
    // The refusal of the move is told in the grid after the banner, and what was dropped may be out
    // of sight before. A move that was made ended before the banner of the command.
    if (!moveFirst) {
      HeadlessFx.waitUntil("notice", () -> !notice().isEmpty());
    }
    HeadlessFx.waitUntil("nothing waits", () -> !fx(this::hasGhost));
    HeadlessFx.awaitLayout(scene);
    assertEquals(moveFirst, notice().isEmpty());

    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> files.read(file).equals(before));
    HeadlessFx.waitUntil("one step", () -> window.commands().get(CommandId.UNDO).disabled().get());
  }

  private static void await(CountDownLatch latch) {
    try {
      assertTrue(latch.await(1, TimeUnit.MINUTES));
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  void anEntryIsDeletedFromTheWeek() {
    String before = "* Other\n<2024-02-29 Thu>\n* Walk\n<2024-02-28 Wed 10:00-12:00>\n";
    Node chip = openWeek(before, "");
    HeadlessFx.click(chip);
    HeadlessFx.waitUntil("selected", () -> selected().equals(List.of("Walk")));
    run(CommandId.DELETE_ENTRY);
    HeadlessFx.waitUntil(
        "asked", () -> fx(() -> all(scene.getRoot()).anyMatch(ConfirmSheet.class::isInstance)));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("deleted", () -> files.read(file).equals("* Other\n<2024-02-29 Thu>\n"));
    HeadlessFx.waitUntil("nothing selected", () -> selected().isEmpty());
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("back", () -> files.read(file).equals(before));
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
    Node chip =
        openWeek(
            text,
            "[git]\nenabled = true\ncommit = \"manual\"\nsync = \"manual\"\nrepository = "
                + TestWorkspace.quoted(files.root()));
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
    SidebarLines.click(scene, "House");
    awaitCalendar("Week 9, February 2024 · House");
    chip("Sweep");
    assertThrows(AssertionError.class, () -> chip("Walk"));

    HeadlessFx.typeShortcut(KeyCode.F);
    on(() -> window.searchField().setText("walk"));
    HeadlessFx.waitUntil("search", () -> !title().startsWith("Week"));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitCalendar("Week 9, February 2024 · House");
  }

  // --- The list by day -------------------------------------------------------

  private Node line(String title) {
    HeadlessFx.awaitLayout(scene);
    return fx(() ->
        all(calendar().timeline())
            .filter(node -> node.getStyleClass().contains("timeline-entry") && isInSight(node))
            .filter(node -> String.valueOf(node.getAccessibleText()).contains(title))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no line " + title)));
  }

  private TimelineModel days() {
    return fx(() -> calendar().timeline().modelProperty().get());
  }

  private List<String> listed() {
    return days().rows().items().stream()
        .filter(EntryRow.class::isInstance)
        .map(row -> ((EntryRow) row).plainTitle())
        .toList();
  }

  /** The list has asked for nothing that has not come. */
  private void awaitAnswers() {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil(
        "answers",
        () ->
            calendar().statusProperty().get() == CalendarPage.Status.READY
                && calendar()
                    .timeline()
                    .wanted()
                    .equals(Optional.of(calendar().timeline().modelProperty().get().period())));
    HeadlessFx.awaitLayout(scene);
  }

  /** An entry on each second day of some months, from the first of January 2023 on. */
  private static String manyDays() {
    return Stream.iterate(LocalDate.of(2023, 1, 1), day -> day.plusDays(2))
        .limit(500)
        .map(day -> "* E" + day + "\n<" + day + ">\n")
        .collect(Collectors.joining());
  }

  /** The title and the month of the sidebar go on with the user, whom a click takes elsewhere. */
  @Test
  void theListHasTheDateOfTheOtherViews() {
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n* Run\n<2024-03-13 Wed>\n", "");
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 9, February 2024");
    run(CommandId.SHOW_LIST);
    awaitCalendar("February 2024");
    awaitAnswers();
    HeadlessFx.click(line("Run"));
    assertEquals("13", current());
    assertEquals("March 2024", title());
    assertEquals(List.of("Run"), selected());
    assertSame(line("Run"), fx(() -> calendar().selectedNode()));
    awaitInspector("Run");
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 11, March 2024");
    assertEquals("13", current());
    run(CommandId.SHOW_LIST);
    awaitCalendar("March 2024");
    assertEquals(List.of("Run"), selected());
    run(CommandId.GO_TODAY);
    awaitCalendar("February 2024");
    assertEquals(List.of(), selected());
    assertEquals("29", current());
  }

  /** Days without an entry hold nobody back, and a day that is far away comes at once. */
  @Test
  void theListGoesToDaysThatAreNotThere() {
    open("* Walk\n<2024-02-29 Thu>\n* Run\n<2023-01-02 Mon>\n", "");
    run(CommandId.SHOW_LIST);
    awaitCalendar("February 2024");
    for (int i = 0; i < 4; i++) {
      run(CommandId.GO_FORWARD);
      awaitAnswers();
    }
    assertEquals("28", current());
    assertEquals("March 2024", title());

    HeadlessFx.run(() -> {
      for (int i = 0; i < 64; i++) {
        window.commands().get(CommandId.GO_BACK).run();
      }
    });
    awaitCalendar("January 2023");
    awaitAnswers();
    assertEquals("5", current());
    assertTrue(days().period().contains(LocalDate.of(2023, 1, 5)));
    assertTrue(listed().contains("Run"));
    run(CommandId.GO_TODAY);
    awaitCalendar("February 2024");
    awaitAnswers();
    assertEquals("29", current());
    line("Walk");
  }

  /** More days come at both ends as long as the user goes on, whatever has changed meanwhile. */
  @Test
  void theSelectionStaysWhenDaysComeAbove() {
    open(manyDays(), "");
    run(CommandId.SHOW_LIST);
    awaitCalendar("February 2024");
    awaitAnswers();
    HeadlessFx.click(line("E2024-02-29"));
    HeadlessFx.awaitLayout(scene);
    LocalDate first = days().period().first();

    // The bar at its top asks for days, which come above the line that the user is on.
    ScrollBar bar = fx(() -> (ScrollBar) calendar().timeline().lookup(".scroll-bar"));
    on(() -> bar.setValue(0));
    HeadlessFx.waitUntil("before", () -> days().period().first().isBefore(first));
    awaitAnswers();
    assertEquals(List.of("E2024-02-29"), selected());
    assertEquals("29", current());
    assertTrue(fx(bar::getValue) > 0);

    // The files change, and the days already asked for stay.
    LocalDate now = days().period().first();
    files.edit(file, "* E2024-02-29\n", "* TODO E2024-02-29\n");
    files.refresh(session, file);
    HeadlessFx.waitUntil(
        "keyword",
        () -> workbench.selectedEntriesProperty().get().getFirst().keyword().isPresent());
    awaitAnswers();
    assertFalse(days().period().first().isAfter(now));
    assertEquals(List.of("E2024-02-29"), selected());
    on(() -> bar.setValue(0));
    HeadlessFx.waitUntil("before", () -> days().period().first().isBefore(now));
  }

  @Test
  void theListIsNarrowedAndComesBackAfterASearch() {
    files.write("b.org", "#+CATEGORY: House\n* Sweep\n<2024-02-28 Wed>\n");
    open("#+CATEGORY: Garden\n* Walk\n<2024-02-29 Thu>\n", "");
    run(CommandId.SHOW_LIST);
    awaitCalendar("February 2024");
    assertEquals(List.of("Sweep", "Walk"), listed());
    SidebarLines.click(scene, "House");
    awaitCalendar("February 2024 · House");
    awaitAnswers();
    assertEquals(List.of("Sweep"), listed());

    HeadlessFx.typeShortcut(KeyCode.F);
    on(() -> window.searchField().setText("walk"));
    HeadlessFx.waitUntil("search", () -> !title().startsWith("February"));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitCalendar("February 2024 · House");
    awaitAnswers();
    assertEquals(List.of("Sweep"), listed());
  }

  // --- The closed entries ----------------------------------------------------

  private static final String CLOSED =
      "* DONE Walk\nCLOSED: [2024-02-29 Thu 10:00]\n* Run\n<2024-02-28 Wed>\n";

  private CheckMenuItem closedInMenu() {
    return fx(() ->
        all(scene.getRoot())
            .filter(MenuBar.class::isInstance)
            .flatMap(bar -> ((MenuBar) bar).getMenus().stream())
            .flatMap(menu -> menu.getItems().stream())
            .filter(CheckMenuItem.class::isInstance)
            .map(CheckMenuItem.class::cast)
            .filter(item -> "Closed Entries in the Calendar".equals(item.getText()))
            .findFirst()
            .orElseThrow());
  }

  private int shownToday(Kind kind) {
    return fx(() ->
        switch (kind) {
          case DAY, THREE_DAYS, WEEK ->
              calendar().grid().modelProperty().get().days().stream()
                  .filter(day -> day.date().equals(TODAY))
                  .mapToInt(day -> day.allDay().size() + day.timed().size())
                  .sum();
          case MONTH ->
              calendar().month().modelProperty().get().days().stream()
                  .filter(day -> day.date().equals(TODAY))
                  .mapToInt(day -> day.items().size())
                  .sum();
          case YEAR -> calendar().year().modelProperty().get().count(TODAY);
          case LIST ->
              calendar().timeline().modelProperty().get().days().stream()
                  .filter(day -> day.date().equals(TODAY))
                  .mapToInt(day -> day.items().size())
                  .sum();
        });
  }

  /** One mark in the menu for all the views, off at first, and the same in the next window. */
  @ParameterizedTest
  @EnumSource
  void theClosedEntriesAreShownOnDemand(Kind kind) {
    open(CLOSED, "");
    assertTrue(fx(() -> closedInMenu().isDisable()));
    run(command(kind));
    HeadlessFx.waitUntil(
        "calendar", () -> calendar().statusProperty().get() == CalendarPage.Status.READY);
    assertEquals(0, shownToday(kind));
    assertFalse(fx(() -> closedInMenu().isDisable()));
    assertFalse(fx(() -> closedInMenu().isSelected()));

    HeadlessFx.run(() -> closedInMenu().fire());
    HeadlessFx.waitUntil("closed", () -> shownToday(kind) == 1);
    assertTrue(fx(() -> closedInMenu().isSelected()));
    restart();
    HeadlessFx.waitUntil("closed", () -> shownToday(kind) == 1);
    assertTrue(fx(() -> closedInMenu().isSelected()));

    // The palette and the shortcut run the command without the item.
    run(CommandId.TOGGLE_CLOSED_ENTRIES);
    HeadlessFx.waitUntil("not closed", () -> shownToday(kind) == 0);
    assertFalse(fx(() -> closedInMenu().isSelected()));
    restart();
    HeadlessFx.waitUntil(
        "calendar", () -> calendar().statusProperty().get() == CalendarPage.Status.READY);
    assertEquals(0, shownToday(kind));
  }

  /** The day on which something was closed is a record, which nobody drags elsewhere. */
  @Test
  void aClosedEntryIsNotMoved() {
    open(CLOSED, "");
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 9, February 2024");
    run(CommandId.TOGGLE_CLOSED_ENTRIES);
    HeadlessFx.waitUntil("closed", () -> shownToday(Kind.WEEK) == 1);
    HeadlessFx.drag(chip("Walk"), dayWidth(), 0);
    HeadlessFx.waitUntil("notice", () -> !notice().isEmpty());
    assertTrue(notice().startsWith("Closed on"), notice());
    assertFalse(isMoving(calendar().grid()));
    assertEquals(CLOSED, files.read(file));
    assertEquals(List.of(), banners());
  }

  // --- A new entry -----------------------------------------------------------

  /** Returns the place in the scene of a time of a day of the grid. */
  private Point2D place(int day, double hour) {
    return fx(() -> {
      TimeGridView grid = calendar().grid();
      List<Node> lines =
          grid.lookupAll(".hour-line").stream()
              .sorted(Comparator.comparing(Node::getLayoutY))
              .toList();
      double top = lines.getFirst().localToScene(0, 0).getY();
      double height = lines.get(2).getLayoutY() - lines.get(1).getLayoutY();
      Node heading =
          grid.lookupAll(".day-heading").stream()
              .filter(Node::isVisible)
              .sorted(Comparator.comparing(Node::getLayoutX))
              .skip(day)
              .findFirst()
              .orElseThrow();
      return new Point2D(
          heading.localToScene(heading.getLayoutBounds()).getCenterX(), top + hour * height);
    });
  }

  /** As in {@link HeadlessFx#drag}: the robot reports no button down while dragging. */
  private void mouse(
      EventType<MouseEvent> type, Node target, Point2D at, int clicks, boolean still) {
    on(() -> {
      Point2D screen = scene.getRoot().localToScreen(at);
      Event.fireEvent(
          target,
          new MouseEvent(
              type,
              at.getX(),
              at.getY(),
              screen.getX(),
              screen.getY(),
              MouseButton.PRIMARY,
              clicks,
              false,
              false,
              false,
              false,
              type != MouseEvent.MOUSE_RELEASED,
              false,
              false,
              true,
              false,
              still,
              new PickResult(target, at.getX(), at.getY())));
    });
  }

  private void draw(Point2D from, Point2D to) {
    mouse(MouseEvent.MOUSE_PRESSED, calendar().grid(), from, 1, true);
    mouse(MouseEvent.MOUSE_DRAGGED, calendar().grid(), from.midpoint(to), 1, false);
    mouse(MouseEvent.MOUSE_DRAGGED, calendar().grid(), to, 1, false);
  }

  private void drop(Point2D at) {
    mouse(MouseEvent.MOUSE_RELEASED, calendar().grid(), at, 1, false);
  }

  /** The time of the range that is drawn, empty if there is none. */
  private String drawing() {
    return fx(() -> {
      Labeled range = (Labeled) calendar().grid().lookup(".drawn-range");
      // In a narrow day, the end is under the start.
      return range.isVisible() ? range.getText().replace("\n", "–") : "";
    });
  }

  private CaptureSheet awaitSheet() {
    HeadlessFx.waitUntil("sheet", () -> window.sheets().openProperty().get());
    HeadlessFx.awaitLayout(scene);
    return fx(() -> workbench.captures().sheet());
  }

  private boolean hasSheet() {
    return fx(() -> window.sheets().openProperty().get());
  }

  private String scheduled(CaptureSheet sheet) {
    return fx(() -> {
      TextField field = sheet.date(PlanningKeyword.SCHEDULED);
      return isInSight(field) ? field.getText() : "";
    });
  }

  /** Types a title, waits for the lines that the entry adds, and has it written. */
  private String write(CaptureSheet sheet, String title) {
    String before = files.read(file);
    on(() -> sheet.title().setText(title));
    HeadlessFx.waitUntil(
        "lines",
        () -> sheet.lines().lines().stream().anyMatch(line -> line.text().contains(title)));
    List<LineDiff.Line> shown = fx(() -> sheet.lines().lines());
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    HeadlessFx.waitUntil("closed", () -> !window.sheets().openProperty().get());
    String after = files.read(file);

    // What the sheet has shown is what the file has more, and the rest is as it was.
    List<String> lines = new ArrayList<>(List.of(after.split("(?<=\n)")));
    List<LineDiff.Line> added =
        shown.stream().filter(line -> line.kind() == LineDiff.Kind.ADDED).toList();
    assertTrue(shown.stream().noneMatch(line -> line.kind() == LineDiff.Kind.REMOVED));
    for (LineDiff.Line line : added.reversed()) {
      assertEquals(line.text(), lines.remove(line.number()));
    }
    assertEquals(before, String.join("", lines));
    return added.stream().map(LineDiff.Line::text).collect(Collectors.joining());
  }

  @ParameterizedTest
  @CsvSource({"9, 10.5", "10.4, 9"})
  void aRangeDrawnInTheWeekIsThatOfTheNewEntry(double from, double to) {
    openWeek("* Walk\n<2024-02-29 Thu 10:00-12:00>\n", "");
    draw(place(4, from + 0.05), place(4, to));
    assertEquals("9:00–10:30", drawing());
    // Both are where they are among the hours: a banner may move the whole grid.
    Bounds drawn = fx(() -> calendar().grid().lookup(".drawn-range").getBoundsInParent());
    if (from < to) {
      Snapshots.save("window-drawing-en", scene);
    }
    drop(place(4, to));
    assertEquals("", drawing());

    CaptureSheet sheet = awaitSheet();
    assertEquals("2024-03-01 09:00-10:30", scheduled(sheet));
    assertEquals("", fx(() -> sheet.title().getText()));
    String added = write(sheet, "Beans");
    assertTrue(added.contains("* Beans\nSCHEDULED: <2024-03-01 Fri 09:00-10:30>\n"), added);

    HeadlessFx.waitUntil("entry", () -> hasInWeek("Beans"));
    Node entry = chip("Beans");
    Bounds chip = fx(entry::getBoundsInParent);
    assertEquals(drawn.getMinX(), chip.getMinX(), 1);
    assertEquals(drawn.getMinY(), chip.getMinY(), 1);
    assertEquals(drawn.getMaxY(), chip.getMaxY(), 1);
    assertEquals("Week 9, February 2024", title());

    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> !files.read(file).contains("Beans"));
  }

  private boolean hasInWeek(String title) {
    return calendar().grid().modelProperty().get().rows().items().stream()
        .anyMatch(row -> row instanceof EntryRow entry && entry.plainTitle().equals(title));
  }

  @Test
  void escapeWhileDrawingMakesNothing() {
    String text = "* Walk\n<2024-02-29 Thu 10:00-12:00>\n";
    openWeek(text, "");
    draw(place(1, 9), place(1, 11));
    assertEquals("9:00–11:00", drawing());
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(scene);
    assertEquals("", drawing());
    mouse(MouseEvent.MOUSE_DRAGGED, calendar().grid(), place(1, 12), 1, false);
    assertEquals("", drawing());
    drop(place(1, 12));
    assertFalse(hasSheet());

    // A click alone goes to the day.
    mouse(MouseEvent.MOUSE_PRESSED, calendar().grid(), place(2, 9), 1, true);
    drop(place(2, 9));
    mouse(MouseEvent.MOUSE_CLICKED, calendar().grid(), place(2, 9), 1, true);
    assertFalse(hasSheet());
    assertEquals("28", current());
    assertEquals(text, files.read(file));
  }

  @Test
  void aRangeIsDrawnBeyondTheHoursInSightAndUpToMidnight() {
    openWeek("* Walk\n<2024-02-29 Thu 10:00-12:00>\n", "");
    ScrollBar bar = fx(() -> (ScrollBar) calendar().grid().lookup(".scroll-bar"));
    Point2D from = place(3, 15);
    Point2D below = new Point2D(from.getX(), 790);
    draw(from, below);
    HeadlessFx.waitUntil("end of the day", () -> bar.getValue() >= bar.getMax());
    HeadlessFx.waitUntil("range", () -> drawing().equals("15:00–24:00"));
    // The files change meanwhile: the range is still held.
    files.edit(file, "Walk", "Swim");
    files.refresh(session, file);
    HeadlessFx.waitUntil("entry", () -> hasInWeek("Swim"));
    HeadlessFx.awaitLayout(scene);
    assertEquals("15:00–24:00", drawing());
    drop(below);

    CaptureSheet sheet = awaitSheet();
    assertEquals("2024-02-29 15:00-24:00", scheduled(sheet));
    assertTrue(write(sheet, "Party").contains("SCHEDULED: <2024-02-29 Thu 15:00-24:00>\n"));
  }

  // --- A new entry with the keyboard -----------------------------------------

  private void shift(KeyCode... keys) {
    on(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.SHIFT);
      Stream.of(keys).forEach(robot::keyType);
      robot.keyRelease(KeyCode.SHIFT);
    });
  }

  private void keys(KeyCode... keys) {
    HeadlessFx.type(keys);
    HeadlessFx.awaitLayout(scene);
  }

  /** What a screen reader finds where the user is in the grid. */
  private String said() {
    return fx(() ->
        calendar().grid().queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM)
                instanceof Node node
            ? String.valueOf(node.getAccessibleText())
            : "");
  }

  @Test
  void aRangeIsDrawnWithTheKeyboard() {
    openWeek("* Walk\n<2024-02-29 Thu 10:00-12:00>\n", "");
    assertTrue(isFocused(calendar().grid()));
    // It is 14:05, and the user is on the day alone.
    shift(KeyCode.DOWN, KeyCode.DOWN);
    assertEquals("14:00–14:30", drawing());
    assertEquals(
        "Thursday 29 February 2024, 14:00–14:30. Enter makes a new entry, Escape gives up.",
        said());
    assertEquals(said(), notice());
    // Over the edge that stays, and there is always a range.
    shift(KeyCode.UP, KeyCode.UP, KeyCode.UP);
    assertEquals("13:30–14:00", drawing());
    shift(KeyCode.PAGE_DOWN);
    assertEquals("14:00–14:30", drawing());
    keys(KeyCode.UP, KeyCode.PAGE_UP);
    assertEquals("12:45–13:15", drawing());
    shift(KeyCode.PAGE_DOWN);
    keys(KeyCode.RIGHT);
    assertEquals("12:45–14:15", drawing());
    assertEquals("1", current());
    assertTrue(said().startsWith("Friday 1"), said());
    Snapshots.save("window-drawing-keys-en", scene);
    keys(KeyCode.ENTER);

    CaptureSheet sheet = awaitSheet();
    assertEquals("", drawing());
    assertEquals("", notice());
    assertEquals("2024-03-01 12:45-14:15", scheduled(sheet));
    assertTrue(write(sheet, "Beans").contains("SCHEDULED: <2024-03-01 Fri 12:45-14:15>\n"));
  }

  @Test
  void theKeyboardDrawsFromTheSelectedEntryAndWithinTheDay() {
    openWeek("* Walk\n<2024-02-29 Thu 10:05-12:00>\n", "");
    HeadlessFx.click(chip("Walk"));
    shift(KeyCode.DOWN);
    assertEquals("10:00–10:15", drawing());
    for (int i = 0; i < 20; i++) {
      shift(KeyCode.PAGE_DOWN);
    }
    assertEquals("10:00–24:00", drawing());
    keys(KeyCode.PAGE_DOWN, KeyCode.DOWN);
    assertEquals("10:00–24:00", drawing());
    ScrollBar bar = fx(() -> (ScrollBar) calendar().grid().lookup(".scroll-bar"));
    assertEquals(bar.getMax(), bar.getValue(), 1, "the end is in sight");
    for (int i = 0; i < 20; i++) {
      keys(KeyCode.PAGE_UP);
    }
    assertEquals("0:00–14:00", drawing());
    // From the start of a day, there is nothing before.
    keys(KeyCode.ESCAPE);
    assertEquals("", drawing());
  }

  /** Escape, another place for the keyboard and a click give up, and nothing is written. */
  @Test
  void aRangeOfTheKeyboardIsGivenUp() {
    String text = "* Walk\n<2024-02-29 Thu 10:00-12:00>\n";
    openWeek(text, "");
    shift(KeyCode.DOWN);
    // The pointer that passes, and the files that change, leave it alone.
    mouse(MouseEvent.MOUSE_MOVED, calendar().grid(), place(1, 9), 0, false);
    files.edit(file, "Walk", "Swim");
    files.refresh(session, file);
    HeadlessFx.waitUntil("entry", () -> hasInWeek("Swim"));
    HeadlessFx.awaitLayout(scene);
    assertEquals("14:00–14:15", drawing());
    assertTrue(notice().contains("14:00–14:15"), notice());
    keys(KeyCode.ESCAPE);
    assertEquals("", drawing());
    assertEquals("", notice());
    assertEquals("Today, Thursday 29 February 2024, 1 entry", said());
    keys(KeyCode.ENTER);
    assertFalse(hasSheet());

    shift(KeyCode.DOWN);
    keys(KeyCode.TAB);
    assertFalse(isFocused(calendar().grid()));
    assertEquals("", drawing());
    assertEquals("", notice());

    on(calendar().grid()::requestFocus);
    shift(KeyCode.DOWN);
    mouse(MouseEvent.MOUSE_PRESSED, calendar().grid(), place(2, 9), 1, true);
    drop(place(2, 9));
    assertEquals("", drawing());
    assertFalse(hasSheet());
    assertEquals(text.replace("Walk", "Swim"), files.read(file));
  }

  // --- The note of the day ----------------------------------------------------

  private String noteLine() {
    return fx(() ->
        !isInSight(workbench.calendarNote())
            ? ""
            : all(workbench.calendarNote())
                .filter(node -> node instanceof Labeled)
                .map(node -> ((Labeled) node).getText())
                .filter(text -> text != null && !text.isEmpty())
                .distinct()
                .collect(Collectors.joining(" | ")));
  }

  /** Its least height was that of a text that it does not have, and not in whole pixels. */
  @ParameterizedTest
  @ValueSource(doubles = {11, 13, 14, 14.5, 15.5, 16, 18.2, 20.8})
  void theLineOfTheNoteIsAsHighAsItsButtons(double size) {
    open("* Walk\n<2024-02-29 Thu 10:00-12:00>\n", "");
    run(CommandId.SHOW_WEEK);
    awaitNote("Note of Thursday 29 February 2024 | None yet | Create");
    on(() -> workbench.calendarNote().setStyle("-fx-font-size: " + size + "px"));
    HeadlessFx.awaitLayout(scene);
    DayNotePane note = workbench.calendarNote();
    double buttons = fx(() -> Math.max(note.add().prefHeight(-1), note.open().prefHeight(-1)));
    assertEquals(
        buttons + fx(() -> note.getInsets().getTop() + note.getInsets().getBottom()),
        fx(note::getHeight),
        this::noteHeights);
    double height = fx(note::getHeight);
    HeadlessFx.run(() -> window.stage().setHeight(500));
    HeadlessFx.waitUntil("shorter", () -> scene.getHeight() <= 500);
    HeadlessFx.awaitLayout(scene);
    assertEquals(height, fx(note::getHeight), "it does not give way in a short window");
  }

  /**
   * The text that an icon button does not show has a height that JavaFX rounds or not from one time
   * to the next: the header moved all that is under it by a pixel.
   */
  @ParameterizedTest
  @ValueSource(doubles = {11, 13, 14, 14.5, 16, 18.2, 20.8})
  void anIconButtonIsAsHighAsItsIcon(double size) {
    open("* Walk\n<2024-02-29 Thu 10:00-12:00>\n", "");
    on(() -> scene.getRoot().setStyle("-fx-font-size: " + size + "px"));
    HeadlessFx.awaitLayout(scene);
    for (String part : List.of(".window-header", ".month-header")) {
      List<Button> buttons =
          fx(() ->
              all(scene.lookup(part))
                  .filter(node -> node.getStyleClass().contains("icon-button"))
                  .map(Button.class::cast)
                  .toList());
      assertFalse(buttons.isEmpty(), part);
      for (Button button : buttons) {
        Region icon = (Region) button.getGraphic();
        double height =
            fx(() ->
                icon.prefHeight(-1) + button.getInsets().getTop() + button.getInsets().getBottom());
        assertEquals(height, fx(() -> button.minHeight(-1)), part);
        assertEquals(height, fx(() -> button.prefHeight(-1)), part);
      }
    }
  }

  /** The heights that the parts of the line want, at least and at best: they make its own. */
  private String noteHeights() {
    return fx(() ->
        all(workbench.calendarNote())
            .filter(node -> node instanceof Region && node.isManaged())
            .map(node -> (Region) node)
            .map(node ->
                String.join(".", node.getStyleClass())
                    + " "
                    + node.minHeight(-1)
                    + "/"
                    + node.prefHeight(-1)
                    + (node instanceof Labeled label ? " of " + label.getFont().getSize() : ""))
            .collect(Collectors.joining(", ")));
  }

  /** The heights of what leaves the rest of the window to the calendar and its note. */
  private String heightsAround() {
    return fx(() ->
        Stream.of(".menu-bar", ".window-header", ".day-note", ".status-bar")
            .flatMap(part -> scene.getRoot().lookupAll(part).stream())
            .map(Region.class::cast)
            .filter(Node::isManaged)
            .map(node -> " " + String.join(".", node.getStyleClass()) + " " + node.getHeight())
            .collect(Collectors.joining()));
  }

  private void awaitNote(String line) {
    HeadlessFx.waitUntil(line, () -> noteLine().equals(line));
    HeadlessFx.awaitLayout(scene);
  }

  /** {@code notes.daily.preview_lines}, also when it changes now. */
  @Test
  void theNoteHasAsManyLinesAsThePreferencesSay() {
    files.write("journal/2024-02-29.org", "#+title: x\n1\n\n2\n3\n4\n5\n6\n");
    open("* Walk\n<2024-02-29 Thu 10:00-12:00>\n", "");
    run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 9, February 2024");
    awaitNote("Note of Thursday 29 February 2024 | 1 2 3 4 | Open");
    settings("notes.daily.preview_lines = 1");
    session.refresh();
    awaitNote("Note of Thursday 29 February 2024 | 1 | Open");
    settings("notes.daily.preview_lines = 5");
    session.refresh();
    awaitNote("Note of Thursday 29 February 2024 | 1 2 3 4 5 | Open");
  }

  @ParameterizedTest
  @EnumSource(
      value = Kind.class,
      names = {"DAY", "THREE_DAYS", "WEEK", "MONTH"})
  void theCalendarHasTheNoteOfTheDay(Kind kind) {
    files.write("journal/2024-02-29.org", "#+title: x\nSaw a heron.\nRain.\nWind.\n");
    open("* Walk\n<2024-02-29 Thu 10:00-12:00>\n", "");
    run(command(kind));
    HeadlessFx.waitUntil(
        "calendar", () -> calendar().statusProperty().get() == CalendarPage.Status.READY);
    awaitNote("Note of Thursday 29 February 2024 | Saw a heron. Rain. Wind. | Open");
    Button button = workbench.calendarNote().open();
    assertEquals("Open the note of Thursday 29 February 2024", fx(button::getAccessibleText));
    assertEquals(
        "Add to the note of Thursday 29 February 2024",
        fx(() -> workbench.calendarNote().add().getAccessibleText()));
    Bounds before = fx(() -> calendar().node().getBoundsInParent());
    String parts = noteHeights();
    String around = heightsAround();
    Snapshots.save("window-note-" + kind.word() + "-en", scene);

    // The day after, which is in another period or in this one.
    keys(KeyCode.RIGHT);
    if (kind == Kind.DAY || kind == Kind.THREE_DAYS) {
      run(CommandId.GO_FORWARD);
    }
    LocalDate day = kind == Kind.THREE_DAYS ? calendar().date() : TODAY.plusDays(1);
    HeadlessFx.waitUntil("day", () -> calendar().date().equals(day));
    HeadlessFx.waitUntil("none", () -> noteLine().endsWith(" | None yet | Create"));
    assertEquals(
        before,
        fx(() -> calendar().node().getBoundsInParent()),
        () -> {
          String now = noteHeights();
          HeadlessFx.awaitLayout(scene);
          return "nothing moves\n  before: "
              + parts
              + "\n  now: "
              + now
              + "\n  after a layout: "
              + noteHeights()
              + ", "
              + fx(() -> calendar().node().getBoundsInParent())
              + around
              + ", then"
              + heightsAround()
              + "\n ";
        });

    String shown = title();
    // The keyboard goes there, and comes back to the calendar as it was left.
    on(button::requestFocus);
    HeadlessFx.type(KeyCode.SPACE);
    Path note = files.root().resolve("journal/" + day + ".org");
    HeadlessFx.waitUntil("made", () -> FileLook.isThere(note));
    HeadlessFx.waitUntil(
        "edited",
        () -> workbench.notes().editor().passage().filter(p -> p.path().equals(note)).isPresent());
    assertEquals("", noteLine());
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> !isEditing());
    HeadlessFx.waitUntil("back", () -> noteLine().endsWith("Open"));
    awaitCalendar(shown);
    Node view = kind == Kind.MONTH ? calendar().month() : calendar().grid();
    HeadlessFx.waitUntil("keyboard", () -> isFocused(view));
    assertEquals(day, calendar().date());
    assertEquals(kind, calendar().kind());
  }

  @Test
  void theNoteOfTheCalendarIsInPlainWords() {
    files.write(
        "journal/2024-02-29.org",
        """
        #+title: x
        More *news* of [[file:../notes/garden.org][the garden]] and [[Pond]].

        * TODO Morning
        SCHEDULED: <2024-02-29 Thu>
        - [ ] Ask who lends a /small/ digger
        """);
    openWeek("* Walk\n<2024-02-29 Thu>\n", "");
    awaitNote(
        "Note of Thursday 29 February 2024"
            + " | More news of the garden and Pond. Morning Ask who lends a small digger | Open");
  }

  @Test
  void theNoteOfTheCalendarAsksForItsFolder() {
    openWeek("* Walk\n<2024-02-29 Thu>\n", "");
    HeadlessFx.waitUntil("none", () -> noteLine().endsWith("Create"));
    Path folder = files.root().resolve("journal");
    for (String answer : List.of("notes.folder.no", "notes.folder.yes")) {
      on(workbench.calendarNote().open()::fire);
      HeadlessFx.waitUntil("question", () -> window.sheets().openProperty().get());
      assertFalse(Files.exists(folder));
      String text = Messages.load(Language.ENGLISH).text(answer);
      on(() ->
          all(scene.getRoot())
              .filter(node -> node instanceof Button button && text.equals(button.getText()))
              .map(Button.class::cast)
              .findFirst()
              .orElseThrow()
              .fire());
      HeadlessFx.waitUntil("closed", () -> !window.sheets().openProperty().get());
    }
    HeadlessFx.waitUntil("made", () -> FileLook.isThere(folder.resolve("2024-02-29.org")));
  }

  @Test
  void aDryRunMakesNoNoteFromTheCalendar() {
    openWeek("* Walk\n<2024-02-29 Thu>\n", "[safety]\ndry_run = true\n");
    HeadlessFx.waitUntil("none", () -> noteLine().endsWith("Create"));
    int before = banners().size();
    on(workbench.calendarNote().open()::fire);
    HeadlessFx.waitUntil("told", () -> banners().size() > before);
    assertFalse(hasSheet());
    assertFalse(Files.exists(files.root().resolve("journal")));
  }

  @Test
  void withoutDailyNotesOrInAYearTheCalendarHasNoLine() {
    openWeek("* Walk\n<2024-02-29 Thu>\n", "[notes.daily]\nmode = \"off\"\n");
    assertEquals("", noteLine());
    settings("");
    session.refresh();
    HeadlessFx.waitUntil("line", () -> !noteLine().isEmpty());
    run(CommandId.SHOW_YEAR);
    awaitCalendar("2024");
    assertEquals("", noteLine());
    run(CommandId.SHOW_LIST);
    HeadlessFx.waitUntil("line", () -> !noteLine().isEmpty());
  }

  // --- The notes of the periods -----------------------------------------------

  private static final String PERIODS =
      "[notes.weekly]\nmode = \"file\"\n[notes.monthly]\nmode = \"file\"\n"
          + "[notes.yearly]\nmode = \"file\"\n";

  private List<String> links() {
    return fx(() ->
        workbench.calendarNote().links().stream()
            .filter(link -> isInSight(link))
            .map(Labeled::getText)
            .toList());
  }

  private void awaitLinks(String... titles) {
    HeadlessFx.waitUntil("links", () -> links().equals(List.of(titles)));
    HeadlessFx.awaitLayout(scene);
  }

  private void answer(String key) {
    HeadlessFx.waitUntil("question", () -> window.sheets().openProperty().get());
    String text = Messages.load(Language.ENGLISH).text(key);
    on(() ->
        all(scene.getRoot())
            .filter(node -> node instanceof Button button && text.equals(button.getText()))
            .map(Button.class::cast)
            .findFirst()
            .orElseThrow()
            .fire());
    HeadlessFx.waitUntil("closed", () -> !window.sheets().openProperty().get());
  }

  private Node view(Kind kind) {
    return switch (kind) {
      case DAY, THREE_DAYS, WEEK -> calendar().grid();
      case MONTH -> calendar().month();
      case YEAR -> calendar().year();
      case LIST -> calendar().timeline();
    };
  }

  @ParameterizedTest
  @CsvSource({
    "DAY, Week 9, 2024-W09",
    "THREE_DAYS, Week 9, 2024-W09",
    "WEEK, Week 9, 2024-W09",
    "LIST, Week 9, 2024-W09",
    "MONTH, February, 2024-02",
    "YEAR, 2024, 2024",
  })
  void aViewHasTheNoteOfItsPeriod(Kind kind, String title, String name) {
    open("* Walk\n<2024-02-29 Thu 10:00-12:00>\n", PERIODS);
    run(command(kind));
    HeadlessFx.waitUntil(
        "calendar", () -> calendar().statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.waitUntil("link", () -> links().contains(title));
    HeadlessFx.awaitLayout(scene);
    assertEquals(kind == Kind.DAY ? title : String.join(",", links()), links().getFirst());
    assertEquals(kind != Kind.YEAR, noteLine().startsWith("Note of Thursday 29 February 2024"));
    Snapshots.save("window-periods-" + kind.word() + "-en", scene);
    String shown = title();
    Bounds before = fx(() -> calendar().node().getBoundsInParent());

    Node link = fx(() -> workbench.calendarNote().links().getFirst());
    assertEquals("Create the note: " + title, fx(link::getAccessibleText));
    on(view(kind)::requestFocus);
    for (int i = 0; i < 6 && !isFocused(link); i++) {
      shift(KeyCode.TAB);
    }
    assertTrue(isFocused(link), "the Tab key reaches it");
    HeadlessFx.type(KeyCode.SPACE);
    Path note = files.root().resolve("journal/" + name + ".org");
    HeadlessFx.waitUntil("question", () -> window.sheets().openProperty().get());
    assertFalse(Files.exists(note.getParent()), "not before the answer");
    answer("notes.folder.yes");
    HeadlessFx.waitUntil(
        "edited",
        () -> workbench.notes().editor().passage().filter(p -> p.path().equals(note)).isPresent());

    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> !isEditing());
    awaitCalendar(shown);
    HeadlessFx.waitUntil("keyboard", () -> isFocused(view(kind)));
    assertEquals(kind, calendar().kind());
    assertEquals(TODAY, calendar().date());
    HeadlessFx.waitUntil(
        "exists",
        () ->
            ("Open the note: " + title)
                .equals(workbench.calendarNote().links().getFirst().getAccessibleText()));
    assertEquals(before, fx(() -> calendar().node().getBoundsInParent()), "nothing moves");
  }

  /** The day has all three where there is room, and the week in any case. */
  @Test
  void aDayHasTheNotesThatHaveRoom() {
    files.write(
        "journal/2024-02-29.org", "Saw a heron over the pond, and then two more of them.\n");
    open("* Walk\n<2024-02-29 Thu>\n", PERIODS);
    run(CommandId.SHOW_DAY);
    HeadlessFx.waitUntil("text", () -> noteLine().contains("heron"));
    HeadlessFx.run(() -> window.stage().setWidth(1400));
    awaitLinks("Week 9", "February", "2024");
    Bounds wide = fx(() -> calendar().node().getBoundsInParent());
    // At which width depends on the font of the system.
    for (int width = 1380; links().size() == 3; width -= 20) {
      int narrower = width;
      HeadlessFx.run(() -> window.stage().setWidth(narrower));
      HeadlessFx.waitUntil("width", () -> scene.getWidth() == narrower);
      HeadlessFx.awaitLayout(scene);
    }
    assertEquals(List.of("Week 9"), links());
    assertTrue(noteLine().contains("heron"), noteLine());
    assertEquals(wide.getMinY(), fx(() -> calendar().node().getBoundsInParent()).getMinY());
    HeadlessFx.run(() -> window.stage().setWidth(1400));
    awaitLinks("Week 9", "February", "2024");
  }

  /** The user may be on a day of the next month, which the month shows too. */
  @Test
  void theMonthHasItsOwnNoteWhateverTheDay() {
    open("* Walk\n<2024-02-29 Thu>\n", PERIODS);
    run(CommandId.SHOW_MONTH);
    awaitCalendar("February 2024");
    awaitLinks("February");
    on(() -> calendar().month().goTo(TODAY.plusDays(1)));
    HeadlessFx.waitUntil("day", () -> calendar().date().equals(TODAY.plusDays(1)));
    awaitNote("Note of Friday 1 March 2024 | None yet | February | Create");
    assertEquals("February 2024", title());
    run(CommandId.GO_FORWARD);
    awaitLinks("March");
  }

  /** The last days of 2024 are in the first ISO week of 2025. */
  @Test
  void theWeekAtTheTurnOfTheYearIsThatOfTheOtherYear() {
    files.today = LocalDate.of(2024, 12, 30);
    files.write("journal/x.org", "x\n");
    open("* Walk\n<2024-12-30 Mon>\n", PERIODS);
    run(CommandId.SHOW_YEAR);
    awaitLinks("2024");
    run(CommandId.SHOW_MONTH);
    awaitLinks("December");
    run(CommandId.SHOW_WEEK);
    awaitLinks("Week 1");
    on(() -> workbench.calendarNote().links().getFirst().fire());
    HeadlessFx.waitUntil(
        "made", () -> FileLook.isThere(files.root().resolve("journal/2025-W01.org")));
  }

  @Test
  void aPeriodThatIsOffHasNoLinkAndADryRunMakesNoNote() {
    openWeek(
        "* Walk\n<2024-02-29 Thu>\n",
        "[safety]\ndry_run = true\n[notes.monthly]\nmode = \"file\"\n");
    HeadlessFx.waitUntil("day", () -> noteLine().endsWith("Create"));
    assertEquals(List.of(), links());
    run(CommandId.SHOW_YEAR);
    awaitCalendar("2024");
    assertEquals("", noteLine());
    run(CommandId.SHOW_MONTH);
    awaitLinks("February");
    int before = banners().size();
    on(() -> workbench.calendarNote().links().getFirst().fire());
    HeadlessFx.waitUntil("told", () -> banners().size() > before);
    assertFalse(hasSheet());
    assertFalse(Files.exists(files.root().resolve("journal")));
  }

  /** With a larger text the line still has the name of the day, the week and the buttons. */
  @ParameterizedTest
  @EnumSource
  void theLineHasItsRoomWithALargerText(Language language) {
    files.write(
        "journal/2024-02-29.org", "Saw a heron over the pond, and then two more of them.\n");
    file = files.write("a.org", "* Walk\n<2024-02-29 Thu>\n");
    settings("[ui]\nfont_scale = 1.3\n" + PERIODS);
    show(language, WindowState.DEFAULT);
    awaitReady();
    // Where there is no room, which depends on the font, the week gives way to the day.
    HeadlessFx.run(() -> window.stage().setWidth(1300));
    HeadlessFx.awaitLayout(scene);
    String week = language == Language.FRENCH ? "Semaine 9" : "Week 9";
    for (Kind kind : List.of(Kind.DAY, Kind.WEEK, Kind.YEAR)) {
      run(command(kind));
      String first = kind == Kind.YEAR ? "2024" : week;
      HeadlessFx.waitUntil("links", () -> links().stream().findFirst().equals(Optional.of(first)));
      HeadlessFx.waitUntil(
          "text", () -> kind == Kind.YEAR || workbench.calendarNote().text().contains("heron"));
      HeadlessFx.awaitLayout(scene);
      Snapshots.save(
          "window-periods-large-" + kind.word() + "-" + (language == Language.FRENCH ? "fr" : "en"),
          scene);
      for (Node node : fx(() -> all(workbench.calendarNote()).toList())) {
        if (node instanceof Labeled label
            && isInSight(label)
            && !label.getStyleClass().contains("day-note-text")) {
          assertTrue(fx(() -> label.getWidth() >= label.prefWidth(-1)), label.getText());
        }
      }
    }
  }

  // --- The dots of the month --------------------------------------------------

  private String dots() {
    return fx(() ->
        scene.getRoot().lookupAll(".month-day").stream()
            .filter(day -> !has(day, "outside") && day.lookup(".day-dot").isVisible())
            .map(Node::getAccessibleText)
            .collect(Collectors.joining("; ")));
  }

  @Test
  void theDotsFollowWhatTheCalendarShows() {
    files.write("b.org", "#+CATEGORY: House\n* Sweep\n<2024-02-28 Wed>\n");
    openWeek(
        "#+CATEGORY: Garden\n* Walk\n<2024-02-29 Thu>\n* DONE Dig\nCLOSED: [2024-02-27 Tue 10:00]\n",
        "");
    String sweep = "Wednesday 28 February 2024, has entries";
    HeadlessFx.waitUntil(
        "all", () -> dots().equals(sweep + "; Thursday 29 February 2024, has entries"));
    run(CommandId.TOGGLE_CLOSED_ENTRIES);
    String closed = ", closed ones included";
    HeadlessFx.waitUntil(
        "closed",
        () ->
            dots()
                .equals(
                    "Tuesday 27 February 2024, has entries"
                        + closed
                        + "; "
                        + sweep
                        + closed
                        + "; Thursday 29 February 2024, has entries"
                        + closed));
    SidebarLines.click(scene, "House");
    HeadlessFx.waitUntil("House", () -> dots().equals(sweep + " that the filter shows" + closed));
    run(CommandId.TOGGLE_CLOSED_ENTRIES);
    HeadlessFx.waitUntil("open", () -> dots().equals(sweep + " that the filter shows"));
    // The files change: the filter stays.
    files.write("b.org", "#+CATEGORY: House\n* Sweep\n<2024-02-26 Mon>\n");
    files.refresh(session, files.root().resolve("b.org"));
    HeadlessFx.waitUntil(
        "moved", () -> dots().equals("Monday 26 February 2024, has entries that the filter shows"));
  }

  // --- The title ----------------------------------------------------------------

  /** At 130 % the choice of the view goes before the title is cut. */
  @ParameterizedTest
  @EnumSource
  void theTitleOfAWeekHasItsRoomWithALargerText(Language language) {
    file = files.write("a.org", "* Walk\n<2024-02-29 Thu>\n");
    settings("[ui]\nfont_scale = 1.3\n");
    show(language, WindowState.DEFAULT);
    awaitReady();
    run(CommandId.SHOW_WEEK);
    boolean french = language == Language.FRENCH;
    awaitCalendar(french ? "Semaine 9, février 2024" : "Week 9, February 2024");
    HeadlessFx.waitUntil("note", () -> noteLine().endsWith(french ? "Créer" : "Create"));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("window-week-large-" + (french ? "fr" : "en"), scene);
    Labeled title = fx(() -> (Labeled) scene.lookup(".view-title"));
    assertTrue(fx(() -> title.getWidth() >= title.prefWidth(-1)), "the whole title");
    assertFalse(fx(() -> scene.lookup(".view-switcher").isVisible()));
  }

  @Test
  void aDoubleClickInTheWeekGivesTheTimeOrTheDay() {
    openWeek("* Walk\n<2024-02-29 Thu 10:00-12:00>\n", "");
    mouse(MouseEvent.MOUSE_CLICKED, calendar().grid(), place(4, 9.4), 2, true);
    CaptureSheet sheet = awaitSheet();
    assertEquals("2024-03-01 09:15", scheduled(sheet));
    on(() -> sheet.title().setText("Kept"));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> !window.sheets().openProperty().get());

    // What was typed is there again, at the date that is asked for now.
    Node heading =
        fx(() ->
            calendar().grid().lookupAll(".day-heading").stream()
                .filter(Node::isVisible)
                .min(Comparator.comparing(Node::getLayoutX))
                .orElseThrow());
    Bounds bounds = fx(() -> heading.localToScene(heading.getLayoutBounds()));
    mouse(
        MouseEvent.MOUSE_CLICKED,
        calendar().grid(),
        new Point2D(bounds.getCenterX(), bounds.getCenterY()),
        2,
        true);
    assertSame(sheet, awaitSheet());
    assertEquals("2024-02-26", scheduled(sheet));
    assertEquals("Kept", fx(() -> sheet.title().getText()));
  }

  @Test
  void aDoubleClickOnADayOfTheMonthMakesAnEntryOfThatDay() {
    open("* Walk\n<2024-02-29 Thu 10:00-12:00>\n", "");
    run(CommandId.SHOW_MONTH);
    awaitCalendar("February 2024");
    Node cell =
        fx(() ->
            all(calendar().month())
                .filter(node -> node.getClass().getSimpleName().equals("MonthCell"))
                .skip(15)
                .findFirst()
                .orElseThrow());
    Bounds bounds = fx(() -> cell.localToScene(cell.getLayoutBounds()));
    Point2D at = new Point2D(bounds.getCenterX(), bounds.getMaxY() - 5);
    mouse(MouseEvent.MOUSE_PRESSED, cell, at, 1, true);
    mouse(MouseEvent.MOUSE_CLICKED, cell, at, 1, true);
    assertFalse(hasSheet());
    mouse(MouseEvent.MOUSE_CLICKED, cell, at, 2, true);

    CaptureSheet sheet = awaitSheet();
    assertEquals("2024-02-13", scheduled(sheet));
    assertTrue(write(sheet, "Beans").contains("* Beans\nSCHEDULED: <2024-02-13 Tue>\n"));
    HeadlessFx.waitUntil(
        "entry",
        () ->
            calendar().month().modelProperty().get().days().get(15).items().stream()
                .anyMatch(item -> item.row().plainTitle().equals("Beans")));
    assertEquals("13", current());
  }

  /** The date of the calendar holds whatever a template says of dates; the user may change it. */
  @Test
  void theDateOfTheCalendarGoesWithEveryTemplate() {
    openWeek(
        "* Walk\n<2024-02-29 Thu 10:00-12:00>\n",
        """
        [[capture.template]]
        name = "Now"
        key = "n"
        target = { file = "a.org", outline = ["Walk"] }
        keyword = "TODO"
        scheduled = "today"
        """);
    draw(place(0, 9), place(0, 10));
    drop(place(0, 10));
    CaptureSheet sheet = awaitSheet();
    on(() -> sheet.templates().requestFocus());
    HeadlessFx.type(KeyCode.N);
    HeadlessFx.awaitLayout(scene);
    assertEquals("2024-02-26 09:00-10:00", scheduled(sheet));
    String added = write(sheet, "Beans");
    assertTrue(added.contains("** TODO Beans\nSCHEDULED: <2024-02-26 Mon 09:00-10:00>\n"), added);

    // The next capture that is not from the calendar has none of it.
    run(CommandId.CAPTURE);
    assertEquals("", scheduled(awaitSheet()));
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
    run(CommandId.SHOW_LAST_LIST);
    HeadlessFx.waitUntil("list", () -> title().equals("Today"));
    restart();
    HeadlessFx.waitUntil("list", () -> title().equals("Today"));
    HeadlessFx.waitUntil(
        "rows",
        () -> workbench.list().list().statusProperty().get() == AgendaListView.Status.READY);
    assertEquals("", selectedHeaderButton());
  }

  @Test
  void withoutAnythingToRememberTheCalendarHasTheSpanOfThePreferences() {
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n", "agenda.default_span = \"month\"\n");
    HeadlessFx.waitUntil("calendar", () -> selectedHeaderButton().equals("Month"));
    assertEquals("29", current());

    // What was shown last goes before it.
    run(CommandId.SHOW_LAST_LIST);
    HeadlessFx.waitUntil("list", () -> title().equals("Today"));
    restart();
    HeadlessFx.waitUntil("list", () -> title().equals("Today"));
    assertEquals("", selectedHeaderButton());
  }

  @ParameterizedTest
  @CsvSource({
    "/demo/preferences.toml, ~/org, Week",
    "/second-sample/preferences.toml, ~/toolshed, Month",
  })
  void theSamplesStartWithTheirSpan(String resource, String folder, String button)
      throws IOException {
    files.write("a.org", "* Walk\n<2024-02-29 Thu 10:00-11:00>\n");
    files.preferences(
        Files.readString(Path.of("..", "fixtures" + resource))
            .replace("\"" + folder + "\"", TestWorkspace.quoted(files.root())));
    show(Language.ENGLISH, WindowState.DEFAULT);
    awaitReady();
    HeadlessFx.waitUntil("calendar", () -> selectedHeaderButton().equals(button));
  }

  @Test
  void withoutASpanInTheFileTheFirstViewIsShown() {
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n", "");
    HeadlessFx.waitUntil("list", () -> title().equals("Today"));
    assertEquals("", selectedHeaderButton());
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
            CommandId.SHOW_LIST,
            CommandId.TOGGLE_CLOSED_ENTRIES,
            CommandId.TOGGLE_ENTRIES_COLUMN,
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
        first.captured(),
        first.closedEntries(),
        first.systemEvents(),
        first.sidebarOrders(),
        first.entriesColumn(),
        first.tags());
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
        CLOSED: [2024-02-27 Tue 10:15] SCHEDULED: <2024-02-27 Tue 09:00-10:30>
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
    for (Kind kind : List.of(Kind.WEEK, Kind.MONTH, Kind.YEAR, Kind.LIST, Kind.DAY)) {
      run(command(kind));
      HeadlessFx.waitUntil(
          "calendar", () -> calendar().statusProperty().get() == CalendarPage.Status.READY);
      if (kind != Kind.YEAR) {
        HeadlessFx.click(kind == Kind.LIST ? line("Visit") : chip("Visit"));
      }
      HeadlessFx.awaitLayout(scene);
      Snapshots.save(
          "window-" + kind.word() + "-" + (language == Language.FRENCH ? "fr" : "en"), scene);
    }
    HeadlessFx.click(inMonth(27));
    run(CommandId.SHOW_LIST);
    run(CommandId.TOGGLE_CLOSED_ENTRIES);
    HeadlessFx.waitUntil(
        "closed", () -> listed().stream().filter("Turn the compost"::equals).count() == 2);
    awaitAnswers();
    Snapshots.save("window-list-closed-" + (language == Language.FRENCH ? "fr" : "en"), scene);
  }
}
