package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.GroupTitle;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.ViewPreferences.NamedGroup;

/** The search field, its results and saved searches (plan/UI.md §4). */
@ExtendWith(HeadlessFx.class)
class SearchTest {
  private static final PseudoClass STALE = PseudoClass.getPseudoClass("stale");

  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path garden;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    garden =
        files.write(
            "garden.org",
            """
            #+CATEGORY: Garden
            * TODO [#A] Order the seeds :shop:
            SCHEDULED: <2026-12-02 Wed>
            * TODO Repair the greenhouse
            DEADLINE: <2026-12-05 Sat>
            The seeds must stay dry.
            * DONE Buy a spade :shop:
            CLOSED: [2026-11-28 Sat 10:00]
            * Visit of the neighbours
            <2026-12-02 Wed 14:00-15:30>
            """);
    files.write(
        "house.org",
        """
        #+CATEGORY: House
        * TODO Paint the door :shop:
        * TODO Call the plumber
        DEADLINE: <2026-12-01 Tue>
        """);
    files.preferences(
        "# mine\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void show(Language language) {
    Messages messages = Messages.load(language);
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              TestWorkspace.PANES,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), 1000, 640);
    scene = HeadlessFx.call(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    awaitReady(workbench.list().list());
  }

  private void awaitReady(AgendaListView list) {
    HeadlessFx.waitUntil("list", () -> list.statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private TextField field() {
    return window.searchField();
  }

  private void write(String text) {
    HeadlessFx.run(() -> {
      window.commands().get(CommandId.SEARCH).run();
      field().setText(text);
      field().end();
    });
  }

  private List<String> titles() {
    return workbench.search().list().listProperty().get().items().stream()
        .filter(EntryRow.class::isInstance)
        .map(row -> ((EntryRow) row).plainTitle())
        .toList();
  }

  private void awaitResults(String... titles) {
    HeadlessFx.waitUntil(
        String.join(", ", titles),
        () ->
            title().startsWith("Search")
                && workbench.search().list().statusProperty().get() == AgendaListView.Status.READY
                && titles().equals(List.of(titles)));
    HeadlessFx.awaitLayout(scene);
  }

  private String title() {
    return ((Labeled) scene.lookup(".view-title")).getText();
  }

  private void awaitTitle(String text) {
    HeadlessFx.waitUntil(text, () -> title().equals(text));
    HeadlessFx.awaitLayout(scene);
  }

  private Labeled problem() {
    return (Labeled) scene.lookup(".query-problem");
  }

  private void awaitProblem(String text) {
    HeadlessFx.waitUntil(text, () -> problem().isVisible() && problem().getText().equals(text));
    HeadlessFx.awaitLayout(scene);
  }

  private Bounds bounds(Node node) {
    return HeadlessFx.call(() -> node.localToScene(node.getLayoutBounds()));
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(SearchTest::all))
        : Stream.of(node);
  }

  private String countText() {
    return HeadlessFx.call(
        () -> ((Labeled) scene.lookup(".search-bar").lookup(".label")).getText());
  }

  @Test
  void aTextIsSearchedInTitlesAndBodiesAndEscapeGoesBack() {
    show(Language.ENGLISH);
    HeadlessFx.typeShortcut(KeyCode.F);
    HeadlessFx.type(KeyCode.S, KeyCode.E, KeyCode.E, KeyCode.D, KeyCode.S);
    awaitResults("Order the seeds", "Repair the greenhouse");
    assertEquals("2 entries", countText());
    assertTrue(HeadlessFx.call(() -> field().isFocused()));

    // The window that opens next does not start with a search.
    assertNotEquals(
        Optional.of(new WindowState.ShownView("")), HeadlessFx.call(window::state).shown());
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitTitle("Today");
    assertEquals("", HeadlessFx.call(() -> field().getText()));
    assertTrue(HeadlessFx.call(() -> workbench.list().list().isFocused()));
  }

  @Test
  void anEntryThatWasFoundIsChangedAndInspectedAsInAList() {
    show(Language.ENGLISH);
    Path house = files.root().resolve("house.org");
    String before = files.read(house);
    write("plumber");
    HeadlessFx.type(KeyCode.ENTER);
    awaitResults("Call the plumber");
    HeadlessFx.waitUntil("focus", () -> workbench.search().list().isFocused());
    HeadlessFx.waitUntil("inspected", () -> inspectedState().equals("TODO"));

    HeadlessFx.typeShortcut(KeyCode.ENTER);
    String done = before.replace("TODO Call", "DONE Call");
    HeadlessFx.waitUntil("done", () -> files.read(house).equals(done));
    HeadlessFx.waitUntil("shown", () -> inspectedState().equals("DONE") && foundState("DONE"));
    awaitResults("Call the plumber");
    assertEquals(List.of("Call the plumber"), selected());

    HeadlessFx.click(HeadlessFx.call(() -> workbench.search().list().lookup(".state-mark")));
    HeadlessFx.waitUntil("open", () -> files.read(house).equals(before));
    HeadlessFx.waitUntil("shown", () -> foundState("TODO"));
    for (String bytes : List.of(done, before)) {
      HeadlessFx.waitUntil("undo", () -> !window.commands().get(CommandId.UNDO).disabled().get());
      HeadlessFx.run(window.commands().get(CommandId.UNDO)::run);
      HeadlessFx.waitUntil("undone", () -> files.read(house).equals(bytes));
    }
    HeadlessFx.waitUntil("shown", () -> foundState("TODO"));
    assertEquals("Search", HeadlessFx.call(this::title));
  }

  private String inspectedState() {
    return workbench
        .inspector()
        .model()
        .flatMap(model -> model.state())
        .map(state -> state.word())
        .orElse("");
  }

  private boolean foundState(String word) {
    return workbench.search().list().listProperty().get().items().stream()
        .anyMatch(item ->
            item instanceof EntryRow row
                && row.keyword().filter(mark -> mark.word().equals(word)).isPresent());
  }

  @Test
  void aQueryIsRefinedGroupedAndWalkedWithTheKeyboard() {
    show(Language.ENGLISH);
    write("todo:any not done");
    HeadlessFx.type(KeyCode.ENTER);
    awaitResults("Order the seeds", "Repair the greenhouse", "Paint the door", "Call the plumber");
    HeadlessFx.waitUntil("focus", () -> workbench.search().list().isFocused());
    assertEquals(List.of("Order the seeds"), selected());

    HeadlessFx.run(() -> workbench.search().groupBy(NamedGroup.CATEGORY));
    HeadlessFx.waitUntil(
        "groups",
        () ->
            workbench.search().list().listProperty().get().items().stream()
                .filter(GroupTitle.class::isInstance)
                .map(item -> ((GroupTitle) item).name())
                .toList()
                .equals(List.of("Garden", "House")));
    HeadlessFx.type(KeyCode.DOWN, KeyCode.DOWN);
    assertEquals(List.of("Paint the door"), selected());
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("search-results", scene);

    // What was selected still is, in the results of another query and of changed files.
    write("tag:shop");
    awaitResults("Order the seeds", "Buy a spade", "Paint the door");
    assertEquals(List.of("Paint the door"), selected());
    files.write(
        garden,
        (files.read(garden) + "* TODO Mow the lawn :shop:\n").getBytes(StandardCharsets.UTF_8));
    files.refresh(session, garden);
    awaitResults("Order the seeds", "Buy a spade", "Mow the lawn", "Paint the door");
    assertEquals(List.of("Paint the door"), selected());
    assertEquals("tag:shop", HeadlessFx.call(() -> field().getText()));
  }

  private List<String> selected() {
    return HeadlessFx.call(() ->
        workbench.selectedEntriesProperty().get().stream()
            .map(orgami.engine.index.EntryInfo::title)
            .toList());
  }

  @Test
  void anErrorIsShownUnderTheFieldWhereItIs() {
    show(Language.ENGLISH);
    write("seeds nope:x");
    awaitProblem("unknown filter (character 7)");
    assertTrue(HeadlessFx.call(() -> !workbench.search().list().isVisible()));
    Snapshots.save("search-error", scene);

    Bounds box = bounds(field());
    Bounds mark = bounds(scene.lookup(".query-mark"));
    Bounds note = bounds(problem());
    assertTrue(note.getMinY() >= box.getMaxY(), "under the field");
    assertTrue(mark.getMinX() > box.getMinX() + 20 && mark.getMaxX() < box.getMaxX());
    assertTrue(mark.getMinY() > box.getMinY() && mark.getMaxY() <= box.getMaxY());

    // Later in the text, further to the right.
    write("seeds and seeds nope:x");
    awaitProblem("unknown filter (character 17)");
    assertTrue(bounds(scene.lookup(".query-mark")).getMinX() > mark.getMinX());

    // Something is missing at the end.
    write("tag:");
    awaitProblem("a value is missing (character 1)");

    write("tag:shop");
    awaitResults("Order the seeds", "Buy a spade", "Paint the door");
    assertFalse(HeadlessFx.call(() -> problem().isVisible()));
    write("tag:shop and");
    awaitProblem("a condition is missing (character 13)");
    assertEquals("Results of the last valid query", countText());
    assertTrue(
        HeadlessFx.call(() -> workbench.search().list().getPseudoClassStates().contains(STALE)));
    assertEquals(3, HeadlessFx.call(this::titles).size());
    assertTrue(
        HeadlessFx.call(() -> window.commands().get(CommandId.SAVE_SEARCH).disabled().get()));
    Snapshots.save("search-error-stale", scene);

    HeadlessFx.run(() -> field().clear());
    awaitTitle("Today");
    assertFalse(HeadlessFx.call(() -> problem().isVisible()));
    assertTrue(HeadlessFx.call(() -> field().isFocused()));
  }

  /** The page of the journal layout is asked the same in {@link FoundPageTest}. */
  @Test
  void everyWayToAskFindsItsEntries() {
    SearchQueries.write(files);
    files.preferences(files.read(files.preferencesFile()) + SearchQueries.PREFERENCES);
    show(Language.ENGLISH);
    for (SearchQueries.Asked asked : SearchQueries.all()) {
      write(asked.query());
      HeadlessFx.type(KeyCode.ENTER);
      HeadlessFx.waitUntil(
          asked.query(),
          Duration.ofSeconds(10),
          () ->
              title().startsWith("Search")
                  && workbench.search().list().statusProperty().get() == AgendaListView.Status.READY
                  && titles().stream().sorted().toList().equals(asked.titles()));
    }
    for (SearchQueries.Refused refused : SearchQueries.refused()) {
      write(refused.query());
      awaitProblem(refused.problem());
    }
  }

  @Test
  void anErrorInALongTextStaysInTheWindow() {
    show(Language.FRENCH);
    write("seeds and seeds and seeds and seeds and seeds and seeds prop:Size>\"");
    HeadlessFx.waitUntil("problem", () -> problem().isVisible());
    HeadlessFx.awaitLayout(scene);
    Bounds mark = bounds(scene.lookup(".query-mark"));
    assertTrue(mark.getMaxX() <= bounds(field()).getMaxX());
    assertTrue(bounds(problem()).getMaxX() <= 1000);
    Snapshots.save("search-error-fr", scene);
  }

  @Test
  void whatIsTypedReplacesWhatIsBeingSearched() {
    show(Language.ENGLISH);
    write("spade");
    HeadlessFx.run(() -> {
      // The search for "spade" is under way when the text changes.
      field()
          .fireEvent(
              new javafx.scene.input.KeyEvent(
                  javafx.scene.input.KeyEvent.KEY_PRESSED,
                  "",
                  "",
                  KeyCode.ENTER,
                  false,
                  false,
                  false,
                  false));
      field().setText("plumber");
    });
    List<List<String>> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
    HeadlessFx.run(() ->
        workbench.search().list().listProperty().addListener((_, _, _) -> seen.add(titles())));
    awaitResults("Call the plumber");
    assertEquals(List.of(List.of("Call the plumber")), seen);

    // Nor does it come after the search has ended.
    write("spade");
    HeadlessFx.run(() -> field().clear());
    awaitTitle("Today");
    HeadlessFx.awaitLayout(scene);
    assertEquals("Today", HeadlessFx.call(this::title));
  }

  @Test
  void aSearchIsSavedAsAView() {
    show(Language.ENGLISH);
    String org = files.read(garden);
    write("tag:shop not done");
    awaitResults("Order the seeds", "Paint the door");
    HeadlessFx.run(() -> workbench.search().groupBy(NamedGroup.CATEGORY));
    HeadlessFx.run(() -> window.commands().get(CommandId.SAVE_SEARCH).run());
    HeadlessFx.awaitLayout(scene);
    TextField name = HeadlessFx.call(() -> (TextField) scene.getFocusOwner());
    assertNotEquals(field(), name);

    HeadlessFx.run(() -> name.setText("Today"));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(scene);
    assertEquals(
        "There is already a view with this name.",
        HeadlessFx.call(() -> ((Labeled) scene.lookup(".save-problem")).getText()));
    Snapshots.save("search-save", scene);

    HeadlessFx.run(() -> name.setText("Shopping"));
    HeadlessFx.type(KeyCode.ENTER);
    awaitTitle("Shopping");
    awaitReady(workbench.list().list());
    assertEquals(2, HeadlessFx.call(() -> workbench.list().list().listProperty().get().rows()));
    assertEquals("", HeadlessFx.call(() -> field().getText()));
    HeadlessFx.waitUntil(
        "sidebar",
        () -> workbench.sidebar().rows().stream().anyMatch(row -> row.label().equals("Shopping")));
    assertEquals(
        "# mine\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n"
            + """

            [[view]]
            name = "Shopping"

            [[view.block]]
            query = "tag:shop not done"
            group_by = "category"
            """,
        files.read(files.preferencesFile()));
    assertEquals(org, files.read(garden));
  }

  /** The session has not seen the change of the other program when the search is saved. */
  @Test
  void aSearchIsAddedToTheFileThatAnotherProgramHasJustChanged() {
    show(Language.ENGLISH);
    write("tag:shop");
    awaitResults("Order the seeds", "Buy a spade", "Paint the door");
    String other =
        files.read(files.preferencesFile())
            + "\n[[view]]\nname = \"Theirs\" # kept\n[[view.block]]\nquery = \"done\"\n";
    files.preferences(other);
    HeadlessFx.run(() -> window.commands().get(CommandId.SAVE_SEARCH).run());
    HeadlessFx.run(() -> ((TextField) scene.getFocusOwner()).setText("Shopping"));
    HeadlessFx.type(KeyCode.ENTER);
    awaitTitle("Shopping");

    assertEquals(
        other + "\n[[view]]\nname = \"Shopping\"\n\n[[view.block]]\nquery = \"tag:shop\"\n",
        files.read(files.preferencesFile()));
  }

  @Test
  void aSearchThatCannotBeSavedSaysWhy() {
    show(Language.ENGLISH);
    write("tag:shop");
    awaitResults("Order the seeds", "Buy a spade", "Paint the door");
    files.preferences("[broken\n");
    HeadlessFx.run(() -> window.commands().get(CommandId.SAVE_SEARCH).run());
    HeadlessFx.run(() -> ((TextField) scene.getFocusOwner()).setText("Shopping"));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "reason",
        () ->
            ((Labeled) scene.lookup(".save-problem"))
                .getText()
                .startsWith("The search was not saved: "));
    assertEquals("[broken\n", files.read(files.preferencesFile()));

    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(scene);
    assertTrue(HeadlessFx.call(() -> !scene.lookup(".save-problem").isVisible()));
    assertEquals("Search", HeadlessFx.call(this::title));
  }

  @Test
  void theFiltersOfTheSidebarNarrowASearch() {
    show(Language.ENGLISH);
    write("todo:any");
    awaitResults(
        "Order the seeds",
        "Repair the greenhouse",
        "Buy a spade",
        "Paint the door",
        "Call the plumber");
    HeadlessFx.run(() -> {
      Node list = scene.lookup(".sidebar-list");
      list.requestFocus();
      var rows = workbench.sidebar().rows();
      int at = 0;
      while (!rows.get(at).label().equals("House")) {
        at++;
      }
      ((javafx.scene.control.ListView<?>) list).getSelectionModel().select(at);
    });
    HeadlessFx.type(KeyCode.ENTER);
    awaitResults("Paint the door", "Call the plumber");
    assertEquals("Search · House", HeadlessFx.call(this::title));

    // It leaves with the search.
    HeadlessFx.run(() -> field().clear());
    awaitTitle("Today");
  }

  @Test
  void theResultsInFrench() {
    show(Language.FRENCH);
    write("the");
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("results", () -> titles().size() == 5);
    HeadlessFx.run(() -> workbench.search().groupBy(NamedGroup.KEYWORD));
    awaitReady(workbench.search().list());
    Snapshots.save("search-results-fr", scene);
    Button save =
        HeadlessFx.call(() ->
            all(scene.lookup(".search-bar"))
                .filter(Button.class::isInstance)
                .map(Button.class::cast)
                .findFirst()
                .orElseThrow());
    HeadlessFx.click(save);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("search-save-fr", scene);
    write("nothing-like-this");
    HeadlessFx.waitUntil(
        "none",
        () ->
            titles().isEmpty()
                && workbench.search().list().statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("search-none-fr", scene);
  }

  // --- What a new search starts with --------------------------------------------

  private void change(String settings) {
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    session.refresh();
    var wanted = new PreferencesReader().read(files.read(files.preferencesFile()));
    assertEquals(List.of(), wanted.problems());
    TestWorkspace.await(
        session,
        state ->
            state.preferences().lists().equals(wanted.preferences().lists())
                && state.preferences().search().equals(wanted.preferences().search()));
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitGroups(String... names) {
    HeadlessFx.waitUntil(
        "groups " + List.of(names),
        () ->
            workbench.search().list().listProperty().get().items().stream()
                .filter(GroupTitle.class::isInstance)
                .map(item -> ((GroupTitle) item).name())
                .toList()
                .equals(List.of(names)));
  }

  @Test
  void aNewSearchIsGroupedAsThePreferencesSay() {
    files.write("pots.org", "* Clay pot :shop:\n:PROPERTIES:\n:ROOM: Shed\n:END:\n");
    show(Language.ENGLISH);
    write("tag:shop");
    awaitGroups();
    HeadlessFx.type(KeyCode.ESCAPE);
    change("search.group_by = \"category\"");
    write("tag:shop");
    awaitGroups("Garden", "House", "pots");

    // Another one for this search only.
    HeadlessFx.run(() -> workbench.search().groupBy(NamedGroup.NONE));
    awaitGroups();
    HeadlessFx.type(KeyCode.ESCAPE);
    write("tag:shop");
    awaitGroups("Garden", "House", "pots");

    HeadlessFx.type(KeyCode.ESCAPE);
    change("search.group_by = \"property:ROOM\"\n[[property]]\nkey = \"ROOM\"\ntype = \"text\"\n");
    write("tag:shop");
    HeadlessFx.waitUntil(
        "rooms",
        () ->
            workbench.search().list().listProperty().get().items().stream()
                .anyMatch(item -> item instanceof GroupTitle one && one.name().contains("Shed")));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("search-by-property", scene);
  }

  @Test
  void theResultsHaveTheUsualOrder() {
    show(Language.ENGLISH);
    change("lists.default_sort = [\"-title\"]");
    write("tag:shop");
    awaitResults("Paint the door", "Order the seeds", "Buy a spade");
  }
}
