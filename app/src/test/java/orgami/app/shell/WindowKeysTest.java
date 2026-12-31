package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.Region;
import javafx.stage.PopupWindow;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.calendar.Period;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ClockIndicator;
import orgami.app.controls.ThreePanes;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.ListItem.BodyLine;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarItem.Section;
import orgami.app.model.SidebarModel.Row;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.InspectorPane;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.report.DurationStyle;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * The keys of the preferences on the window, its sidebar, its inspector and the outline. What the
 * window does without them is in the tests of each part.
 */
@ExtendWith(HeadlessFx.class)
class WindowKeysTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  /** Invented. */
  private static final String HOUSE =
      """
      #+category: house
      * TODO [#A] Mend the gate :garden:
      SCHEDULED: <2026-12-03 Thu>
      :PROPERTIES:
      :Colour: green
      :END:
      The hinge is loose.
      The latch too.
      A third line.
      A fourth line.
      * TODO Paint the door
      * TODO Water the plants :garden:
      """;

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    files.clock = Clock.fixed(Instant.parse("2026-12-02T09:40:00Z"), ZoneOffset.UTC);
    files.write("house.org", HOUSE);
    files.write("attic.org", "#+category: attic\n* TODO Look for the lamp\n");
    files.write("days/2026-12-02.org", "#+title: 2026-12-02\nFrost.\n");
    files.write("notes/pond.org", "#+title: The pond\n* Shape\nLong.\n");
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  /** Writes the preferences; the keys are those of the table {@code ui}, or with their table. */
  private void write(String... keys) {
    StringBuilder text = new StringBuilder();
    for (String key : keys) {
      text.append("ui.").append(key).append('\n');
    }
    files.preferences(
        text
            + "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n"
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
  }

  private void open(Optional<WindowState.Shown> last, double width) {
    WindowState first = WindowState.DEFAULT;
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              new WindowState(
                  first.width(),
                  first.height(),
                  first.position(),
                  first.fullScreen(),
                  first.panes(),
                  first.sidebarGroups(),
                  last,
                  first.captured(),
                  first.closedEntries(),
                  first.systemEvents(),
                  first.sidebarOrders(),
                  first.entriesColumn(),
                  first.tags()));
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), width, 800);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private void open(String... keys) {
    write(keys);
    open(Optional.empty(), 1000);
  }

  /** Changes the file while the window is open, and waits until it is read. */
  private void change(Predicate<Preferences> read, String... keys) {
    write(keys);
    HeadlessFx.run(session::refresh);
    TestWorkspace.await(session, state -> read.test(state.preferences()));
    HeadlessFx.awaitLayout(scene);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private static boolean isInSight(Node node) {
    return node != null && node.getScene() != null && EntryWindow.isInSight(node);
  }

  private boolean isShown(String type) {
    return fx(() -> isInSight(scene.lookup(type)));
  }

  /** The words of the buttons for the views, above the page or in the title bar. */
  private List<String> views(String type) {
    return fx(() ->
        EntryWindow.all(scene.lookup(type))
            .filter(node -> node instanceof ToggleButton && EntryWindow.isInSight(node))
            .map(node -> ((ToggleButton) node).getText())
            .toList());
  }

  private List<String> tabs() {
    return fx(() ->
        ((TopBar) scene.lookup(".top-bar")).tabButtons().stream().map(Labeled::getText).toList());
  }

  private double x(String type) {
    return fx(() -> {
      Node node = scene.lookup(type);
      return node.localToScene(node.getLayoutBounds()).getMinX();
    });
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

  private void showAll() {
    HeadlessFx.run(() ->
        window.paletteItems().stream()
            .filter(item -> item.title().equals(messages.text("palette.view", "All")))
            .findFirst()
            .orElseThrow()
            .action()
            .run());
    awaitList(workbench.list().list());
  }

  private void select(String title) {
    HeadlessFx.run(
        () -> assertTrue(workbench.list().list().select(row -> row.plainTitle().equals(title))));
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

  // --- The first page ------------------------------------------------------------

  /** Returns the page that the window has at its start. */
  private String page() {
    if (isShown(".top-bar") && fx(() -> isInSight(workbench.journalView()))) {
      return "journal " + fx(() -> ((Label) scene.lookup(".day-column-number")).getText());
    }
    if (fx(() -> isInSight(workbench.calendar().node()))) {
      return "calendar "
          + fx(() -> workbench.calendar().kind() + " " + workbench.calendar().date());
    }
    if (fx(() -> isInSight(workbench.wikiView()))) {
      return "wiki "
          + fx(() -> workbench.wikiView().file().map(file -> file.getFileName() + "").orElse(""));
    }
    if (fx(() -> isInSight(workbench.outline().outline()))) {
      return "outline";
    }
    return fx(() -> isInSight(workbench.list().node())) ? "view " + title() : "day note";
  }

  private String title() {
    return fx(() -> window.stage().getTitle());
  }

  @ParameterizedTest
  @CsvSource({
    // What the layout begins with, whatever was shown last.
    "layout,     journal, journal 2",
    "layout,     planner, calendar DAY 2026-12-02",
    "layout,     panes,   calendar MONTH 2026-11-10",
    "last,       journal, calendar MONTH 2026-11-10",
    "last,       planner, calendar MONTH 2026-11-10",
    "last,       panes,   calendar MONTH 2026-11-10",
    "journal,    journal, journal 2",
    "journal,    panes,   day note",
    "calendar,   journal, calendar MONTH 2026-12-02",
    "calendar,   panes,   calendar MONTH 2026-12-02",
    "first-view, journal, view",
    "first-view, panes,   view",
  })
  void theWindowOpensOnTheFirstPageThatIsWanted(String start, String layout, String expected) {
    write("start_page = \"" + start + "\"", "layout = \"" + layout + "\"");
    open(
        Optional.of(
            new WindowState.ShownCalendar(Period.Kind.MONTH, LocalDate.of(2026, 11, 10), TODAY)),
        1000);
    HeadlessFx.waitUntil(expected, () -> page().startsWith(expected));
  }

  /** With nothing remembered, the calendar has the span that the agenda begins with. */
  @Test
  void theFirstCalendarHasTheSpanOfTheAgenda() {
    open("start_page = \"calendar\"");
    HeadlessFx.waitUntil("week", () -> page().equals("calendar WEEK 2026-12-02"));
  }

  /** The pages of the tabs are remembered only for the one who starts with the last page. */
  @Test
  void theLastPageMayBeThatOfATab() {
    open("start_page = \"last\"");
    HeadlessFx.run(() -> workbench.openFile(files.root().resolve("notes/pond.org")));
    run(CommandId.SHOW_WIKI);
    HeadlessFx.waitUntil("wiki", () -> page().equals("wiki pond.org"));
    var wiki = fx(() -> window.shownProperty().get());
    assertEquals(
        Optional.of(new WindowState.ShownFile(files.root().resolve("notes/pond.org"))), wiki);
    run(CommandId.SHOW_JOURNAL);
    HeadlessFx.waitUntil("journal", () -> page().equals("journal 2"));
    assertEquals(
        Optional.of(new WindowState.ShownNote(TODAY, TODAY)),
        fx(() -> window.shownProperty().get()));
    HeadlessFx.run(window.stage()::hide);
    open(Optional.of(new WindowState.ShownNote(LocalDate.of(2026, 11, 28), TODAY)), 1000);
    HeadlessFx.waitUntil("day", () -> page().equals("journal 28"));
  }

  // --- The parts of the window ------------------------------------------------------

  @Test
  void theTabsAreThoseThatAreWantedInTheirOrder() {
    open("tabs = [\"wiki\", \"journal\"]");
    assertEquals(List.of("Wiki", "Journal"), tabs());
    run(CommandId.SHOW_AGENDA);
    HeadlessFx.waitUntil("a page without a tab", () -> page().startsWith("calendar"));
    assertTrue(
        fx(() ->
            ((TopBar) scene.lookup(".top-bar"))
                .tabButtons().stream().noneMatch(ToggleButton::isSelected)));
    change(read -> read.ui().tabs().size() == 1, "tabs = [\"agenda\"]");
    assertEquals(List.of("Agenda"), tabs());
    assertEquals(
        1,
        fx(() ->
            EntryWindow.all(scene.lookup(".top-bar"))
                .filter(node ->
                    node instanceof ToggleButton button
                        && List.of("Journal", "Agenda", "Wiki").contains(button.getText()))
                .count()));
    change(read -> read.ui().tabs().size() == 3);
    assertEquals(List.of("Journal", "Agenda", "Wiki"), tabs());
  }

  @Test
  void theViewsAboveThePageAreThoseThatAreWanted() {
    String panes = "layout = \"panes\"";
    open(panes);
    assertEquals(List.of("Day", "Week", "Month", "Year", "List", "Note"), views(".view-switcher"));
    change(
        read -> read.ui().headerViews().size() == 3,
        panes,
        "header_views = [\"day-note\", \"list\", \"week\"]");
    assertEquals(List.of("Week", "List", "Note"), views(".view-switcher"));
    change(read -> read.ui().headerViews().isEmpty(), panes, "header_views = []");
    assertFalse(isShown(".view-switcher"));
    run(CommandId.SHOW_YEAR);
    HeadlessFx.waitUntil("year", () -> page().startsWith("calendar YEAR"));

    change(read -> read.ui().headerViews().size() == 6);
    run(CommandId.SHOW_AGENDA);
    HeadlessFx.waitUntil("head", () -> isShown(".page-views"));
    assertEquals(List.of("Day", "Week", "Month"), views(".page-head"));
    change(read -> read.ui().headerViews().size() == 2, "header_views = [\"day\", \"year\"]");
    assertEquals(List.of("Day"), views(".page-head"));
    change(read -> read.ui().headerViews().size() == 1, "header_views = [\"year\"]");
    assertEquals(List.of(), views(".page-head"));
  }

  @Test
  void theLineUnderThePageHasWhatIsWanted() {
    open();
    HeadlessFx.waitUntil("file", () -> isShown(".status-file"));
    HeadlessFx.waitUntil("text", () -> isShown(".status-text"));
    Predicate<String> says =
        text ->
            fx(() ->
                EntryWindow.all(scene.lookup(".status-bar"))
                    .anyMatch(node ->
                        node instanceof Labeled label
                            && EntryWindow.isInSight(node)
                            && label.getText() != null
                            && label.getText().contains(text)));
    assertTrue(says.test("files"));

    change(read -> read.ui().statusItems().size() == 1, "status_items = [\"counts\"]");
    assertFalse(isShown(".status-file"));
    assertFalse(isShown(".status-text"));
    assertTrue(says.test("files"));
    change(
        read -> read.ui().statusItems().size() == 2, "status_items = [\"text-state\", \"file\"]");
    assertTrue(isShown(".status-file"));
    assertTrue(isShown(".status-text"));
    assertFalse(says.test("files"));

    change(read -> read.ui().statusItems().isEmpty(), "status_items = []");
    assertFalse(isShown(".status-file"));
    // Nothing there is left to the keyboard or to a screen reader.
    assertEquals(
        List.of(),
        fx(() ->
            EntryWindow.all(scene.lookup(".status-bar"))
                .filter(node -> node.isFocusTraversable() && EntryWindow.isInSight(node))
                .toList()));

    // What the user must know is no item.
    change(
        read -> read.ui().statusItems().isEmpty() && read.ui().density() != null,
        "status_items = []",
        "theme = \"x\"");
    HeadlessFx.waitUntil("problem", () -> isShown(".status-notice"));
  }

  @Test
  void theZoomTheClockAndTheSynchronisationAreItems() {
    StatusBar bar =
        HeadlessFx.call(() -> new StatusBar(messages, new Commands(messages, Map.of())));
    Region sync = new Region();
    Region other = new Region();
    HeadlessFx.run(() -> {
      bar.add(sync, Optional.of(InterfacePreferences.StatusItem.SYNC));
      bar.add(other, Optional.empty());
      bar.showZoom(OptionalDouble.of(1));
      int all = bar.getChildren().size();
      assertTrue(bar.getChildren().indexOf(sync) < bar.getChildren().indexOf(other));

      bar.setItems(List.of(InterfacePreferences.StatusItem.ZOOM));
      assertEquals(all - 1, bar.getChildren().size());
      assertFalse(bar.getChildren().contains(sync));
      assertTrue(bar.getChildren().contains(other));
      bar.setItems(List.of(InterfacePreferences.StatusItem.SYNC));
      assertEquals(all - 1, bar.getChildren().size());
      assertTrue(bar.getChildren().contains(sync));

      ClockIndicator clock =
          new ClockIndicator(
              messages, () -> TODAY.atTime(9, 40), () -> DurationStyle.HOURS, _ -> {}, _ -> {});
      bar.setClock(clock);
      assertFalse(bar.getChildren().contains(clock));
      bar.setItems(List.of(InterfacePreferences.StatusItem.CLOCK));
      assertTrue(bar.getChildren().contains(clock));
      assertFalse(bar.getChildren().contains(sync));

      // That a text is not in its file is said whatever is wanted.
      bar.setPaged(true);
      bar.setItems(List.of());
      bar.showText(TextState.SAVED);
      int without = bar.getChildren().size();
      bar.showText(new TextState(TextState.Kind.NOT_SAVED, "Why"));
      assertEquals(without + 1, bar.getChildren().size());

      bar.setItems(List.of(InterfacePreferences.StatusItem.values()));
      assertTrue(
          bar.getChildren().indexOf(sync) < bar.getChildren().indexOf(other), "the same order");
    });
  }

  @Test
  void thePageOfTheLayoutFocusHasTheWidthThatIsWanted() {
    open("layout = \"focus\"", "focus_width = 500");
    showAll();
    assertEquals(500, width());
    change(
        read -> read.ui().focusWidth() == 700,
        "layout = \"focus\"",
        "focus_width = 700",
        "font_scale = 1.2");
    assertEquals(840, width());
  }

  /** The width that the page has in the window. */
  private double width() {
    return fx(() -> ((Region) workbench.list().node()).getWidth());
  }

  @Test
  void anInformationStaysAsLongAsIsWanted() throws Exception {
    open("notices_seconds = 1");
    show(Banner.Tone.INFORMATION, "Gone");
    show(Banner.Tone.WARNING, "Stays");
    HeadlessFx.waitUntil("read", () -> banners().equals(List.of("Stays")));
    show(Banner.Tone.INFORMATION, "Kept");
    // One that is there when the preferences change follows them.
    change(read -> read.ui().noticesSeconds() == 0, "notices_seconds = 0");
    Thread.sleep(1500);
    assertTrue(banners().contains("Kept"));
    change(read -> read.ui().noticesSeconds() == 1, "notices_seconds = 1");
    HeadlessFx.waitUntil("read", () -> banners().equals(List.of("Stays")));
  }

  private void show(Banner.Tone tone, String title) {
    HeadlessFx.run(() ->
        window
            .banners()
            .show(
                new Banner(
                    tone,
                    new Banner.Subject(Banner.Subject.Kind.WRITE, Optional.empty(), title),
                    title,
                    "Why",
                    List.of())));
  }

  private List<String> banners() {
    return fx(() -> window.banners().banners().stream().map(Banner::title).toList());
  }

  // --- The sidebar --------------------------------------------------------------------

  private List<Row> lines(Section section) {
    return fx(() -> {
      List<Row> rows = workbench.sidebar().rows();
      int start = rows.stream().map(Row::key).toList().indexOf(section);
      return start < 0
          ? List.of()
          : rows.stream()
              .skip(start + 1)
              .takeWhile(row -> !(row.key() instanceof Section))
              .toList();
    });
  }

  private List<String> labels(Section section) {
    return lines(section).stream().map(Row::label).toList();
  }

  @Test
  void theSidebarHasTheNumbersAndTheOrderThatAreWanted() {
    String panes = "layout = \"panes\"";
    open(panes);
    HeadlessFx.waitUntil("categories", () -> !lines(Section.CATEGORIES).isEmpty());
    List<String> byName = labels(Section.CATEGORIES);
    assertTrue(byName.indexOf("attic") < byName.indexOf("house"));
    assertTrue(lines(Section.CATEGORIES).stream().noneMatch(row -> row.count().isEmpty()));

    change(
        read -> !read.ui().sidebar().showCounts(),
        panes,
        "sidebar.show_counts = false",
        "sidebar.categories_order = \"count\"");
    HeadlessFx.waitUntil(
        "without numbers",
        () -> fx(() -> workbench.sidebar().rows()).stream().allMatch(row -> row.count().isEmpty()));
    assertEquals("house", labels(Section.CATEGORIES).getFirst());
  }

  @Test
  void aSmallerNumberOfFilesOpenedLastForgetsNone() {
    String panes = "layout = \"panes\"";
    for (int i = 0; i < 15; i++) {
      files.write("more/f" + (char) ('a' + i) + ".org", "* One\n");
    }
    open(panes, "sidebar.recent_count = 12");
    IntStream.range(0, 15).forEach(i -> openFile("more/f" + (char) ('a' + i) + ".org"));
    HeadlessFx.waitUntil("twelve", () -> lines(Section.RECENT).size() == 12);
    List<String> all = labels(Section.RECENT);

    change(read -> read.ui().sidebar().recentCount() == 2, panes, "sidebar.recent_count = 2");
    HeadlessFx.waitUntil("two", () -> labels(Section.RECENT).equals(all.subList(0, 2)));
    change(read -> read.ui().sidebar().recentCount() == 0, panes, "sidebar.recent_count = 0");
    HeadlessFx.waitUntil("none", () -> lines(Section.RECENT).isEmpty());
    // Another one is remembered before them, which are all there still.
    openFile("house.org");
    change(read -> read.ui().sidebar().recentCount() == 12, panes, "sidebar.recent_count = 12");
    HeadlessFx.waitUntil("twelve again", () -> lines(Section.RECENT).size() == 12);
    assertEquals(all.subList(0, 11), labels(Section.RECENT).subList(1, 12));
  }

  private void openFile(String name) {
    HeadlessFx.run(() -> workbench.openFile(files.root().resolve(name)));
    awaitList(workbench.outline().outline().list());
  }

  @Test
  void theSidebarIsAtTheSideThatIsWanted() {
    String panes = "layout = \"panes\"";
    open(panes, "sidebar.side = \"right\"");
    run(CommandId.TOGGLE_INSPECTOR);
    if (!isShown(".inspector-pane")) {
      run(CommandId.TOGGLE_INSPECTOR);
    }
    assertEquals(0, x(".inspector-pane"));
    assertTrue(x(".inspector-pane") < x(".content-pane"));
    assertTrue(x(".content-pane") < x(".sidebar-pane"));
    // The keyboard goes from the left to the right.
    List<Node> parts =
        fx(() ->
            List.copyOf(((ThreePanes) scene.lookup(".three-panes")).getChildrenUnmodifiable()));
    assertTrue(
        parts.indexOf(scene.lookup(".inspector-pane"))
            < parts.indexOf(scene.lookup(".sidebar-pane")));
    // The edge between them follows the pointer.
    Node divider = parts.get(parts.indexOf(scene.lookup(".sidebar-pane")) - 1);
    double edge = x(".sidebar-pane");
    HeadlessFx.drag(divider, -40, 0);
    HeadlessFx.awaitLayout(scene);
    assertEquals(edge - 40, x(".sidebar-pane"), 1);
    // So are the buttons in the title bar.
    assertTrue(
        button(CommandId.TOGGLE_INSPECTOR) < button(CommandId.GO_BACK)
            && button(CommandId.CAPTURE) < button(CommandId.TOGGLE_SIDEBAR));

    change(
        read -> read.ui().sidebar().side().word().equals("left"), panes, "sidebar.side = \"left\"");
    assertEquals(0, x(".sidebar-pane"));
    assertTrue(x(".content-pane") < x(".inspector-pane"));
    assertTrue(
        button(CommandId.TOGGLE_SIDEBAR) < button(CommandId.GO_BACK)
            && button(CommandId.CAPTURE) < button(CommandId.TOGGLE_INSPECTOR));
  }

  private double button(CommandId id) {
    return fx(() ->
        EntryWindow.all(scene.lookup(".window-header"))
            .filter(node ->
                node instanceof Labeled
                    && window.commands().get(id).title().equals(node.getAccessibleText()))
            .findFirst()
            .orElseThrow()
            .localToScene(0, 0)
            .getX());
  }

  @ParameterizedTest
  @CsvSource({"layout, true", "right, true", "left, false"})
  void theDrawerOfTheSidebarComesFromTheSideThatIsWanted(String side, boolean right) {
    open("sidebar.side = \"" + side + "\"");
    run(CommandId.TOGGLE_SIDEBAR);
    assertTrue(isShown(".sidebar-pane"));
    assertEquals(right, x(".sidebar-pane") > 0);
    double before = fx(() -> ((Region) scene.lookup(".sidebar-pane")).getWidth());
    List<Node> parts =
        fx(() ->
            List.copyOf(((ThreePanes) scene.lookup(".three-panes")).getChildrenUnmodifiable()));
    HeadlessFx.drag(
        parts.get(parts.indexOf(scene.lookup(".sidebar-pane")) + 1), right ? -30 : 30, 0);
    HeadlessFx.awaitLayout(scene);
    assertEquals(before + 30, fx(() -> ((Region) scene.lookup(".sidebar-pane")).getWidth()), 1);
  }

  @ParameterizedTest
  @CsvSource({
    "'\"entries\", \"notes\"', true, true",
    "'\"entries\"', true, false",
    "'\"notes\"', false, true",
    "'', false, false",
  })
  void theSmallMonthHasTheMarksThatAreWanted(String marks, boolean entries, boolean notes) {
    open("layout = \"panes\"", "sidebar.month_marks = []");
    change(
        read -> read.ui().sidebar().monthMarks().size() == (entries ? 1 : 0) + (notes ? 1 : 0),
        "layout = \"panes\"",
        "sidebar.month_marks = [" + marks + "]");
    HeadlessFx.waitUntil("dots", () -> isMarked(".day-dot") == entries);
    HeadlessFx.waitUntil("corners", () -> isMarked(".day-corner") == notes);
    HeadlessFx.awaitLayout(scene);
    assertEquals(entries, isMarked(".day-dot"));
    assertEquals(notes, isMarked(".day-corner"));
  }

  private boolean isMarked(String type) {
    return fx(() -> scene.getRoot().lookupAll(type).stream().anyMatch(Node::isVisible));
  }

  // --- The inspector --------------------------------------------------------------------

  /** The names of the fields and the titles of the parts, from the top to the bottom. */
  private List<String> parts() {
    return fx(() ->
        EntryWindow.all(scene.lookup(".inspector-form"))
            .filter(node ->
                node instanceof Label
                    && (node.getStyleClass().contains("field-name")
                        || node.getStyleClass().contains("inspector-section"))
                    && EntryWindow.isInSight(node))
            .map(node -> ((Label) node).getText())
            .toList());
  }

  private String[] inspector(String... keys) {
    return Stream.concat(Stream.of("layout = \"panes\""), Stream.of(keys)).toArray(String[]::new);
  }

  private void openInspector(String... keys) {
    write(inspector(keys));
    open(Optional.empty(), 1000);
    showAll();
    if (!isShown(".inspector-pane")) {
      run(CommandId.TOGGLE_INSPECTOR);
    }
  }

  @Test
  void theInspectorHasThePartsThatAreWantedInTheirOrder() {
    openInspector("inspector.sections = [\"tags\", \"state\"]");
    select("Mend the gate");
    assertEquals(List.of("Tags", "State"), parts());
    assertTrue(isShown(".title-field"), "the title always shows");

    change(
        read -> read.ui().inspector().sections().size() == 3,
        inspector("inspector.sections = [\"properties\", \"dates\", \"priority\"]"));
    HeadlessFx.waitUntil("parts", () -> !parts().contains("State"));
    List<String> parts = parts();
    assertEquals("Properties", parts.getFirst());
    assertEquals("Priority", parts.getLast());
    assertEquals(
        List.of("Scheduled", "Deadline"), parts.subList(parts.size() - 3, parts.size() - 1));

    change(
        read -> read.ui().inspector().sections().isEmpty(), inspector("inspector.sections = []"));
    HeadlessFx.waitUntil("nothing", () -> parts().isEmpty());
  }

  /** The command does what its name says, on a part that is there for this entry only. */
  @Test
  void aCommandBringsAPartBackForOneEntry() {
    openInspector("inspector.sections = [\"tags\"]");
    select("Mend the gate");
    HeadlessFx.run(() -> workbench.inspector().open(InspectorPane.Field.STATE));
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of("State", "Tags"), parts());
    assertTrue(fx(() -> workbench.inspector().dateField(PlanningKeyword.SCHEDULED).isEmpty()));
    HeadlessFx.run(() ->
        List.copyOf(Window.getWindows()).stream()
            .filter(PopupWindow.class::isInstance)
            .forEach(Window::hide));
    select("Paint the door");
    assertEquals(List.of("Tags"), parts());
  }

  @Test
  void theInspectorOfSeveralEntriesHasTheSameParts() {
    openInspector("inspector.sections = [\"tags\", \"clock\", \"state\"]");
    HeadlessFx.run(() -> {
      workbench.list().list().requestFocus();
      workbench.list().list().select(row -> true);
    });
    HeadlessFx.waitUntil("several", () -> parts().equals(List.of("Tags", "State")));
  }

  @Test
  void theSourceOfTheEntryIsOpenIfItIsWanted() {
    openInspector("inspector.show_source = true");
    select("Mend the gate");
    assertTrue(isShown(".source-text"));
    change(read -> !read.ui().inspector().showSource(), inspector("inspector.show_source = false"));
    HeadlessFx.waitUntil("closed", () -> !isShown(".source-text"));
    select("Paint the door");
    assertFalse(isShown(".source-text"));
  }

  // --- The outline ------------------------------------------------------------------------

  /** Returns how many lines of the text of the first entry the outline has. */
  private int bodyLines() {
    return fx(() ->
        (int)
            workbench.outline().outline().list().listProperty().get().items().stream()
                .dropWhile(item -> !(item instanceof EntryRow))
                .skip(1)
                .takeWhile(BodyLine.class::isInstance)
                .count());
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 4})
  void theOutlineHasTheLinesOfTheTextsThatAreWanted(int lines) {
    String panes = "layout = \"panes\"";
    open(panes);
    openFile("house.org");
    assertEquals(0, bodyLines());
    change(
        read -> read.ui().outline().showText(),
        panes,
        "outline.show_text = true",
        "outline.body_lines = " + lines);
    HeadlessFx.waitUntil("texts", () -> bodyLines() == lines);

    // The command is stronger until the preferences say something else.
    run(CommandId.BODY_PREVIEW);
    HeadlessFx.waitUntil("no text", () -> bodyLines() == 0);
    openFile("attic.org");
    openFile("house.org");
    assertEquals(0, bodyLines());
  }
}
