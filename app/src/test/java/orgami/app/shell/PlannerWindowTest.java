package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuBar;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.calendar.Period;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.SideColumn;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.note.OrgEditor;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.testing.Typeface;
import orgami.app.views.CalendarPage;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;

/** The window in the planner: what is to do beside the day (plan/M11.md, M11-T02). */
@ExtendWith(HeadlessFx.class)
class PlannerWindowTest {
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);
  private static final LocalDate OTHER = LocalDate.of(2024, 3, 14);

  /** A day that is being planned, in a month that has some more. */
  private static final String TASKS =
      """
      * TODO Water the plants
      SCHEDULED: <2024-02-29 Thu 08:00-08:30>
      * Team meeting
      <2024-02-29 Thu 09:00-10:00>
      * TODO Write the monthly report
      SCHEDULED: <2024-02-29 Thu 10:30-12:00>
      * Lunch with the neighbours
      <2024-02-29 Thu 12:30-13:30>
      * TODO Review the drawings
      SCHEDULED: <2024-02-29 Thu 15:00-16:00>
      * TODO Order the seeds
      * TODO Call the gardener about the hedge
      * TODO Paint the fence
      * TODO Repair the bicycle
      * TODO Choose a present for Anna
      * TODO Sort the photographs of the summer
      * TODO Read the manual of the boiler
      * TODO Prepare the workshop
      SCHEDULED: <2024-02-26 Mon 14:00-16:00>
      * Choir rehearsal
      <2024-02-27 Tue 18:00-19:30>
      * TODO Return the library books
      SCHEDULED: <2024-02-28 Wed>
      * Dentist
      <2024-03-01 Fri 11:00-11:45>
      * TODO Send the invitations
      SCHEDULED: <2024-03-05 Tue>
      * Visit of the museum
      <2024-02-10 Sat 14:00-17:00>
      * TODO Tidy the cellar
      SCHEDULED: <2024-02-20 Tue>
      """;

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Path file;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
    files.today = TODAY;
    file = files.write("house.org", TASKS);
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private static WindowState with(Optional<WindowState.Shown> shown, boolean column) {
    WindowState normal = WindowState.DEFAULT;
    return new WindowState(
        normal.width(),
        normal.height(),
        normal.position(),
        normal.fullScreen(),
        normal.panes(),
        normal.sidebarGroups(),
        shown,
        normal.captured(),
        normal.closedEntries(),
        normal.systemEvents(),
        normal.sidebarOrders(),
        column,
        normal.tags());
  }

  private static WindowState with(WindowState.Shown shown) {
    return with(Optional.of(shown), false);
  }

  private void open(Layout layout, WindowState state) {
    open(layout, state, 1000, "", "");
  }

  /**
   * @param look further lines about the interface
   * @param more further sections of the preferences
   */
  private void open(Layout layout, WindowState state, double width, String look, String more) {
    open(layout, state, width, look, more, Typeface.SYSTEM);
  }

  private void open(
      Layout layout, WindowState state, double width, String look, String more, Typeface font) {
    files.preferences(
        font.in(
            "[ui]\nlayout = \""
                + layout.word()
                + "\"\n"
                + look
                + "[workspace]\nroots = ["
                + TestWorkspace.quoted(files.root())
                + "]\n[notes]\nfile_id = false\n"
                + more
                + EntryWindow.ALL));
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
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), width, 700);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    settle();
  }

  /** The planner as it starts. */
  private void openPlanner() {
    open(Layout.PLANNER, with(new WindowState.ShownView("All")));
  }

  /** Changes the file as another editor does. */
  private void change(Layout layout) {
    files.preferences(
        files
            .read(files.preferencesFile())
            .replaceAll("(?m)^layout = .*$", "layout = \"" + layout.word() + "\""));
    HeadlessFx.run(session::refresh);
    TestWorkspace.await(session, state -> state.preferences().ui().layout() == layout);
    settle();
  }

  /** Waits for the calendar and its column, if they are there. */
  private void settle() {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil(
        "calendar",
        () ->
            calendar().node().getScene() == null
                || calendar().statusProperty().get() == CalendarPage.Status.READY
                    && (!column().getParent().isVisible()
                        || !isColumnShown()
                        || column().statusProperty().get() == AgendaListView.Status.READY));
    HeadlessFx.awaitLayout(scene);
  }

  private CalendarPage calendar() {
    return workbench.calendar();
  }

  private AgendaListView column() {
    return workbench.column().page().list();
  }

  private boolean isColumnShown() {
    return fx(() -> {
      Node node = workbench.column().node();
      return node.getScene() != null && EntryWindow.isInSight(node);
    });
  }

  private void assertCalendar(Period.Kind kind, LocalDate date) {
    assertNotNull(fx(() -> calendar().node().getScene()), "the calendar is shown");
    assertEquals(kind, fx(() -> calendar().kind()));
    assertEquals(date, fx(() -> calendar().date()));
    assertEquals(
        kind != Period.Kind.YEAR && kind != Period.Kind.LIST,
        isColumnShown(),
        "the column is there");
  }

  private Command command(CommandId id) {
    return window.commands().get(id);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !command(id).disabled().get());
    HeadlessFx.run(command(id)::run);
    settle();
  }

  private Region pane(String type) {
    return fx(() -> (Region) scene.lookup(type));
  }

  private void select(AgendaListView list, String title) {
    HeadlessFx.run(() -> {
      list.requestFocus();
      assertTrue(list.select(row -> row.plainTitle().equals(title)));
    });
    awaitInspector(title);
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
    HeadlessFx.awaitLayout(scene);
  }

  private Node chip(String title) {
    return fx(() ->
        calendar().node().lookupAll(".entry-chip").stream()
            .filter(EntryWindow::isInSight)
            .filter(node ->
                node.getAccessibleText() != null && node.getAccessibleText().contains(title))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no chip")));
  }

  // --- The start ----------------------------------------------------------------

  static Stream<WindowState.Shown> remembered() {
    return Stream.of(
        null,
        new WindowState.ShownView("All"),
        new WindowState.ShownCalendar(Period.Kind.MONTH, OTHER, TODAY),
        new WindowState.ShownCalendar(Period.Kind.LIST, OTHER, TODAY),
        new WindowState.ShownNote(OTHER, TODAY));
  }

  @ParameterizedTest
  @MethodSource("remembered")
  void aStartShowsTodayByDayWhateverWasShownLast(WindowState.Shown shown) {
    open(Layout.PLANNER, with(Optional.ofNullable(shown), false));
    assertCalendar(Period.Kind.DAY, TODAY);
    assertEquals(
        Optional.of(new WindowState.ShownCalendar(Period.Kind.DAY, TODAY, TODAY)),
        fx(() -> window.state().shown()));
  }

  @Test
  void aStartWithAFileShownLastOrASpan() {
    open(
        Layout.PLANNER,
        with(new WindowState.ShownFile(file)),
        1000,
        "",
        "[agenda]\ndefault_span = \"month\"\n");
    assertCalendar(Period.Kind.DAY, TODAY);
  }

  @Test
  void theOtherLayoutsStartWithWhatWasShownLast() {
    open(Layout.FOCUS, with(new WindowState.ShownCalendar(Period.Kind.WEEK, OTHER, TODAY)));
    assertEquals(Period.Kind.WEEK, fx(() -> calendar().kind()));
    assertEquals(OTHER, fx(() -> calendar().date()));
    assertFalse(isColumnShown());
  }

  /** Another folder is chosen in a window that has started: the user stays where they are. */
  @Test
  void anotherReadingIsNoStart() {
    openPlanner();
    run(CommandId.SHOW_WEEK);
    run(CommandId.GO_FORWARD);
    LocalDate date = fx(() -> calendar().date());
    Path other = files.write(directory.resolve("other/b.org"), new byte[0]).getParent();
    files.write(other.resolve("b.org"), "* TODO Swim\n".getBytes(StandardCharsets.UTF_8));
    HeadlessFx.run(() -> session.open(List.of(other)));
    TestWorkspace.await(
        session,
        state -> state.phase() instanceof Ready && state.content().roots().equals(List.of(other)));
    settle();
    assertCalendar(Period.Kind.WEEK, date);
  }

  // --- From another layout --------------------------------------------------------

  @Test
  void aListGivesWayToToday() {
    open(Layout.PANES, with(new WindowState.ShownView("All")));
    assertFalse(isColumnShown());
    change(Layout.PLANNER);
    assertCalendar(Period.Kind.DAY, TODAY);
    assertTrue(fx(() -> calendar().grid().isFocused()), "as after Show Day");
  }

  @Test
  void aListAfterAnotherDateOfTheCalendarGivesWayToToday() {
    open(Layout.PANES, with(new WindowState.ShownCalendar(Period.Kind.WEEK, OTHER, TODAY)));
    HeadlessFx.run(() -> workbench.openFile(file));
    settle();
    change(Layout.PLANNER);
    assertCalendar(Period.Kind.DAY, TODAY);
  }

  @Test
  void aNoteOfADayGivesItsDay() {
    open(Layout.PANES, with(new WindowState.ShownNote(OTHER, TODAY)));
    assertNotNull(fx(() -> workbench.dayPage().node().getScene()));
    change(Layout.PLANNER);
    assertCalendar(Period.Kind.DAY, OTHER);
  }

  /** The list of a day, which the small month opens. */
  @Test
  void theListOfADayGivesItsDay() {
    open(Layout.PANES, with(new WindowState.ShownView("All")));
    clickDay("4");
    change(Layout.PLANNER);
    LocalDate day = fx(() -> calendar().date());
    assertEquals(4, day.getDayOfMonth());
    assertCalendar(Period.Kind.DAY, day);
  }

  private void clickDay(String number) {
    HeadlessFx.click(
        fx(() ->
            pane(".sidebar-pane").lookupAll(".month-day").stream()
                .filter(node -> number.equals(((Labeled) node.lookup(".day-number")).getText()))
                .findFirst()
                .orElseThrow()));
    settle();
  }

  @ParameterizedTest
  @CsvSource({
    "DAY, DAY",
    "THREE_DAYS, THREE_DAYS",
    "WEEK, WEEK",
    "MONTH, MONTH",
    "YEAR, DAY",
    "LIST, DAY"
  })
  void aCalendarStaysOnItsDate(Period.Kind before, Period.Kind after) {
    open(Layout.PANES, with(new WindowState.ShownCalendar(before, OTHER, TODAY)));
    change(Layout.PLANNER);
    assertCalendar(after, OTHER);
  }

  /** What is typed is written, as when the command Show Day leaves the editor. */
  @Test
  void anEditorIsLeftAsElsewhere() {
    open(Layout.PANES, with(new WindowState.ShownView("All")));
    edit();
    change(Layout.PLANNER);
    HeadlessFx.waitUntil("calendar", () -> calendar().node().getScene() != null);
    settle();
    assertCalendar(Period.Kind.DAY, TODAY);
    HeadlessFx.waitUntil("saved", () -> files.read(file).contains("Typed."));
  }

  /** And the user is asked when it cannot be written. */
  @Test
  void anEditorThatCannotBeSavedAsks() {
    open(
        Layout.PANES,
        with(new WindowState.ShownView("All")),
        1000,
        "",
        "[safety]\ndry_run = true\n");
    edit();
    change(Layout.PLANNER);
    HeadlessFx.waitUntil("question", () -> window.sheets().openProperty().get());
    HeadlessFx.awaitLayout(scene);
    press("Keep Editing");
    assertNotNull(fx(() -> workbench.notes().node().getScene()), "the user stays");
    assertTrue(fx(() -> editor().text().contains("Typed.")));
    HeadlessFx.run(command(CommandId.SHOW_DAY)::run);
    HeadlessFx.waitUntil("question", () -> window.sheets().openProperty().get());
    HeadlessFx.awaitLayout(scene);
    press("Discard");
    settle();
    assertCalendar(Period.Kind.DAY, TODAY);
    assertEquals(TASKS, files.read(file));
  }

  private void press(String text) {
    HeadlessFx.run(
        fx(() ->
            EntryWindow.all(scene.getRoot())
                .filter(node -> node instanceof Button button && text.equals(button.getText()))
                .map(Button.class::cast)
                .findFirst()
                .orElseThrow())
            ::fire);
    HeadlessFx.awaitLayout(scene);
  }

  private void edit() {
    AgendaListView list = workbench.list().list();
    HeadlessFx.waitUntil("list", () -> list.listProperty().get().size() > 0);
    HeadlessFx.awaitLayout(scene);
    select(list, "Order the seeds");
    run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.waitUntil("editor", () -> workbench.notes().node().getScene() != null);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil("keyboard", () -> editor().focusedProperty().get());
    // As keys, which the editor waits for before their characters.
    HeadlessFx.run(() ->
        "Typed."
            .chars()
            .forEach(c -> {
              Node field = scene.getFocusOwner();
              field.fireEvent(key(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED));
              field.fireEvent(key(KeyEvent.KEY_TYPED, Character.toString(c)));
            }));
    assertTrue(fx(() -> editor().isModified()));
  }

  private static KeyEvent key(EventType<KeyEvent> type, String character) {
    return new KeyEvent(type, character, "", KeyCode.UNDEFINED, false, false, false, false);
  }

  private OrgEditor editor() {
    return workbench.notes().editor();
  }

  // --- The column -------------------------------------------------------------------

  /** In both positions, the switch of the user outlives a visit to the planner. */
  private double columnWidth() {
    return fx(() -> workbench.column().node().getLayoutBounds().getWidth());
  }

  private double dayListWidth() {
    return pane(".day-agenda").getWidth();
  }

  private void widen(int steps) {
    Node divider =
        fx(() ->
            scene.getRoot().lookupAll(".side-column").stream()
                .filter(EntryWindow::isInSight)
                .map(node -> ((SideColumn) node).divider())
                .findFirst()
                .orElseThrow());
    HeadlessFx.run(divider::requestFocus);
    for (int i = 0; i < steps; i++) {
      HeadlessFx.type(KeyCode.LEFT);
    }
    HeadlessFx.awaitLayout(scene);
  }

  /** The day is what is planned: the entries beside it are the smaller part. */
  @ParameterizedTest
  @CsvSource({"1000, 333", "1500, 440", "700, 240"})
  void theEntriesStartWithAThirdOfThePageAtMost(double width, double column) {
    openPlanner();
    HeadlessFx.run(() -> window.stage().setWidth(width));
    HeadlessFx.waitUntil("width", () -> scene.getWidth() == width);
    HeadlessFx.awaitLayout(scene);
    assertEquals(column, columnWidth(), 1);
    assertEquals(ColumnWidths.NONE, fx(() -> window.state().columns()), "nobody has moved it");
  }

  @Test
  void theWidthsThatTheUserGivesAreFoundAgain() {
    openPlanner();
    double first = columnWidth();
    widen(3);
    double entries = columnWidth();
    assertTrue(entries > first, entries + " after " + first);
    run(CommandId.SHOW_DAY_NOTE);
    double untouched = dayListWidth();
    widen(2);
    double dayList = dayListWidth();
    assertTrue(dayList > untouched, dayList + " after " + untouched);

    // A layout that shows neither beside its page.
    change(Layout.FOCUS);
    change(Layout.PLANNER);
    run(CommandId.SHOW_DAY);
    assertEquals(entries, columnWidth());
    run(CommandId.SHOW_DAY_NOTE);
    assertEquals(dayList, dayListWidth());

    WindowState state = fx(window::state);
    HeadlessFx.run(window.stage()::hide);
    open(Layout.PLANNER, state);
    assertEquals(entries, columnWidth());
    run(CommandId.SHOW_DAY_NOTE);
    assertEquals(dayList, dayListWidth());
  }

  /** The file of the state is told at once, as of the other widths. */
  @Test
  void aWidthIsAChangeOfTheState() {
    openPlanner();
    List<WindowState> told = new ArrayList<>();
    HeadlessFx.run(() -> window.onStateChange(told::add));
    widen(1);
    assertEquals(columnWidth(), told.getLast().columns().entries().orElseThrow());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theSwitchOfTheUserIsLeftAlone(boolean wanted) {
    open(
        Layout.PANES,
        with(Optional.of(new WindowState.ShownCalendar(Period.Kind.WEEK, TODAY, TODAY)), wanted));
    assertColumn(wanted, wanted, Optional.empty());

    change(Layout.PLANNER);
    assertColumn(true, true, Optional.of("Always shown in the Planner layout"));
    assertEquals(wanted, fx(() -> window.state().entriesColumn()));
    HeadlessFx.run(command(CommandId.TOGGLE_ENTRIES_COLUMN)::run);
    run(CommandId.SHOW_MONTH);
    assertColumn(true, true, Optional.of("Always shown in the Planner layout"));
    assertEquals(wanted, fx(() -> window.state().entriesColumn()));
    HeadlessFx.run(column()::requestFocus);

    change(Layout.PANES);
    assertColumn(wanted, wanted, Optional.empty());
    assertEquals(wanted, fx(() -> window.state().entriesColumn()));
    assertTrue(
        fx(() -> wanted ? column().isFocusWithin() : calendar().node().isFocusWithin()),
        "the keyboard is in sight");
    run(CommandId.TOGGLE_ENTRIES_COLUMN);
    assertColumn(!wanted, !wanted, Optional.empty());
  }

  private void assertColumn(boolean shown, boolean checked, Optional<String> refused) {
    Command toggle = command(CommandId.TOGGLE_ENTRIES_COLUMN);
    assertEquals(shown, isColumnShown());
    assertEquals(checked, fx(() -> toggle.checked().get()));
    assertEquals(refused.isPresent(), fx(() -> toggle.disabled().get()));
    assertEquals(refused, fx(toggle::disabledReason));
    CheckMenuItem item =
        fx(() ->
            ((MenuBar) scene.lookup(".menu-bar"))
                .getMenus().stream()
                    .flatMap(menu -> menu.getItems().stream())
                    .filter(one -> toggle.title().equals(one.getText()))
                    .map(CheckMenuItem.class::cast)
                    .findFirst()
                    .orElseThrow());
    assertEquals(checked, fx(item::isSelected));
    assertEquals(refused.isPresent(), fx(item::isDisable));
    assertEquals(
        refused,
        fx(() ->
            window.paletteItems().stream()
                .filter(one -> one.title().equals(toggle.title()))
                .findFirst()
                .orElseThrow()
                .reason()));
  }

  @Test
  void theReasonIsSaidInFrench() {
    messages = Messages.load(Language.FRENCH);
    openPlanner();
    assertEquals(
        Optional.of("Toujours affichée dans la disposition Planificateur"),
        fx(() -> command(CommandId.TOGGLE_ENTRIES_COLUMN).disabledReason()));
  }

  // --- The header --------------------------------------------------------------------

  @Test
  void theHeaderMarksThePeriod() {
    openPlanner();
    for (Map.Entry<CommandId, List<String>> one :
        List.of(
            Map.entry(CommandId.SHOW_DAY, List.of("Day")),
            Map.entry(CommandId.SHOW_THREE_DAYS, List.of("Day")),
            Map.entry(CommandId.SHOW_WEEK, List.of("Week")),
            Map.entry(CommandId.SHOW_MONTH, List.of("Month")),
            Map.entry(CommandId.SHOW_YEAR, List.<String>of()),
            Map.entry(CommandId.SHOW_LIST, List.<String>of()),
            Map.entry(CommandId.SHOW_DAY_NOTE, List.<String>of()),
            Map.entry(CommandId.SHOW_LAST_LIST, List.<String>of()))) {
      run(one.getKey());
      assertEquals(
          one.getValue(),
          periods().stream().filter(ToggleButton::isSelected).map(Labeled::getText).toList(),
          one.getKey().action());
      assertEquals(
          List.of("Day", "Week", "Month"), periods().stream().map(Labeled::getText).toList());
    }
  }

  private List<ToggleButton> periods() {
    return fx(() ->
        EntryWindow.all(scene.lookup(".view-switcher"))
            .filter(node -> node instanceof ToggleButton && EntryWindow.isInSight(node))
            .map(ToggleButton.class::cast)
            .toList());
  }

  /** On the day with the longest title, also where the choice of the view is just there or not. */
  @ParameterizedTest
  @CsvSource({
    "ENGLISH, 1.0, SYSTEM",
    "FRENCH, 1.0, SYSTEM",
    "FRENCH, 1.25, SYSTEM",
    "ENGLISH, 1.0, WIDE",
    "FRENCH, 1.0, WIDE",
    "FRENCH, 1.25, WIDE"
  })
  void theHeaderFits(Language language, double scale, Typeface font) {
    messages = Messages.load(language);
    files.today = LocalDate.of(2026, 9, 30);
    open(
        Layout.PLANNER,
        with(new WindowState.ShownView("All")),
        1000,
        "font_scale = " + scale + "\n",
        "",
        font);
    double needed =
        Math.ceil(fx(() -> ((WindowHeader) scene.lookup(".window-header")).widthForViews()));
    for (double width : List.of(770.0, 840.0, 860.0, 940.0, 980.0, 1000.0, needed - 1, needed)) {
      HeadlessFx.run(() -> window.stage().setWidth(width));
      HeadlessFx.waitUntil("width", () -> scene.getWidth() == width);
      settle();
      assertHeaderFits(width, width >= needed);
      if (width == 860 && language == Language.FRENCH && scale == 1) {
        run(CommandId.SHOW_DAY);
        Snapshots.save(
            "layout-planner-header-fr" + (font == Typeface.WIDE ? "-wide-font" : ""), scene);
      }
    }
  }

  private void assertHeaderFits(double width, boolean choice) {
    for (CommandId view : List.of(CommandId.SHOW_DAY, CommandId.SHOW_WEEK, CommandId.SHOW_MONTH)) {
      run(view);
      assertEquals(choice ? 3 : 0, periods().size(), view.action() + " at " + width);
      Region header = pane(".window-header");
      double end = 0;
      for (Node node : fx(() -> List.copyOf(header.getChildrenUnmodifiable()))) {
        Bounds bounds = fx(() -> node.localToScene(node.getLayoutBounds()));
        assertTrue(bounds.getMinX() >= end, view.action());
        end = bounds.getMaxX();
      }
      assertTrue(end <= width, view.action());
      List<Labeled> texts =
          fx(() ->
              EntryWindow.all(header)
                  .filter(node -> node instanceof Labeled && EntryWindow.isInSight(node))
                  .map(Labeled.class::cast)
                  .filter(node -> node.lookup(".text") != null)
                  .toList());
      assertEquals(choice ? 5 : 2, texts.size());
      Region search = pane(".search-field");
      boolean nothingElse = !choice && search.getWidth() <= fx(() -> search.minWidth(-1)) + 1;
      for (Labeled text : texts) {
        if (text.getStyleClass().contains("view-title") && nothingElse) {
          // It has all the room that is left.
          continue;
        }
        assertEquals(text.getText(), fx(() -> ((Text) text.lookup(".text")).getText()), "not cut");
      }
    }
  }

  // --- The drawers and the keyboard ------------------------------------------------------

  @Test
  void theInspectorOpensForTheColumnAndForTheGrid() {
    openPlanner();
    select(column(), "Paint the fence");
    run(CommandId.TOGGLE_INSPECTOR);
    assertTrue(pane(".drawer-veil").isVisible());
    assertTrue(fx(() -> pane(".inspector-pane").isFocusWithin()));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(scene);
    assertFalse(pane(".drawer-veil").isVisible());
    assertTrue(fx(() -> column().isFocusWithin()));
    assertEquals(List.of("Paint the fence"), selectedTitles());

    HeadlessFx.click(chip("Review the drawings"));
    awaitInspector("Review the drawings");
    run(CommandId.TOGGLE_INSPECTOR);
    assertTrue(pane(".inspector-pane").isVisible());
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(() -> calendar().grid().isFocusWithin()));
    assertEquals(List.of("Review the drawings"), selectedTitles());
  }

  private List<String> selectedTitles() {
    return fx(() ->
        workbench.selectedEntriesProperty().get().stream().map(entry -> entry.title()).toList());
  }

  @Test
  void aDayOfTheSmallMonthGoesThereByDay() {
    openPlanner();
    run(CommandId.TOGGLE_SIDEBAR);
    assertTrue(
        fx(() ->
            EntryWindow.all(scene.lookup(".window-header"))
                .anyMatch(node ->
                    node.getPseudoClassStates().contains(SELECTED)
                        && node.getStyleClass().contains("icon-button"))));
    clickDay("20");
    assertFalse(pane(".sidebar-pane").isVisible());
    assertCalendar(Period.Kind.DAY, LocalDate.of(2024, 2, 20));
    assertTrue(fx(() -> calendar().grid().isFocused()));
  }

  // --- What is seen ------------------------------------------------------------------------

  @Test
  void nothingIsWorseThanWithThreePanes() {
    openPlanner();
    AccessibilityAudit audit = new AccessibilityAudit();
    for (CommandId view : List.of(CommandId.SHOW_DAY, CommandId.SHOW_WEEK, CommandId.SHOW_MONTH)) {
      run(view);
      String name = view.action();
      HeadlessFx.run(() -> audit.readNames(name, scene.getRoot()));
      audit.measure(name, scene, scene::getRoot);
      audit.walk(name, scene, scene::getRoot);
    }
    AccessibilityBaseline.check("planner-column", audit);
  }

  @Test
  void images() {
    openPlanner();
    for (CommandId view : List.of(CommandId.SHOW_DAY, CommandId.SHOW_WEEK, CommandId.SHOW_MONTH)) {
      run(view);
      Snapshots.save("layout-planner-" + view.action().replace("show-", ""), scene);
    }
    run(CommandId.SHOW_DAY);
    run(CommandId.TOGGLE_SIDEBAR);
    Snapshots.save("layout-planner-sidebar-drawer", scene);
    run(CommandId.TOGGLE_SIDEBAR);
    select(column(), "Paint the fence");
    run(CommandId.TOGGLE_INSPECTOR);
    Snapshots.save("layout-planner-inspector-drawer", scene);
  }

  @ParameterizedTest
  @EnumSource
  void imagesOfANarrowWindow(Language language) {
    messages = Messages.load(language);
    open(Layout.PLANNER, with(new WindowState.ShownView("All")), 760, "", "");
    Snapshots.save(
        language == Language.FRENCH ? "layout-planner-narrow-fr" : "layout-planner-narrow", scene);
  }
}
