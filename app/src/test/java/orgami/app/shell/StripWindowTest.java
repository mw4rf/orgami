package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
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
import orgami.app.calendar.Period;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.DaysSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.note.DiscardSheet;
import orgami.app.note.DrawerSheet;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.EventfulSession;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.testing.Typeface;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.engine.preferences.ViewPreferences.NamedGroup;

/** The window as a narrow column at an edge of the screen. */
@ExtendWith(HeadlessFx.class)
class StripWindowTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  /** Invented, some of them long. */
  private static final String GARDEN =
      """
      #+title: Garden
      * TODO [#A] Order the seeds for the vegetable beds before the end of the season :spring:
      SCHEDULED: <2026-12-02 Wed>
      :PROPERTIES:
      :ID: seeds-1
      :Supplier: The seed house on the old market square
      :END:
      Peas, beans and two kinds of squash.
      ** TODO Compare the prices
      ** DONE Measure the beds
      CLOSED: [2026-12-01 Tue 10:00]
      * TODO Repair the fence
      DEADLINE: <2026-12-04 Fri>
      * TODO Water the plants :house:
      SCHEDULED: <2026-11-30 Mon>
      * Visit of the greenhouse with the neighbours
      <2026-12-02 Wed 09:00-10:30>
      * TODO Call the carpenter about the shed
      SCHEDULED: <2026-12-02 Wed 11:00-11:30>
      * Lunch
      <2026-12-02 Wed 12:30-13:30>
      * Meeting of the garden club in the reading room of the library :club:
      <2026-12-02 Wed 14:00-16:00>
      * Presentation of the plans for the pond
      <2026-12-02 Wed 15:00-16:30>
      * TODO [#B] Sort the photographs of the summer
      * WAIT Answer about the wood
      """;

  private static final String PREFERENCES =
      """
      [notes.daily]
      directory = "days"
      [[todo.sequence]]
      active = ["TODO", "WAIT"]
      done = ["DONE"]
      [[capture.template]]
      name = "Task to be sorted later"
      key = "t"
      target = { file = "garden.org" }
      keyword = "TODO"
      """;

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.today = TODAY;
    files.layout = Optional.empty();
    files.clock = Clock.fixed(Instant.parse("2026-12-02T09:30:00Z"), ZoneOffset.UTC);
  }

  @AfterEach
  void close() {
    hide();
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void hide() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
      window = null;
    }
  }

  /** Writes the garden, and preferences with some lines more in the section of the interface. */
  private void garden(String ui) {
    garden(ui, Typeface.SYSTEM);
  }

  private void garden(String ui, Typeface font) {
    files.write("garden.org", GARDEN);
    files.write(
        "days/2026-12-02.org",
        "#+title: 2026-12-02\n* Morning\nThe ground was frozen, and the birds were at the feeder"
            + " before the sun was up.\n* Evening\n- [ ] Close the greenhouse\n");
    files.preferences(
        font.in(
            "[ui]\n"
                + (ui.contains("layout = ") ? "" : "layout = \"panes\"\n")
                + ui
                + PREFERENCES
                + "[workspace]\nroots = ["
                + TestWorkspace.quoted(files.root())
                + "]"
                + EntryWindow.ALL));
  }

  private static WindowState showing(String view) {
    return showing(new WindowState.ShownView(view));
  }

  private static WindowState showing(WindowState.Shown shown) {
    WindowState normal = WindowState.DEFAULT;
    return new WindowState(
        800,
        600,
        Optional.of(new WindowState.Position(40, 60)),
        normal.fullScreen(),
        normal.panes(),
        normal.sidebarGroups(),
        Optional.of(shown),
        normal.captured(),
        normal.closedEntries(),
        normal.systemEvents(),
        normal.sidebarOrders(),
        normal.entriesColumn(),
        normal.tags());
  }

  /** Opens the window as the application does: with the preferences that the file has. */
  private void open(WindowState state) {
    session = files.session(Optional.empty());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              session.appearance(session.stateProperty().get().preferences()),
              messages,
              new Commands(messages, Map.of()),
              state);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
      window.stage().show();
    });
    scene = fx(() -> window.stage().getScene());
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private void openStrip(double width) {
    open(showing("All"));
    size(width, 900);
    awaitList(list());
  }

  private void size(double width, double height) {
    HeadlessFx.run(() -> {
      window.stage().setWidth(width);
      window.stage().setHeight(height);
    });
    HeadlessFx.waitUntil("size", () -> scene.getWidth() == width && scene.getHeight() == height);
    HeadlessFx.awaitLayout(scene);
  }

  private static <T> T fx(Callable<T> question) {
    return EntryWindow.fx(question);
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

  private Command command(CommandId id) {
    return window.commands().get(id);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !command(id).disabled().get());
    HeadlessFx.run(command(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitShown(String type) {
    HeadlessFx.waitUntil(
        type,
        () ->
            Optional.ofNullable(scene.getRoot().lookup(type)).filter(this::isInSight).isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  private boolean isInSight(Node node) {
    return EntryWindow.isInSight(node);
  }

  private void select(AgendaListView list, String title) {
    HeadlessFx.run(() -> {
      list.requestFocus();
      assertTrue(
          list.select(row ->
              title.isEmpty() ? row.keyword().isPresent() : row.plainTitle().startsWith(title)));
    });
    HeadlessFx.waitUntil("inspector", () -> workbench.inspector().model().isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  private Optional<Node> front(String type) {
    return EntryWindow.all(scene.getRoot())
        .filter(node -> node.getStyleClass().contains(type))
        // The lists of JavaFX have parts of the class of a sheet.
        .filter(node -> !type.equals("sheet") || node.lookup(".sheet-title") != null)
        .findFirst();
  }

  // --- The frame ---------------------------------------------------------------------

  /** The window has the size and the place that it has on the screen, not only those asked for. */
  private void awaitFrame(double x, double y, double width, double height) {
    HeadlessFx.waitUntil(
        "frame",
        () -> {
          Stage stage = window.stage();
          return stage.getX() == x
              && stage.getY() == y
              && stage.getWidth() == width
              && stage.getHeight() == height
              && scene.getWidth() == width;
        });
    HeadlessFx.awaitLayout(scene);
  }

  private void move(double x, double y) {
    HeadlessFx.run(() -> {
      window.stage().setX(x);
      window.stage().setY(y);
    });
    HeadlessFx.waitUntil("place", () -> window.stage().getX() == x && window.stage().getY() == y);
  }

  private void layout(CommandId id) {
    run(id);
    Layout wanted = id == CommandId.LAYOUT_STRIP ? Layout.STRIP : Layout.PANES;
    TestWorkspace.await(session, state -> state.preferences().ui().layout() == wanted);
    HeadlessFx.awaitLayout(scene);
  }

  /** Changes the section of the interface as another editor does. */
  private void change(String before, String after) {
    String text = files.read(files.preferencesFile());
    assertTrue(text.contains(before));
    files.preferences(text.replace(before, after));
    HeadlessFx.run(session::refresh);
  }

  private static void assertFrame(StripFrame wanted, WindowState state) {
    assertEquals(Optional.of(wanted), state.strip());
    assertWide(state);
  }

  private static void assertWide(WindowState state) {
    assertEquals(800, state.width());
    assertEquals(600, state.height());
    assertEquals(Optional.of(new WindowState.Position(40, 60)), state.position());
  }

  /** What the next window is given, through the file that remembers it. */
  private WindowState remembered(WindowState state) {
    try (StateFile file = new StateFile(directory.resolve("state"), Duration.ofHours(1))) {
      file.save(state);
    }
    try (StateFile file = new StateFile(directory.resolve("state"), Duration.ofHours(1))) {
      return file.read();
    }
  }

  @Test
  void eachKindOfWindowKeepsItsOwnSizeAndPlace() {
    garden("");
    open(showing("All"));
    awaitFrame(40, 60, 800, 600);
    assertEquals(Optional.empty(), fx(() -> window.state().strip()));

    layout(CommandId.LAYOUT_STRIP);
    awaitFrame(640, 0, 360, 1000);
    assertFrame(new StripFrame(640, 0, 360, 1000), fx(window::state));
    size(420, 700);
    move(100, 50);
    assertFrame(new StripFrame(100, 50, 420, 700), fx(window::state));

    layout(CommandId.LAYOUT_PANES);
    // Also while the window is on its way.
    assertFrame(new StripFrame(100, 50, 420, 700), fx(window::state));
    awaitFrame(40, 60, 800, 600);
    assertFrame(new StripFrame(100, 50, 420, 700), fx(window::state));
    assertEquals(WindowState.MIN_WIDTH, fx(() -> window.stage().getMinWidth()));

    layout(CommandId.LAYOUT_STRIP);
    awaitFrame(100, 50, 420, 700);
    assertEquals(300, fx(() -> window.stage().getMinWidth()));
    assertEquals(520, fx(() -> window.stage().getMaxWidth()));
  }

  @Test
  void aRestartInTheStripKeepsBothFrames() {
    garden("layout = \"strip\"\n[ui.strip]\nside = \"left\"\n");
    open(showing("All"));
    awaitFrame(0, 0, 360, 1000);
    assertFrame(new StripFrame(0, 0, 360, 1000), fx(window::state));
    size(330, 800);
    move(200, 30);
    WindowState left = remembered(fx(window::state));
    assertFrame(new StripFrame(200, 30, 330, 800), left);
    hide();

    open(left);
    awaitFrame(200, 30, 330, 800);
    assertFrame(new StripFrame(200, 30, 330, 800), fx(window::state));
    layout(CommandId.LAYOUT_PANES);
    awaitFrame(40, 60, 800, 600);
  }

  /** The screen of the last time is not there any more. */
  @Test
  void aStripOutOfSightComesBackToTheEdge() {
    garden("layout = \"strip\"\n");
    WindowState wide = showing("All");
    open(
        new WindowState(
            wide.width(),
            wide.height(),
            wide.position(),
            wide.fullScreen(),
            wide.panes(),
            wide.sidebarGroups(),
            wide.shown(),
            wide.captured(),
            wide.closedEntries(),
            wide.systemEvents(),
            wide.sidebarOrders(),
            wide.entriesColumn(),
            wide.tags(),
            Optional.of(new StripFrame(4000, 200, 340, 600)),
            ColumnWidths.NONE));
    awaitFrame(660, 0, 340, 600);
  }

  @Test
  void theFullScreenIsLeftAndNotEnteredAgain() {
    garden("");
    open(showing("All"));
    run(CommandId.FULL_SCREEN);
    HeadlessFx.waitUntil("full screen", () -> window.stage().isFullScreen());
    layout(CommandId.LAYOUT_STRIP);
    assertFalse(fx(() -> window.stage().isFullScreen()));
    awaitFrame(640, 0, 360, 1000);
    assertWide(fx(window::state));
    layout(CommandId.LAYOUT_PANES);
    awaitFrame(40, 60, 800, 600);
    assertFalse(fx(() -> window.stage().isFullScreen()));
  }

  @Test
  void itIsAboveTheOtherWindowsOnlyAsAStrip() {
    garden("[ui.strip]\non_top = true\n");
    open(showing("All"));
    assertFalse(fx(() -> window.stage().isAlwaysOnTop()));
    layout(CommandId.LAYOUT_STRIP);
    assertTrue(fx(() -> window.stage().isAlwaysOnTop()));
    change("on_top = true", "on_top = false");
    HeadlessFx.waitUntil("below", () -> !window.stage().isAlwaysOnTop());
    change("on_top = false", "on_top = true");
    HeadlessFx.waitUntil("above", () -> window.stage().isAlwaysOnTop());
    layout(CommandId.LAYOUT_PANES);
    assertFalse(fx(() -> window.stage().isAlwaysOnTop()));
  }

  // --- The header ----------------------------------------------------------------------

  private Region region(String type) {
    return fx(() -> (Region) scene.lookup(type));
  }

  private Bounds boundsOf(Node node) {
    return fx(() -> node.localToScene(node.getLayoutBounds()));
  }

  @Test
  void theSearchFieldIsTheSameInItsOwnRow() {
    garden("");
    open(showing("All"));
    TextField field = fx(window::searchField);
    run(CommandId.SEARCH);
    HeadlessFx.run(() -> {
      field.setText("fence");
      field.selectRange(4, 1);
    });
    for (CommandId id : List.of(CommandId.LAYOUT_STRIP, CommandId.LAYOUT_PANES)) {
      layout(id);
      boolean strip = id == CommandId.LAYOUT_STRIP;
      assertSame(field, fx(window::searchField));
      assertSame(scene, fx(field::getScene));
      assertEquals("fence", fx(field::getText));
      assertTrue(fx(field::isFocused));
      assertEquals(4, fx(field::getAnchor));
      assertEquals(1, fx(field::getCaretPosition));
      assertTrue(isInSight(field));
      assertEquals(strip, !isUnder(field, region(".window-header")));
    }
    layout(CommandId.LAYOUT_STRIP);
    HeadlessFx.run(list()::requestFocus);
    run(CommandId.SEARCH);
    assertTrue(fx(field::isFocused));
    // Under the first row, over its whole width.
    awaitFrame(640, 0, 360, 1000);
    assertEquals(12, boundsOf(field).getMinX());
    assertEquals(348, boundsOf(field).getMaxX());
    assertTrue(boundsOf(field).getMinY() >= boundsOf(region(".window-header")).getMaxY());
  }

  private boolean isUnder(Node node, Node above) {
    return fx(() ->
        Stream.iterate(node, one -> one != null, Node::getParent).anyMatch(one -> one == above));
  }

  /** The buttons of the system are at the left or at the right, where there is a title bar. */
  @ParameterizedTest
  @CsvSource({
    "300, FRENCH, 1.0, 0, SYSTEM",
    "300, FRENCH, 1.25, 0, SYSTEM",
    "300, FRENCH, 1.0, 78, SYSTEM",
    "300, FRENCH, 1.25, 78, SYSTEM",
    "360, FRENCH, 1.25, 78, SYSTEM",
    "300, ENGLISH, 1.25, 138, SYSTEM",
    "360, ENGLISH, 1.0, 138, SYSTEM",
    "300, FRENCH, 1.0, 78, WIDE",
    "300, FRENCH, 1.25, 78, WIDE",
    "300, ENGLISH, 1.25, 138, WIDE",
    "360, ENGLISH, 1.0, 138, WIDE"
  })
  void noButtonOfTheHeaderIsCut(
      double width, Language language, double scale, double system, Typeface font) {
    messages = Messages.load(language);
    garden("layout = \"strip\"\nfont_scale = " + scale + "\n", font);
    openStrip(520);
    Region header = region(".window-header");
    // All of them are there in the widest strip.
    Map<String, Double> wanted = widthsOfButtons(header);
    assertEquals(6, wanted.size());
    String today = command(CommandId.GO_TODAY).title();
    List<String> steps =
        Stream.of(CommandId.GO_BACK, CommandId.GO_FORWARD).map(id -> command(id).title()).toList();
    double room = width - system - 24;
    double all = wanted.values().stream().mapToDouble(Math::ceil).sum();
    double withToday = all - steps.stream().mapToDouble(step -> Math.ceil(wanted.get(step))).sum();
    // What the menu has too gives way, and only where it must.
    Set<String> there = new HashSet<>(wanted.keySet());
    if (all > room) {
      there.removeAll(steps);
    }
    if (withToday > room) {
      there.remove(today);
    }
    HeadlessFx.run(() -> header.setStyle("-fx-padding: 8px 12px 0 " + (12 + system) + "px;"));
    HeadlessFx.run(() -> window.stage().setWidth(width + 1));
    HeadlessFx.waitUntil("width", () -> scene.getWidth() == width + 1);
    HeadlessFx.run(() -> window.stage().setWidth(width));
    HeadlessFx.waitUntil("width", () -> scene.getWidth() == width);
    HeadlessFx.awaitLayout(scene);
    List<Button> buttons =
        fx(() ->
            header.getChildrenUnmodifiable().stream()
                .filter(node -> node instanceof Button && node.isVisible())
                .map(Button.class::cast)
                .toList());
    assertEquals(there, widthsOfButtons(header).keySet());
    double after = system + 12;
    for (Button button : buttons) {
      Bounds bounds = boundsOf(button);
      assertTrue(bounds.getMinX() >= after - 0.5, button.getAccessibleText());
      after = bounds.getMaxX();
      assertTrue(after <= width - 11.5, button.getAccessibleText());
      assertTrue(button.getWidth() >= Math.floor(fx(() -> button.prefWidth(-1))));
    }
  }

  /** The buttons that are in sight, by their names, with the width that they need. */
  private static Map<String, Double> widthsOfButtons(Region header) {
    return fx(() ->
        header.getChildrenUnmodifiable().stream()
            .filter(node -> node instanceof Button && node.isVisible())
            .map(Button.class::cast)
            .collect(Collectors.toMap(Button::getAccessibleText, button -> button.prefWidth(-1))));
  }

  // --- What has no room ------------------------------------------------------------------

  private static final List<CommandId> TOO_WIDE =
      List.of(
          CommandId.SHOW_THREE_DAYS,
          CommandId.SHOW_WEEK,
          CommandId.SHOW_MONTH,
          CommandId.SHOW_YEAR,
          CommandId.TOGGLE_ENTRIES_COLUMN,
          CommandId.FULL_SCREEN);

  @ParameterizedTest
  @CsvSource({"ENGLISH, Not in the Strip layout", "FRENCH, Pas dans la disposition Bandeau"})
  void whatHasNoRoomIsRefusedWithTheReason(Language language, String reason) {
    messages = Messages.load(language);
    garden("");
    open(showing("All"));
    run(CommandId.SHOW_DAY);
    for (CommandId id : TOO_WIDE) {
      assertFalse(fx(() -> command(id).disabled().get()), id.action());
    }
    layout(CommandId.LAYOUT_STRIP);
    for (CommandId id : TOO_WIDE) {
      assertTrue(fx(() -> command(id).disabled().get()), id.action());
      assertEquals(Optional.of(reason), fx(() -> command(id).disabledReason()), id.action());
    }
    for (CommandId id : List.of(CommandId.SHOW_DAY, CommandId.SHOW_LIST)) {
      assertFalse(fx(() -> command(id).disabled().get()), id.action());
    }
    layout(CommandId.LAYOUT_PANES);
    for (CommandId id : TOO_WIDE) {
      assertFalse(fx(() -> command(id).disabled().get()), id.action());
    }
  }

  @ParameterizedTest
  @EnumSource(
      value = Period.Kind.class,
      names = {"THREE_DAYS", "WEEK", "MONTH", "YEAR"})
  void aWideCalendarBecomesThatOfItsDay(Period.Kind kind) {
    garden("");
    LocalDate day = LocalDate.of(2026, 12, 9);
    WindowState wide = showing(new WindowState.ShownCalendar(kind, day, TODAY));
    open(wide);
    assertEquals(kind, fx(() -> workbench.calendar().kind()));
    layout(CommandId.LAYOUT_STRIP);
    assertEquals(Period.Kind.DAY, fx(() -> workbench.calendar().kind()));
    assertEquals(day, fx(() -> workbench.calendar().date()));
    hide();
    // The same if the window starts as a strip.
    open(wide);
    assertEquals(Period.Kind.DAY, fx(() -> workbench.calendar().kind()));
    assertEquals(day, fx(() -> workbench.calendar().date()));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theColumnOfEntriesComesBackAsItWas(boolean shown) {
    garden("");
    open(showing("All"));
    run(CommandId.SHOW_WEEK);
    if (shown) {
      run(CommandId.TOGGLE_ENTRIES_COLUMN);
      HeadlessFx.run(() -> workbench.column().page().list().requestFocus());
    }
    assertEquals(shown, isInSight(workbench.column().node()));
    layout(CommandId.LAYOUT_STRIP);
    assertFalse(isInSight(workbench.column().node()));
    assertEquals(shown, remembered(fx(window::state)).entriesColumn());
    assertTrue(fx(() -> isInSight(scene.getFocusOwner())), "the keyboard is somewhere");
    layout(CommandId.LAYOUT_PANES);
    assertEquals(shown, isInSight(workbench.column().node()));
  }

  // --- The drawers ---------------------------------------------------------------------------

  private Button button(CommandId id) {
    return fx(() ->
        EntryWindow.all(scene.lookup(".window-header"))
            .filter(node ->
                node instanceof Button button
                    && command(id).title().equals(button.getAccessibleText()))
            .map(Button.class::cast)
            .findFirst()
            .orElseThrow());
  }

  @ParameterizedTest
  @CsvSource({"TOGGLE_SIDEBAR, .sidebar-pane", "TOGGLE_INSPECTOR, .inspector-pane"})
  void aDrawerTakesTheWholeWidthAndThreeThingsCloseIt(CommandId id, String type) {
    garden("layout = \"strip\"\n");
    openStrip(360);
    PseudoClass pressed = PseudoClass.getPseudoClass("selected");
    for (Runnable closing :
        List.<Runnable>of(
            () -> run(id),
            () -> HeadlessFx.type(KeyCode.ESCAPE),
            () -> HeadlessFx.click(button(id)))) {
      select(list(), "Repair");
      run(id);
      Bounds bounds = boundsOf(region(type));
      assertEquals(0, bounds.getMinX());
      assertEquals(360, bounds.getMaxX());
      assertTrue(fx(() -> button(id).getPseudoClassStates().contains(pressed)));
      closing.run();
      HeadlessFx.awaitLayout(scene);
      assertFalse(region(type).isVisible());
      assertFalse(fx(() -> button(id).getPseudoClassStates().contains(pressed)));
      assertTrue(fx(() -> list().isFocusWithin()));
    }
  }

  /** Nothing of the page would be seen behind the inspector. */
  @Test
  void whatOpensAPageClosesTheInspector() {
    garden("layout = \"strip\"\n");
    openStrip(360);
    select(list(), "Repair");
    run(CommandId.TOGGLE_INSPECTOR);
    run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.waitUntil("editor", () -> isInSight(workbench.notes().node()));
    HeadlessFx.waitUntil("drawer", () -> !region(".inspector-pane").isVisible());
  }

  // --- What is seen -----------------------------------------------------------------------------

  private void page(AccessibilityAudit audit, String name, Supplier<Node> part) {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> audit.readNames(name, scene.getRoot()));
    audit.measure(name, scene, part);
    audit.walk(name, scene, part);
  }

  private void save(String name) {
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("layout-strip-" + name, scene);
  }

  @Test
  void nothingIsWorseThanInAWideWindow() {
    garden("layout = \"strip\"\n");
    openStrip(360);
    AccessibilityAudit audit = new AccessibilityAudit();
    HeadlessFx.run(list()::requestFocus);
    page(audit, "view", scene::getRoot);
    select(list(), "Order");
    save("list");
    for (CommandId id : List.of(CommandId.TOGGLE_SIDEBAR, CommandId.TOGGLE_INSPECTOR)) {
      boolean sidebar = id == CommandId.TOGGLE_SIDEBAR;
      String name = sidebar ? "sidebar drawer" : "inspector drawer";
      Region drawer = region(sidebar ? ".sidebar-pane" : ".inspector-pane");
      run(id);
      save(name.replace(' ', '-'));
      page(audit, name, () -> drawer);
      run(id);
    }
    run(CommandId.SHOW_DAY);
    awaitShown(".time-grid");
    save("day");
    page(audit, "day", scene::getRoot);
    run(CommandId.SHOW_DAY_NOTE);
    HeadlessFx.waitUntil("note", () -> isInSight(workbench.notes().node()));
    awaitList(workbench.dayPage().agenda().list());
    save("day-note");
    page(audit, "day note", scene::getRoot);
    run(CommandId.SEARCH);
    HeadlessFx.run(() -> window.searchField().setText("the"));
    awaitList(workbench.search().list());
    save("search");
    page(audit, "search", scene::getRoot);
    run(CommandId.CAPTURE);
    HeadlessFx.waitUntil("sheet", () -> workbench.captures().sheet() != null);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(
        () -> workbench.captures().sheet().title().setText("Ask for the key of the garden gate"));
    HeadlessFx.waitUntil("lines", () -> !workbench.captures().sheet().lines().lines().isEmpty());
    save("capture");
    page(audit, "capture", () -> workbench.captures().sheet());
    AccessibilityBaseline.check("strip", audit);
  }

  @ParameterizedTest
  @EnumSource
  void theNarrowestInFrench(Typeface font) {
    messages = Messages.load(Language.FRENCH);
    garden("layout = \"strip\"\n", font);
    openStrip(300);
    select(list(), "Order");
    save(font == Typeface.WIDE ? "narrow-fr-wide-font" : "narrow-fr");
    assertEquals(300, boundsOf(list()).getWidth());
  }

  // --- The walk ------------------------------------------------------------------

  private final SortedSet<String> wide = new TreeSet<>();

  private void look(String page) {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> readWidths(page, scene.getRoot()));
  }

  /** A name may take several lines where the button lets it; then all of them are there. */
  private static boolean isCut(ButtonBase button) {
    return button.getWidth() < button.prefWidth(-1) - 0.01
        && (!button.isWrapText()
            || button.getHeight() < button.prefHeight(button.getWidth()) - 0.01);
  }

  private void readWidths(String page, Node node) {
    // The lists have some nodes of no size that they measure with.
    if (!node.isVisible() || node instanceof Region region && region.getWidth() == 0) {
      return;
    }
    Bounds bounds = node.localToScene(node.getLayoutBounds());
    if (node instanceof ButtonBase button
        && !(node instanceof Hyperlink)
        && button.isManaged()
        && isCut(button)) {
      wide.add(
          page
              + " | cut: "
              + button.getText()
              + button.getStyleClass()
              + " "
              + button.getWidth()
              + " of "
              + button.prefWidth(-1));
    }
    if (bounds.getWidth() > 0
        && (bounds.getMinX() < -1 || bounds.getMaxX() > scene.getWidth() + 1)) {
      wide.add(
          page
              + " | "
              + node.getClass().getSimpleName()
              + node.getStyleClass()
              + " | "
              + Math.round(bounds.getMinX())
              + " to "
              + Math.round(bounds.getMaxX()));
    }
    // What does not fit in a field is cut by the field.
    if (node instanceof Parent parent && !(node instanceof TextField)) {
      parent.getChildrenUnmodifiable().forEach(child -> readWidths(page, child));
    }
  }

  private void sheet(String name, String type, Runnable opening) {
    opening.run();
    HeadlessFx.waitUntil(name, () -> front(type).isPresent());
    look(name);
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil(name + " closes", () -> front(type).isEmpty());
  }

  private void put(Function<Runnable, Node> maker) {
    HeadlessFx.run(() -> {
      Node[] sheet = new Node[1];
      sheet[0] = maker.apply(() -> window.sheets().close(sheet[0]));
      window.sheets().open(sheet[0]);
    });
  }

  @ParameterizedTest
  @CsvSource({
    "300, FRENCH, SYSTEM",
    "360, ENGLISH, SYSTEM",
    "300, FRENCH, WIDE",
    "300, ENGLISH, WIDE"
  })
  void nothingIsWiderThanTheWindow(double width, Language language, Typeface font)
      throws Exception {
    messages = Messages.load(language);
    try (EventfulSession second = new EventfulSession(files)) {
      second.withSecondSample();
      files.preferences(
          font.in(files.read(files.preferencesFile()))
              .replace("[ui]\n", "[ui]\nlayout = \"strip\"\n"));
      files.withoutSpan();
      open(showing("All"));
      size(width, 900);
      HeadlessFx.waitUntil(
          "list", () -> list().statusProperty().get() == AgendaListView.Status.READY);
      look("view");
      run(CommandId.SHOW_DAY);
      awaitShown(".time-grid");
      look("day");
      run(CommandId.SHOW_LIST);
      look("days");
      run(CommandId.SHOW_DIAGNOSTICS);
      look("diagnostics");
      run(CommandId.SEARCH);
      HeadlessFx.run(() -> window.searchField().setText("todo:"));
      HeadlessFx.awaitLayout(scene);
      look("search refused");
      HeadlessFx.run(() -> window.searchField().setText("done or not done"));
      awaitList(workbench.search().list());
      look("search");
      run(CommandId.SAVE_SEARCH);
      look("search saving");
      HeadlessFx.type(KeyCode.ESCAPE);
      HeadlessFx.run(() -> workbench.search().groupBy(NamedGroup.CATEGORY));
      awaitList(workbench.search().list());
      look("search by category");
      run(CommandId.SHOW_DAY_NOTE);
      look("day note");
      Path file =
          fx(() -> session.stateProperty().get().content().listedFiles().getFirst().file().path());
      HeadlessFx.run(() -> workbench.openFile(file));
      AgendaListView outline = workbench.outline().outline().list();
      awaitList(outline);
      run(CommandId.UNFOLD_ALL);
      select(outline, "");
      look("outline");
      run(CommandId.FILTER_BY_TAG);
      look("filter");
      HeadlessFx.type(KeyCode.ESCAPE);
      for (CommandId id : List.of(CommandId.TOGGLE_SIDEBAR, CommandId.TOGGLE_INSPECTOR)) {
        select(outline, "");
        run(id);
        look(id.action());
        run(id);
      }
      for (CommandId id : List.of(CommandId.TAGS, CommandId.SET_STATE, CommandId.SET_PROPERTY)) {
        select(outline, "");
        run(id);
        look(id.action());
        HeadlessFx.type(KeyCode.ESCAPE);
        HeadlessFx.type(KeyCode.ESCAPE);
        HeadlessFx.awaitLayout(scene);
      }
      HeadlessFx.run(outline::requestFocus);
      HeadlessFx.typeShortcut(KeyCode.A);
      HeadlessFx.waitUntil("form", () -> workbench.inspector().several().isPresent());
      run(CommandId.TOGGLE_INSPECTOR);
      look("several entries");
      run(CommandId.TOGGLE_INSPECTOR);
      select(outline, "");
      sheet("palette", "palette", () -> run(CommandId.PALETTE));
      sheet("note sheet", "sheet", () -> run(CommandId.ADD_NOTE));
      sheet("capture sheet", "sheet", () -> run(CommandId.CAPTURE));
      sheet("date popover", "date-popover", () -> run(CommandId.DEADLINE));
      sheet("refile sheet", "sheet", () -> run(CommandId.REFILE));
      sheet("delete sheet", "sheet", () -> run(CommandId.DELETE_ENTRY));
      sheet("requirements sheet", "sheet", () -> run(CommandId.MARK_DONE));
      sheet("reminder sheet", "sheet", () -> run(CommandId.SHOW_REMINDERS));
      sheet("about sheet", "sheet", () -> run(CommandId.ABOUT));
      for (CommandId id :
          List.of(
              CommandId.RENAME_TAG,
              CommandId.MERGE_TAG,
              CommandId.REMOVE_TAG,
              CommandId.RENAME_KEYWORD,
              CommandId.NEW_NOTE,
              CommandId.ADD_TO_DAILY_NOTE)) {
        sheet(id.action() + " sheet", "sheet", () -> run(id));
      }
      sheet(
          "sheet of days",
          "sheet",
          () ->
              put(close ->
                  new DaysSheet(messages, files.today, Optional.empty(), _ -> close.run())));
      sheet(
          "drawer sheet", "sheet", () -> put(close -> new DrawerSheet(messages, _ -> close.run())));
      sheet(
          "discard sheet",
          "sheet",
          () -> put(close -> new DiscardSheet(messages, "About", "Reason", _ -> close.run())));
      HeadlessFx.run(session::synchronise);
      HeadlessFx.waitUntil("sync", () -> !session.syncProperty().get().records().isEmpty());
      sheet("sync log", "sheet", () -> run(CommandId.SHOW_SYNC_LOG));
      run(CommandId.CLOCK_IN);
      HeadlessFx.waitUntil(
          "last change", () -> !command(CommandId.SHOW_LAST_CHANGE).disabled().get());
      HeadlessFx.waitUntil("clock", () -> !command(CommandId.CLOCK_OUT).disabled().get());
      look("clock");
      HeadlessFx.run(
          () -> assertTrue(outline.select(row -> row.plainTitle().equals("Extension ladder"))));
      sheet("running clock sheet", "sheet", () -> run(CommandId.CLOCK_IN));
      select(outline, "");
      sheet("last change", "sheet", () -> run(CommandId.SHOW_LAST_CHANGE));
      sheet("backup sheet", "sheet", () -> run(CommandId.SHOW_BACKUPS));
      HeadlessFx.run(() -> {
        for (Banner.Tone tone : Banner.Tone.values()) {
          window
              .banners()
              .show(
                  new Banner(
                      tone,
                      Banner.Subject.of(Banner.Subject.Kind.values()[tone.ordinal()]),
                      "A title that is rather long for a window " + tone,
                      "A text that explains what has happened and what can be done",
                      List.of(
                          new Banner.Action("Show the Last Change", () -> {}),
                          new Banner.Action("Try Again", () -> {}))));
        }
      });
      look("banners");
      select(outline, "");
      run(CommandId.OPEN_IN_EDITOR);
      HeadlessFx.waitUntil("editor", () -> workbench.notes().node().getScene() != null);
      look("editor");
      sheet("link sheet", "sheet", () -> run(CommandId.INSERT_LINK));
      run(CommandId.INSERT_TIMESTAMP);
      look("timestamp popover");
      HeadlessFx.type(KeyCode.ESCAPE);
    }
    assertEquals("", String.join("\n", wide));
  }
}
