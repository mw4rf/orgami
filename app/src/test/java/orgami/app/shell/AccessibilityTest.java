package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ListCell;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.DaysSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
import orgami.app.note.DiscardSheet;
import orgami.app.note.DrawerSheet;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Loading;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.EventfulSession;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.LoadingPage;
import orgami.engine.preferences.InterfacePreferences;

/**
 * Goes through the pages and the sheets of the window as somebody who has no mouse, no screen or
 * little contrast meets them (plan/UI.md §11). What is wrong today is in {@link
 * AccessibilityBaseline}; this fails on what is new.
 */
@ExtendWith(HeadlessFx.class)
class AccessibilityTest {
  private enum Sample {
    FIRST,
    SECOND
  }

  private static final String REPORT =
      """
      [[property]]
      key = "Cost"
      type = "decimal"
      [[view]]
      name = "Costs"
      [[view.block]]
      query = "done"
      period = "closed:this-month"
      sum = "Cost"
      group_by = "category"
      """;

  @TempDir private Path directory;
  private final AccessibilityAudit audit = new AccessibilityAudit();
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void show() {
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), 1000, 900);
    scene = fx(() -> window.stage().getScene());
  }

  private void open() {
    files.withoutSpan();
    show();
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    awaitList(workbench.list().list());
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

  private void awaitList(AgendaListView list) {
    HeadlessFx.waitUntil(
        "list",
        () ->
            list.getScene() != null && list.statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private void page(String name) {
    page(name, true);
  }

  /** Looks at what the window shows, and at what the Tab key does there. */
  private void page(String name, boolean walked) {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> audit.readNames(name, scene.getRoot()));
    audit.measure(name, scene, scene::getRoot);
    if (walked) {
      audit.walk(name, scene, scene::getRoot);
    }
  }

  /**
   * Looks at what is in front of the window, and leaves it with Escape: it must close, and the
   * focus must be where it was.
   *
   * @param type the style class of what opens
   */
  private void sheet(String name, String type, Runnable opening) {
    HeadlessFx.run(() -> workbench.outline().outline().list().requestFocus());
    Node before = fx(scene::getFocusOwner);
    opening.run();
    leave(name, type, before);
  }

  private void leave(String name, String type, Node before) {
    HeadlessFx.waitUntil(name, () -> front(type).isPresent());
    HeadlessFx.awaitLayout(scene);
    Node front = fx(() -> front(type).orElseThrow());
    assertTrue(fx(() -> isIn(front, scene.getFocusOwner())), name + " has the focus");
    HeadlessFx.run(() -> audit.readNames(name, front));
    audit.measure(name, scene, () -> front);
    audit.walk(name, scene, () -> front);
    assertTrue(fx(() -> isIn(front, scene.getFocusOwner())), name + " keeps the focus");
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil(name + " closes with Escape", () -> front(type).isEmpty());
    assertEquals(before, fx(scene::getFocusOwner), name + " gives the focus back");
  }

  private Optional<Node> front(String type) {
    return all(scene.getRoot())
        .filter(node -> node.getStyleClass().contains(type))
        // The lists of JavaFX have parts of the class of a sheet.
        .filter(node -> !type.equals("sheet") || node.lookup(".sheet-title") != null)
        .findFirst();
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(AccessibilityTest::all))
        : Stream.of(node);
  }

  private static boolean isIn(Node node, Node one) {
    return one != null && (one == node || isIn(node, one.getParent()));
  }

  private static Optional<EntryRow> task(AgendaListView list) {
    return list.listProperty().get().items().stream()
        .filter(EntryRow.class::isInstance)
        .map(EntryRow.class::cast)
        .filter(row -> row.keyword().isPresent())
        .findFirst();
  }

  /** Selects the first task that is not done of what is shown. */
  private void selectTask(AgendaListView list) {
    HeadlessFx.run(() -> {
      list.requestFocus();
      EntryRow wanted = task(list).orElseThrow();
      assertTrue(list.select(row -> row == wanted));
    });
    HeadlessFx.waitUntil("inspector", () -> workbench.inspector().model().isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  // --- The pages and the sheets ------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void nothingIsWorseThanRecorded(Sample sample) throws Exception {
    if (sample == Sample.FIRST) {
      files.withDemo();
      go(sample);
    } else {
      try (EventfulSession second = new EventfulSession(files)) {
        second.withSecondSample();
        go(sample);
      }
    }
    AccessibilityBaseline.check(sample.name().toLowerCase(Locale.ROOT), audit);
  }

  private void go(Sample sample) {
    open();
    for (Row row : fx(() -> workbench.sidebar().rows())) {
      if (row.key() instanceof SidebarItem.View) {
        choose(row);
        page("view", false);
      }
    }
    calendar(CommandId.SHOW_WEEK, ".time-grid", "week");
    calendar(CommandId.SHOW_MONTH, ".month-grid", "month");
    calendar(CommandId.SHOW_YEAR, ".year-view", "year");
    Path file =
        fx(() ->
            session.stateProperty().get().content().listedFiles().stream()
                .filter(outline ->
                    outline.entries().stream().anyMatch(entry -> entry.keyword().isPresent()))
                .findFirst()
                .orElseThrow()
                .entries()
                .getFirst()
                .file()
                .path());
    HeadlessFx.run(() -> workbench.openFile(file));
    AgendaListView outline = workbench.outline().outline().list();
    awaitList(outline);
    run(CommandId.UNFOLD_ALL);
    selectTask(outline);
    page("outline");
    readMenus(outline);
    HeadlessFx.run(outline::requestFocus);
    HeadlessFx.typeShortcut(KeyCode.A);
    HeadlessFx.waitUntil("form", () -> workbench.inspector().several().isPresent());
    page("several entries");
    sheet("deletion of several", "sheet", () -> run(CommandId.DELETE_ENTRY));
    sheet("date of several", "date-popover", () -> run(CommandId.SCHEDULE));
    selectTask(outline);
    sheetsOf(outline, sample);

    run(CommandId.SHOW_DIAGNOSTICS);
    page("diagnostics");
    run(CommandId.SEARCH);
    HeadlessFx.run(() -> window.searchField().setText("todo:"));
    HeadlessFx.awaitLayout(scene);
    page("search", false);
    HeadlessFx.run(() -> window.searchField().setText("done or not done"));
    awaitList(workbench.search().list());
    page("search");
  }

  private void calendar(CommandId id, String type, String name) {
    showCalendar(id, type);
    page(name);
  }

  private void showCalendar(CommandId id, String type) {
    run(id);
    HeadlessFx.waitUntil(
        id.action(),
        () ->
            Optional.ofNullable(scene.getRoot().lookup(type)).filter(Node::isVisible).isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  /** What the secondary button offers on a row must be there for a key too. */
  private void readMenus(AgendaListView list) {
    Set<String> pointer = menu(list, false);
    assertTrue(!pointer.isEmpty(), "a menu of the row");
    if (!menu(list, true).containsAll(pointer)) {
      audit.keys().add("outline | EntryRowNode | its menu does not open with a key");
    }
  }

  private Set<String> menu(AgendaListView list, boolean key) {
    return HeadlessFx.call(() -> {
      Node target = key ? list : list.lookup(".entry-row:selected");
      Bounds place = target.localToScene(target.getLayoutBounds());
      Event.fireEvent(
          target,
          new ContextMenuEvent(
              ContextMenuEvent.CONTEXT_MENU_REQUESTED,
              place.getCenterX(),
              place.getCenterY(),
              place.getCenterX(),
              place.getCenterY(),
              key,
              null));
      Set<String> texts = new HashSet<>();
      for (Window shown : List.copyOf(Window.getWindows())) {
        if (shown instanceof ContextMenu menu && menu.isShowing()) {
          menu.getItems().forEach(AccessibilityTest::assertNamed);
          menu.getItems().stream()
              .map(MenuItem::getText)
              .filter(Objects::nonNull)
              .forEach(texts::add);
          menu.hide();
        }
      }
      return texts;
    });
  }

  private void choose(Row wanted) {
    HeadlessFx.click(
        fx(() ->
            scene.getRoot().lookupAll(".sidebar-row").stream()
                .filter(node ->
                    node instanceof ListCell<?> cell
                        && cell.getItem() instanceof Row row
                        && row.equals(wanted))
                .findFirst()
                .orElseThrow()));
    awaitList(workbench.list().list());
  }

  /** Everything that opens in front of the outline, on its first task. */
  private void sheetsOf(AgendaListView outline, Sample sample) {
    sheet("palette", "palette", () -> run(CommandId.PALETTE));
    sheet("note sheet", "sheet", () -> run(CommandId.ADD_NOTE));
    sheet("capture sheet", "sheet", () -> run(CommandId.CAPTURE));
    sheet("date popover", "date-popover", () -> run(CommandId.DEADLINE));
    sheet("refile sheet", "sheet", () -> run(CommandId.REFILE));
    sheet("delete sheet", "sheet", () -> run(CommandId.DELETE_ENTRY));
    sheet(
        "sheet of days",
        "sheet",
        () ->
            put(close -> new DaysSheet(messages, files.today, Optional.empty(), _ -> close.run())));
    sheet("drawer sheet", "sheet", () -> put(close -> new DrawerSheet(messages, _ -> close.run())));
    sheet(
        "discard sheet",
        "sheet",
        () -> put(close -> new DiscardSheet(messages, "About", "Reason", _ -> close.run())));
    if (sample == Sample.SECOND) {
      sheet("requirements sheet", "sheet", () -> run(CommandId.MARK_DONE));
      sheet("reminder sheet", "sheet", () -> run(CommandId.SHOW_REMINDERS));
      HeadlessFx.run(session::synchronise);
      HeadlessFx.waitUntil("sync", () -> !session.syncProperty().get().records().isEmpty());
      sheet("sync log", "sheet", () -> run(CommandId.SHOW_SYNC_LOG));
    }

    // Something is written: there is a last change, a backup and a clock that runs.
    run(CommandId.CLOCK_IN);
    HeadlessFx.waitUntil(
        "last change", () -> !window.commands().get(CommandId.SHOW_LAST_CHANGE).disabled().get());
    HeadlessFx.waitUntil(
        "clock", () -> !window.commands().get(CommandId.CLOCK_OUT).disabled().get());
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
                    "Title " + tone,
                    "Text",
                    List.of(new Banner.Action("Action", () -> {}))));
      }
      // What a command on several entries has left.
      Banner one =
          new Banner(
              Banner.Tone.REFUSAL,
              Banner.Subject.of(Banner.Subject.Kind.REPORT),
              "One",
              "Text",
              List.of(new Banner.Action("Action", () -> {})));
      window
          .banners()
          .show(
              new Banner(
                  Banner.Tone.REFUSAL,
                  Banner.Subject.of(Banner.Subject.Kind.CALENDAR),
                  "Several",
                  "",
                  "Text",
                  List.of(new Banner.Action("Show them", () -> {}, true)),
                  Optional.of(new Banner.Parts(List.of(one), left -> left.size() + " left"))));
    });
    page("banners");
    HeadlessFx.run(() -> outline.requestFocus());
    run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.waitUntil("editor", () -> workbench.notes().node().getScene() != null);
    page("editor");
  }

  /** Puts a sheet in front of the window that closes when it is answered. */
  private void put(Function<Runnable, Node> maker) {
    HeadlessFx.run(() -> {
      Node[] sheet = new Node[1];
      sheet[0] = maker.apply(() -> window.sheets().close(sheet[0]));
      window.sheets().open(sheet[0]);
    });
  }

  /** The size of the text is a preference: at 130 % everything must still have its room. */
  @ParameterizedTest
  @EnumSource
  void aLargerTextHasItsRoom(Language language) throws Exception {
    messages = Messages.load(language);
    try (EventfulSession second = new EventfulSession(files)) {
      second.withSecondSample();
      files.preferences(
          files.read(files.preferencesFile()).replace("[ui]\n", "[ui]\nfont_scale = 1.3\n"));
      open();
      HeadlessFx.waitUntil(
          "larger text", () -> scene.getRoot().getStyle().contains("-fx-font-size: 16.90px"));
      sizes("view", scene.getRoot());
      Path file =
          fx(() -> session.stateProperty().get().content().listedFiles().getFirst().file().path());
      HeadlessFx.run(() -> workbench.openFile(file));
      AgendaListView outline = workbench.outline().outline().list();
      awaitList(outline);
      run(CommandId.UNFOLD_ALL);
      selectTask(outline);
      sizes("outline", scene.getRoot());
      for (CommandId id :
          List.of(
              CommandId.ADD_NOTE,
              CommandId.CAPTURE,
              CommandId.REFILE,
              CommandId.DELETE_ENTRY,
              CommandId.MARK_DONE,
              CommandId.SHOW_REMINDERS)) {
        run(id);
        HeadlessFx.waitUntil("sheet", () -> front("sheet").isPresent());
        sizes(id.action(), front("sheet").orElseThrow());
        HeadlessFx.type(KeyCode.ESCAPE);
        HeadlessFx.waitUntil("closed", () -> front("sheet").isEmpty());
      }
      run(CommandId.DEADLINE);
      sizes("deadline", front("date-popover").orElseThrow());
      Snapshots.save("large-deadline-" + language.name().toLowerCase(Locale.ROOT), scene);
      HeadlessFx.type(KeyCode.ESCAPE);
      showCalendar(CommandId.SHOW_WEEK, ".time-grid");
      sizes("week", scene.getRoot());
      showCalendar(CommandId.SHOW_MONTH, ".month-grid");
      sizes("month", scene.getRoot());
      showCalendar(CommandId.SHOW_YEAR, ".year-view");
      sizes("year", scene.getRoot());
    }
    if (language == Language.FRENCH) {
      // The title of the view gives way to the rest of the header, whose buttons are longer here.
      audit.sizes().removeIf(line -> line.startsWith("week | Label.label.view-title in "));
    }
    AccessibilityBaseline.check("large", audit);
  }

  private void sizes(String page, Node root) {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      audit.readSizes(page, root);
      Bounds bounds = root.localToScene(root.getLayoutBounds());
      if (bounds.getMinX() < -1
          || bounds.getMinY() < -1
          || bounds.getMaxX() > scene.getWidth() + 1
          || bounds.getMaxY() > scene.getHeight() + 1) {
        audit.sizes().add(page + " | the whole is larger than the window");
      }
    });
  }

  // --- The notes and the reports -------------------------------------------------

  @Test
  void nothingIsWorseInTheNotesAndTheReports() {
    files.write("notes/oak.org", ":PROPERTIES:\n:ID: oak-1\n:END:\n#+title: Oak\n");
    String text =
        """
        * TODO Walk
        :PROPERTIES:
        :ID: walk-1
        :Cost: 1.50
        :END:
        * DONE Fence
        CLOSED: [%s 10:00]
        :PROPERTIES:
        :Cost: 2.25
        :END:
        * TODO Path to [[id:walk-1][the walk]]
        """
            .formatted(files.today);
    try (NoteWindow notes = new NoteWindow(files, text, REPORT)) {
      window = notes.window;
      workbench = notes.workbench;
      session = notes.session;
      scene = notes.scene;
      page("notes in the sidebar");
      notes.select("Walk");
      HeadlessFx.waitUntil("backlinks", () -> workbench.backlinks().ofEntry().shown().total() == 1);
      page("backlinks");
      notes.edit("Walk");
      HeadlessFx.run(notes.control()::requestFocus);
      run(CommandId.INSERT_LINK);
      leave("link sheet", "sheet", notes.control());
      notes.press("note-editor.close");
      choose(
          fx(() ->
              workbench.sidebar().rows().stream()
                  .filter(row -> row.label().equals("Costs"))
                  .findFirst()
                  .orElseThrow()));
      page("report");
      HeadlessFx.run(workbench.list().list()::requestFocus);
      run(CommandId.NEW_NOTE);
      leave("new note", "sheet", workbench.list().list());
      showCalendar(CommandId.GO_TODAY, ".day-note");
      page("day");
    }
    AccessibilityBaseline.check("notes", audit);
  }

  // --- The pages without files ---------------------------------------------------

  @Test
  void nothingIsWorseBeforeThereAreFiles() {
    show();
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof NoWorkspace);
    page("welcome");
    HeadlessFx.run(() -> {
      LoadingPage loading = new LoadingPage(messages);
      loading.show(new Loading(3, 10));
      window.showContent("", null, loading.node());
    });
    page("loading", false);
    files.preferences("[workspace]\nroots = [\n");
    session.refresh();
    page("problems");
    AccessibilityBaseline.check("start", audit);
  }

  // --- The menus -----------------------------------------------------------------

  @Test
  void everyMenuHasItsNames() {
    files.withDemo();
    open();
    HeadlessFx.run(() -> {
      MenuBar bar =
          (MenuBar)
              all(scene.getRoot()).filter(MenuBar.class::isInstance).findFirst().orElseThrow();
      bar.getMenus().forEach(AccessibilityTest::assertNamed);
    });
  }

  private static void assertNamed(MenuItem item) {
    if (item instanceof SeparatorMenuItem) {
      return;
    }
    assertTrue(item.getText() != null && !item.getText().isBlank(), "a name");
    assertTrue(!item.getText().matches("[a-z][a-z-]*(\\.[a-z-]+)+"), item.getText());
    if (item instanceof Menu menu) {
      menu.getItems().forEach(AccessibilityTest::assertNamed);
    }
  }
}
