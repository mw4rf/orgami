package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Region;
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
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.PaneLayout;
import orgami.app.controls.ThreePanes.Side;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalDay;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
import orgami.app.session.Session;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.testing.Typeface;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.engine.preferences.JournalPreferences.NamedPart;

/** The window in the layouts of the preferences, on the demonstration workspace. */
@ExtendWith(HeadlessFx.class)
class LayoutWindowTest {
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");

  /** The window starts with all the entries: the views of the demonstration depend on the day. */
  private static final WindowState START = with(PaneLayout.DEFAULT);

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory).withDemo().withoutSpan();
    files.preferences(files.read(files.preferencesFile()) + EntryWindow.ALL);
    files.layout = Optional.empty();
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private static WindowState with(PaneLayout panes) {
    WindowState normal = WindowState.DEFAULT;
    return new WindowState(
        normal.width(),
        normal.height(),
        normal.position(),
        normal.fullScreen(),
        panes,
        normal.sidebarGroups(),
        Optional.of(new WindowState.ShownView("All")),
        normal.captured(),
        normal.closedEntries(),
        normal.systemEvents(),
        normal.sidebarOrders(),
        normal.entriesColumn(),
        normal.tags());
  }

  /** Adds lines to the section of the interface in the preferences. */
  private void settings(String lines) {
    files.preferences(files.read(files.preferencesFile()).replace("[ui]\n", "[ui]\n" + lines));
  }

  private void show(WindowState state, double width) {
    session = files.session(Optional.empty());
    // As Main does it: what the window starts with is what the session starts with.
    boolean startsAsJournal =
        files.read(files.preferencesFile()).contains("\nlayout = \"journal\"\n");
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              startsAsJournal ? InterfacePreferences.DEFAULTS : TestWorkspace.PANES,
              messages,
              new Commands(messages, Map.of()),
              state);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), width, 700);
    scene = fx(() -> window.stage().getScene());
    session.start();
  }

  private void open(WindowState state) {
    show(state, 1000);
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    Layout layout = session.stateProperty().get().preferences().ui().layout();
    if (layout == Layout.PLANNER || layout == Layout.JOURNAL) {
      // They start with a page of their own whatever was shown last.
      HeadlessFx.run(() ->
          window.paletteItems().stream()
              .filter(item -> item.title().equals(messages.text("palette.view", "All")))
              .findFirst()
              .orElseThrow()
              .action()
              .run());
    }
    awaitList(list());
  }

  /** With the three panes, unless the preferences have another layout. */
  private void open() {
    if (!files.read(files.preferencesFile()).contains("\nlayout = ")) {
      settings("layout = \"panes\"\n");
    }
    open(START);
  }

  private void open(Layout layout) {
    settings("layout = \"" + layout.word() + "\"\n");
    open();
  }

  /** Changes the file as another editor does. */
  private void change(Layout layout) {
    String text = files.read(files.preferencesFile()).replaceAll("(?m)^layout = .*\n", "");
    files.preferences(text.replace("[ui]\n", "[ui]\nlayout = \"" + layout.word() + "\"\n"));
    HeadlessFx.run(session::refresh);
    TestWorkspace.await(session, state -> state.preferences().ui().layout() == layout);
    HeadlessFx.awaitLayout(scene);
  }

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

  private AgendaListView list() {
    return workbench.list().list();
  }

  private void awaitList(AgendaListView list) {
    HeadlessFx.waitUntil(
        "list",
        () ->
            list.getScene() != null
                && list.statusProperty().get() == AgendaListView.Status.READY
                && list.listProperty().get().size() > 0);
    HeadlessFx.awaitLayout(scene);
  }

  /** A view and a day may have no entry. */
  private void awaitAnyList(AgendaListView list) {
    HeadlessFx.waitUntil(
        "list",
        () ->
            list.getScene() != null && list.statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private Command command(CommandId id) {
    return window.commands().get(id);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !command(id).disabled().get());
    HeadlessFx.run(command(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(LayoutWindowTest::all))
        : Stream.of(node);
  }

  private Region pane(String type) {
    return fx(() -> (Region) scene.lookup(type));
  }

  private Bounds boundsOf(Node node) {
    return fx(() -> node.localToScene(node.getLayoutBounds()));
  }

  private boolean isIn(String type) {
    return fx(() ->
        Stream.iterate(scene.getFocusOwner(), node -> node != null, Node::getParent)
            .anyMatch(node -> node.getStyleClass().contains(type)));
  }

  private Side drawer() {
    return fx(() ->
        !scene.lookup(".drawer-veil").isVisible()
            ? null
            : scene.lookup(".sidebar-pane").isVisible() ? Side.SIDEBAR : Side.INSPECTOR);
  }

  private Button button(CommandId id) {
    return fx(() ->
        all(scene.lookup(".window-header"))
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(button -> command(id).title().equals(button.getAccessibleText()))
            .findFirst()
            .orElseThrow());
  }

  private List<String> viewsOfTheHeader() {
    return fx(() ->
        scene.lookup(".view-switcher").isVisible()
            ? all(scene.lookup(".view-switcher"))
                .filter(node -> node instanceof ToggleButton && node.isVisible())
                .map(node -> ((ToggleButton) node).getText())
                .toList()
            : List.of());
  }

  /** Opens the sidebar if it is a drawer, and clicks on the first line of a kind. */
  private void clickInSidebar(Predicate<Row> wanted) {
    ListView<?> lines = fx(() -> (ListView<?>) scene.lookup(".sidebar-list"));
    HeadlessFx.run(() -> {
      int index = 0;
      while (!wanted.test(workbench.sidebar().rows().get(index))) {
        index++;
      }
      lines.scrollTo(index);
    });
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(
        fx(() ->
            lines.lookupAll(".sidebar-row").stream()
                .filter(node ->
                    node instanceof ListCell<?> cell
                        && cell.getItem() instanceof Row row
                        && wanted.test(row))
                .findFirst()
                .orElseThrow()));
    HeadlessFx.awaitLayout(scene);
  }

  /** Goes to a view that has several entries, and selects the one at a place. */
  private EntryRow select(int index) {
    EntryRow row = fx(() -> rows().get(index));
    HeadlessFx.run(() -> {
      list().requestFocus();
      assertTrue(list().select(one -> one == row));
    });
    HeadlessFx.waitUntil("inspector", () -> workbench.inspector().model().isPresent());
    HeadlessFx.awaitLayout(scene);
    return row;
  }

  private List<EntryRow> rows() {
    return list().listProperty().get().items().stream()
        .filter(EntryRow.class::isInstance)
        .map(EntryRow.class::cast)
        .toList();
  }

  private void openOutline() {
    HeadlessFx.run(() -> workbench.openFile(files.demo()));
    awaitList(workbench.outline().outline().list());
  }

  // --- Three panes -------------------------------------------------------------

  /** The header has the choice of the view where it has room for it, which the font decides. */
  private void widenForViews() {
    double needed =
        Math.ceil(fx(() -> ((WindowHeader) scene.lookup(".window-header")).widthForViews()));
    double width = Math.max(1000, needed);
    HeadlessFx.run(() -> window.stage().setWidth(width));
    HeadlessFx.waitUntil("width", () -> scene.getWidth() == width);
    HeadlessFx.awaitLayout(scene);
  }

  private void font(Typeface font) {
    files.preferences(font.in(files.read(files.preferencesFile())));
  }

  @ParameterizedTest
  @EnumSource
  void theWindowHasThreePanes(Typeface font) {
    font(font);
    open();
    widenForViews();
    assertEquals(PaneLayout.DEFAULT.sidebarWidth(), pane(".sidebar-pane").getWidth());
    assertEquals(PaneLayout.DEFAULT.inspectorWidth(), pane(".inspector-pane").getWidth());
    assertNull(drawer());
    assertEquals(6, viewsOfTheHeader().size());
    assertEquals(pane(".content-pane").getWidth(), boundsOf(list()).getWidth());
    // Nothing is pressed: the panes themselves show that they are there.
    assertFalse(
        fx(() -> button(CommandId.TOGGLE_SIDEBAR).getPseudoClassStates().contains(SELECTED)));
    assertEquals(WindowState.DEFAULT.panes(), fx(() -> window.state().panes()));
    select(1);
    if (font == Typeface.SYSTEM) {
      Snapshots.save("layout-panes-list", scene);
    }
  }

  // --- The preference and the commands -------------------------------------------

  @Test
  void aChangeOfTheFileMovesThePanesAndKeepsThePage() {
    PaneLayout given = new PaneLayout(true, 260, true, 300);
    open(with(given));
    openOutline();
    AgendaListView outline = workbench.outline().outline().list();
    run(CommandId.UNFOLD_ALL);
    HeadlessFx.run(() -> {
      outline.requestFocus();
      List<EntryRow> entries =
          outline.listProperty().get().items().stream()
              .filter(EntryRow.class::isInstance)
              .map(EntryRow.class::cast)
              .toList();
      EntryRow last = entries.get(entries.size() * 2 / 3);
      assertTrue(outline.select(row -> row == last));
    });
    HeadlessFx.awaitLayout(scene);
    List<EntryRow> selected = fx(outline::selectedRows);
    ScrollBar bar = fx(() -> (ScrollBar) outline.lookup(".scroll-bar"));
    double first = fx(bar::getValue);
    assertTrue(first > 0, "the list is scrolled");

    change(Layout.FOCUS);
    assertNull(drawer());
    assertEquals(1000, pane(".content-pane").getWidth());
    assertFalse(pane(".sidebar-pane").isVisible());
    assertFalse(pane(".inspector-pane").isVisible());
    assertSame(scene, fx(outline::getScene), "the page is not made again");
    assertEquals(selected, fx(outline::selectedRows));
    assertEquals(first, fx(bar::getValue));
    assertTrue(fx(outline::isFocusWithin));
    assertEquals(given, fx(() -> window.state().panes()));

    change(Layout.PANES);
    assertEquals(260, pane(".sidebar-pane").getWidth());
    assertEquals(300, pane(".inspector-pane").getWidth());
    assertEquals(selected, fx(outline::selectedRows));
    assertEquals(first, fx(bar::getValue));
  }

  @Test
  void eachCommandWritesTheKeyAndNothingElse() {
    files.preferences(
        files
            .read(files.preferencesFile())
            .replace(
                "[ui]\n", "[ui]\n# How I like it.\nlayout = \"panes\"      # for now\n# After.\n"));
    open();
    String before = files.read(files.preferencesFile());
    assertMarked(CommandId.LAYOUT_PANES);
    for (Layout layout : List.of(Layout.FOCUS, Layout.PLANNER, Layout.STRIP, Layout.PANES)) {
      CommandId id = CommandId.of("layout-" + layout.word()).orElseThrow();
      run(id);
      TestWorkspace.await(session, state -> state.preferences().ui().layout() == layout);
      HeadlessFx.awaitLayout(scene);
      assertEquals(
          before.replace("layout = \"panes\"", "layout = \"" + layout.word() + "\""),
          files.read(files.preferencesFile()));
      assertMarked(id);
      assertEquals(layout == Layout.PANES, pane(".sidebar-pane").isVisible());
    }
  }

  private void assertMarked(CommandId wanted) {
    List<MenuItem> items =
        fx(() ->
            ((MenuBar) scene.lookup(".menu-bar"))
                .getMenus().stream()
                    .flatMap(menu -> menu.getItems().stream())
                    .filter(item -> "Layout".equals(item.getText()))
                    .flatMap(item -> ((Menu) item).getItems().stream())
                    .toList());
    assertEquals(
        List.of("Journal", "Three Panes", "Focus", "Planner", "Strip"),
        fx(() -> items.stream().map(MenuItem::getText).toList()));
    for (int i = 0; i < items.size(); i++) {
      CommandId id = LayoutActions.ALL.get(i);
      CheckMenuItem item = (CheckMenuItem) items.get(i);
      assertEquals(id == wanted, fx(item::isSelected), id.action());
      assertEquals(id == wanted, fx(() -> command(id).checked().get()));
    }
  }

  @Test
  void theKeyIsAddedToAFileWithoutIt() {
    open(START);
    String before = files.read(files.preferencesFile());
    run(CommandId.LAYOUT_FOCUS);
    TestWorkspace.await(session, state -> state.preferences().ui().layout() == Layout.FOCUS);
    List<String> added = files.read(files.preferencesFile()).lines().collect(Collectors.toList());
    assertTrue(added.remove("layout = \"focus\""));
    assertEquals(before.lines().toList(), added);
  }

  /** The Preferences window writes no Org file either, and is not stopped by a dry run. */
  @Test
  void theCommandsWorkBeforeThereIsAFolder() {
    files.preferences("[safety]\ndry_run = true\n");
    show(WindowState.DEFAULT, 1000);
    TestWorkspace.await(session, state -> state.phase() instanceof NoWorkspace);
    run(CommandId.LAYOUT_FOCUS);
    TestWorkspace.await(session, state -> state.preferences().ui().layout() == Layout.FOCUS);
    HeadlessFx.awaitLayout(scene);
    assertEquals(1000, pane(".content-pane").getWidth());
  }

  @Test
  void aFileWithErrorsIsNotWritten() {
    open(START);
    files.preferences(files.read(files.preferencesFile()).replace("[ui]\n", "[ui]\nlayout = 1\n"));
    HeadlessFx.run(session::refresh);
    TestWorkspace.await(session, state -> state.hasInvalidPreferences());
    for (CommandId id : LayoutActions.ALL) {
      assertTrue(fx(() -> command(id).disabled().get()));
      assertEquals(
          Optional.of("Correct the preferences file first"),
          fx(() -> command(id).disabledReason()));
    }
  }

  @Test
  void aRefusalIsTold() {
    open();
    HeadlessFx.run(session::close);
    session.closed().toCompletableFuture().join();
    run(CommandId.LAYOUT_FOCUS);
    HeadlessFx.waitUntil(
        "banner",
        () ->
            scene.getRoot().lookupAll(".banner-title").stream()
                .anyMatch(node ->
                    messages.text("layout.not-changed").equals(((Labeled) node).getText())));
    assertTrue(pane(".sidebar-pane").isVisible(), "the file is the truth");
  }

  // --- The page in Focus ---------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"1.0, 120, 760", "1.3, 6, 988"})
  void aPageOfTextIsAColumnInTheMiddle(double scale, double x, double width) {
    files.preferences(
        files.read(files.preferencesFile()).replace("font_scale = 1.0", "font_scale = " + scale));
    open(Layout.FOCUS);
    assertEquals(x, boundsOf(list()).getMinX(), 1);
    assertEquals(width, boundsOf(list()).getWidth(), 1);
    assertEquals(1000, pane(".content-pane").getWidth());
    openOutline();
    assertEquals(width, boundsOf(workbench.outline().node()).getWidth(), 1);
  }

  @Test
  void aCalendarTakesTheWholeWidthAndItsListDoesNot() {
    open(Layout.FOCUS);
    for (CommandId id :
        List.of(
            CommandId.SHOW_DAY,
            CommandId.SHOW_THREE_DAYS,
            CommandId.SHOW_WEEK,
            CommandId.SHOW_MONTH,
            CommandId.SHOW_YEAR)) {
      run(id);
      assertEquals(1000, boundsOf(pane(".calendar-with-note")).getWidth(), id.action());
    }
    run(CommandId.SHOW_LIST);
    assertEquals(760, boundsOf(pane(".calendar-with-note")).getWidth());
    run(CommandId.SHOW_DAY_NOTE);
    assertEquals(760, boundsOf(workbench.dayPage().node()).getWidth());
    run(CommandId.SHOW_DIAGNOSTICS);
    assertEquals(760, boundsOf(workbench.diagnostics().node()).getWidth());
    run(CommandId.SHOW_WEEK);
    HeadlessFx.waitUntil("week", () -> scene.lookup(".time-grid") != null);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("layout-focus-calendar-week", scene);
  }

  /** The list of the day is beside the note if both have room, whatever the layout. */
  @ParameterizedTest
  @CsvSource({
    "FOCUS, 1000, 1.0, false",
    "STRIP, 360, 1.0, false",
    "PANES, 1200, 1.0, false",
    "PANES, 1300, 1.0, true",
    "PANES, 1300, 1.25, false",
    "PANES, 1500, 1.25, true",
    "PLANNER, 1000, 1.0, true"
  })
  void theNoteOfADayFoldsByItsOwnWidth(Layout layout, double width, String scale, boolean beside) {
    files.preferences(
        files.read(files.preferencesFile()).replace("font_scale = 1.0", "font_scale = " + scale));
    open(layout);
    HeadlessFx.run(() -> window.stage().setWidth(width));
    HeadlessFx.waitUntil("width", () -> scene.getWidth() == width);
    run(CommandId.SHOW_DAY_NOTE);
    awaitAnyList(workbench.dayPage().agenda().list());
    Region page = (Region) workbench.dayPage().node();
    Bounds whole = boundsOf(page);
    Bounds note = boundsOf(workbench.notes().node());
    Bounds agenda = boundsOf(pane(".day-agenda"));
    assertEquals(beside, whole.getWidth() >= 800 * Double.parseDouble(scale), whole.toString());
    if (beside) {
      assertEquals(note.getMinY(), agenda.getMinY());
      assertTrue(note.getMaxX() <= agenda.getMinX(), note + " beside " + agenda);
      // The titles of the list can be read.
      assertTrue(agenda.getWidth() >= 320, agenda.toString());
      assertTrue(note.getWidth() >= 480, note.toString());
    } else {
      assertTrue(note.getMaxY() <= agenda.getMinY(), note + " above " + agenda);
      assertEquals(whole.getWidth(), agenda.getWidth());
    }
  }

  @ParameterizedTest
  @CsvSource({
    "PANES, SYSTEM",
    "PLANNER, SYSTEM",
    "FOCUS, SYSTEM",
    "STRIP, SYSTEM",
    "PANES, WIDE",
    "PLANNER, WIDE"
  })
  void theHeaderOffersWhatTheLayoutAsks(Layout layout, Typeface font) {
    font(font);
    open(layout);
    if (layout == Layout.PANES || layout == Layout.PLANNER) {
      widenForViews();
    }
    assertEquals(
        switch (layout) {
          case PANES -> List.of("Day", "Week", "Month", "Year", "List", "Note");
          case PLANNER -> List.of("Day", "Week", "Month");
          case JOURNAL, FOCUS, STRIP -> List.of();
        },
        viewsOfTheHeader());
    if (font == Typeface.SYSTEM && (layout == Layout.PLANNER || layout == Layout.STRIP)) {
      run(CommandId.SHOW_DAY);
      Snapshots.save("layout-" + layout.word() + "-header", scene);
    }
  }

  // --- The drawers -----------------------------------------------------------------

  @Test
  void theButtonsOpenAndCloseTheDrawersAndLookPressed() {
    open(Layout.FOCUS);
    select(1);
    for (CommandId id : List.of(CommandId.TOGGLE_SIDEBAR, CommandId.TOGGLE_INSPECTOR)) {
      Side side = id == CommandId.TOGGLE_SIDEBAR ? Side.SIDEBAR : Side.INSPECTOR;
      HeadlessFx.click(button(id));
      HeadlessFx.awaitLayout(scene);
      assertEquals(side, drawer());
      assertTrue(fx(() -> button(id).getPseudoClassStates().contains(SELECTED)));
      HeadlessFx.click(button(id));
      HeadlessFx.awaitLayout(scene);
      assertNull(drawer());
      assertFalse(fx(() -> button(id).getPseudoClassStates().contains(SELECTED)));
      assertTrue(fx(() -> list().isFocusWithin()), "the keyboard is back in the list");
      assertEquals(1, fx(() -> list().selectedRows().size()));
    }
  }

  /** Also when the keyboard has gone on to the header. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void escapeClosesADrawer(boolean inHeader) {
    open(Layout.FOCUS);
    EntryRow row = select(1);
    run(CommandId.TOGGLE_INSPECTOR);
    assertTrue(isIn("inspector-pane"));
    if (inHeader) {
      HeadlessFx.run(button(CommandId.CAPTURE)::requestFocus);
    }
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(scene);
    assertNull(drawer());
    assertTrue(fx(() -> list().isFocusWithin()));
    assertEquals(List.of(row), fx(() -> list().selectedRows()));
  }

  @Test
  void aPlaceClosesTheSidebarAndAFilterDoesNot() {
    open(Layout.FOCUS);
    run(CommandId.TOGGLE_SIDEBAR);
    clickInSidebar(row -> row.key() == SidebarItem.Section.VIEWS);
    assertEquals(Side.SIDEBAR, drawer(), "a group");
    clickInSidebar(row -> row.key() == SidebarItem.Section.VIEWS);
    clickInSidebar(row -> row.key() instanceof SidebarItem.Category);
    assertEquals(Side.SIDEBAR, drawer(), "a category");
    clickInSidebar(row -> row.key() instanceof SidebarItem.Category);
    clickInSidebar(row -> row.key() instanceof SidebarItem.Tag);
    assertEquals(Side.SIDEBAR, drawer(), "a tag");
    clickInSidebar(row -> row.key() instanceof SidebarItem.Tag);

    String before = fx(() -> title());
    clickInSidebar(row -> row.key() instanceof SidebarItem.View && !before.startsWith(row.label()));
    assertNull(drawer());
    HeadlessFx.waitUntil("view", () -> !title().equals(before));
    awaitAnyList(list());
    assertTrue(fx(() -> list().isFocusWithin()));

    run(CommandId.TOGGLE_SIDEBAR);
    clickInSidebar(row -> row.key() instanceof SidebarItem.OrgFile);
    assertNull(drawer());
    awaitList(workbench.outline().outline().list());
    assertTrue(fx(() -> workbench.outline().outline().list().isFocusWithin()));
  }

  private String title() {
    return ((Label) scene.lookup(".view-title")).getText();
  }

  @Test
  void aDayOfTheSmallMonthClosesTheSidebarAndAnotherMonthDoesNot() {
    open(Layout.FOCUS);
    run(CommandId.TOGGLE_SIDEBAR);
    HeadlessFx.click(
        fx(() ->
            all(scene.lookup(".month-header"))
                .filter(Button.class::isInstance)
                .findFirst()
                .orElseThrow()));
    HeadlessFx.awaitLayout(scene);
    assertEquals(Side.SIDEBAR, drawer());
    String before = fx(this::title);
    HeadlessFx.click(
        fx(() ->
            scene.lookup(".sidebar-pane").lookupAll(".month-day").stream()
                .skip(10)
                .findFirst()
                .orElseThrow()));
    HeadlessFx.awaitLayout(scene);
    assertNull(drawer());
    assertNotEquals(before, fx(this::title));
    awaitAnyList(list());
    assertTrue(fx(() -> list().isFocusWithin()));
  }

  /** The note that is edited is saved first; the page comes after that. */
  @Test
  void aPlaceIsReachedFromTheEditor() {
    open(Layout.FOCUS);
    select(1);
    run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.waitUntil("editor", () -> isIn("org-editor"));
    HeadlessFx.awaitLayout(scene);
    assertEquals(760, boundsOf(workbench.notes().node()).getWidth());
    Snapshots.save("layout-focus-note", scene);
    run(CommandId.TOGGLE_SIDEBAR);
    clickInSidebar(row -> row.key() instanceof SidebarItem.OrgFile);
    awaitList(workbench.outline().outline().list());
    assertNull(drawer());
    HeadlessFx.waitUntil("focus", () -> workbench.outline().outline().list().isFocusWithin());
  }

  @Test
  void aCommandThatNeedsTheInspectorOpensIt() {
    open(Layout.FOCUS);
    openOutline();
    run(CommandId.UNFOLD_ALL);
    AgendaListView outline = workbench.outline().outline().list();
    HeadlessFx.run(() -> {
      outline.requestFocus();
      assertTrue(outline.select(row -> row.keyword().isPresent()));
    });
    HeadlessFx.waitUntil("inspector", () -> workbench.inspector().model().isPresent());
    run(CommandId.SET_PROPERTY);
    assertEquals(Side.INSPECTOR, drawer());
    HeadlessFx.waitUntil("field", () -> isIn("inspector-pane"));
  }

  @Test
  void theInspectorStaysWhileTheSelectionChanges() {
    open(Layout.FOCUS);
    select(1);
    run(CommandId.TOGGLE_INSPECTOR);
    select(2);
    assertEquals(Side.INSPECTOR, drawer());
  }

  @Test
  void drawersAreClosedAtAStartAndNotRemembered() {
    open(Layout.FOCUS);
    assertNull(drawer());
    WindowState before = fx(window::state);
    run(CommandId.TOGGLE_SIDEBAR);
    assertEquals(before, fx(window::state));
  }

  @Test
  void theWheelBesideTheColumnMovesTheList() {
    open(Layout.FOCUS);
    openOutline();
    run(CommandId.UNFOLD_ALL);
    AgendaListView outline = workbench.outline().outline().list();
    ScrollBar bar = fx(() -> (ScrollBar) outline.lookup(".scroll-bar"));
    double before = fx(bar::getValue);
    HeadlessFx.run(() -> {
      Robot robot = new Robot();
      robot.mouseMove(scene.getWindow().getX() + 40, scene.getWindow().getY() + 350);
      robot.mouseWheel(3);
    });
    HeadlessFx.awaitLayout(scene);
    assertNotEquals(before, fx(bar::getValue));
  }

  // --- What is seen -------------------------------------------------------------------

  /** The strip has no week; see {@link StripWindowTest}. */
  @ParameterizedTest
  @EnumSource(
      mode = EnumSource.Mode.EXCLUDE,
      names = {"PANES", "STRIP"})
  void nothingIsWorseThanWithThreePanes(Layout layout) {
    open(layout);
    AccessibilityAudit audit = new AccessibilityAudit();
    HeadlessFx.run(list()::requestFocus);
    page(audit, "view");
    select(1);
    if (layout == Layout.FOCUS) {
      Snapshots.save("layout-focus-list", scene);
    }
    for (CommandId id : List.of(CommandId.TOGGLE_SIDEBAR, CommandId.TOGGLE_INSPECTOR)) {
      boolean sidebar = id == CommandId.TOGGLE_SIDEBAR;
      Region drawer = pane(sidebar ? ".sidebar-pane" : ".inspector-pane");
      run(id);
      String name = sidebar ? "sidebar drawer" : "inspector drawer";
      if (layout == Layout.FOCUS) {
        Snapshots.save("layout-focus-" + name.replace(' ', '-'), scene);
      }
      HeadlessFx.run(() -> audit.readNames(name, scene.getRoot()));
      audit.measure(name, scene, () -> drawer);
      audit.walk(name, scene, () -> drawer);
      assertNotEquals(null, drawer(), "the Tab key does not go behind it");
      run(id);
    }
    run(CommandId.SHOW_WEEK);
    // The week goes along lines in the layout with tabs.
    String week = layout == Layout.JOURNAL ? ".week-lines" : ".time-grid";
    HeadlessFx.waitUntil("week", () -> scene.lookup(week) != null && workbench.isComplete());
    if (layout == Layout.PLANNER) {
      awaitList(workbench.column().page().list());
    }
    page(audit, "week");
    openOutline();
    page(audit, "outline");
    run(CommandId.SHOW_DAY_NOTE);
    // A day without an entry: what is beside the note is empty.
    if (layout == Layout.JOURNAL) {
      HeadlessFx.waitUntil(
          "journal",
          () -> workbench.journalView().getScene() != null && workbench.journalView().isReady());
      // What is late or ahead is on today, though nothing is planned on it.
      JournalDay day = fx(() -> workbench.journalView().day().orElseThrow());
      for (NamedPart part : List.of(NamedPart.SCHEDULE, NamedPart.TO_DO)) {
        assertEquals(Optional.empty(), day.part(part));
      }
    } else {
      awaitAnyList(workbench.dayPage().agenda().list());
      assertEquals(0, fx(() -> workbench.dayPage().agenda().list().listProperty().get().size()));
    }
    page(audit, "day note");
    AccessibilityBaseline.check(layout.word(), audit);
  }

  private void page(AccessibilityAudit audit, String name) {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> audit.readNames(name, scene.getRoot()));
    audit.measure(name, scene, scene::getRoot);
    audit.walk(name, scene, scene::getRoot);
  }

  @Test
  void withDenseRowsInFrench() {
    messages = Messages.load(Language.FRENCH);
    files.preferences(
        files
            .read(files.preferencesFile())
            .replace("density = \"comfortable\"", "density = \"compact\""));
    open(Layout.FOCUS);
    select(1);
    Snapshots.save("layout-focus-compact", scene);
    assertEquals(760, boundsOf(list()).getWidth());
  }
}
