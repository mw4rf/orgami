package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.calendar.MarkedDays;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.BodyLine;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Loading;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.InterfacePreferences;

@ExtendWith(HeadlessFx.class)
class WorkbenchTest {
  private static final PseudoClass CHOSEN = PseudoClass.getPseudoClass("chosen");

  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path folderToChoose;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void show(Messages messages, WindowState state, double width, double height) {
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, java.util.Map.of()),
              state);
      workbench =
          new Workbench(
              window,
              session,
              TestWorkspace.background(),
              messages,
              (_, _, _, chosen) -> chosen.accept(folderToChoose));
    });
    HeadlessFx.show(window.stage(), width, height);
    scene = HeadlessFx.call(() -> window.stage().getScene());
    session.start();
  }

  private void show(Language language, double width, double height) {
    show(Messages.load(language), WindowState.DEFAULT, width, height);
  }

  /** The demonstration has few entries around its date: a made-up file adds some. */
  private void withPlans() {
    files.withDemo().withoutSpan();
    files.write(
        "agenda/plans.org",
        """
        #+CATEGORY: Garden
        * TODO [#A] Order the seeds :visio:
        SCHEDULED: <2026-11-30 Mon>
        * AWAITING The answer of the nursery, which said that it would call back during the week
        SCHEDULED: <2026-12-02 Wed 09:30>
        * TODO Repair the greenhouse
        DEADLINE: <2026-12-05 Sat>
        * Visit of the neighbours
        <2026-12-02 Wed 14:00-15:30>
        * TODO Prune the apple trees
        SCHEDULED: <2026-12-15 Tue>
        """);
  }

  private void showDemo() {
    withPlans();
    show(Language.ENGLISH, 1000, 760);
    awaitReady();
  }

  @Test
  void theStylesheetOfTheUserIsFoundBelowTheHomeOfTheSession() {
    Path own =
        files.write(files.home().resolve("own.css"), ".root { }".getBytes(StandardCharsets.UTF_8));
    files.preferences("[ui]\nuser_stylesheet = \"~/own.css\"\n");
    show(Language.ENGLISH, 1000, 760);
    HeadlessFx.waitUntil(
        "stylesheet", () -> scene.getStylesheets().getLast().equals(own.toUri().toString()));
  }

  private void awaitReady() {
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    awaitSidebar();
    awaitList();
  }

  private void awaitSidebar() {
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitList() {
    HeadlessFx.waitUntil(
        "list",
        () -> workbench.list().list().statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private String title() {
    return HeadlessFx.call(() -> ((Labeled) scene.lookup(".view-title")).getText());
  }

  private void awaitTitle(String title) {
    HeadlessFx.waitUntil(
        title, () -> ((Labeled) scene.lookup(".view-title")).getText().equals(title));
    HeadlessFx.awaitLayout(scene);
  }

  private List<String> contentTexts() {
    return HeadlessFx.call(() ->
        all(scene.lookup(".content-pane"))
            .filter(Labeled.class::isInstance)
            .map(node -> ((Labeled) node).getText())
            .toList());
  }

  private void awaitText(String text) {
    HeadlessFx.waitUntil(
        text,
        () ->
            all(scene.lookup(".content-pane"))
                .anyMatch(node -> node instanceof Labeled label && label.getText().contains(text)));
    HeadlessFx.awaitLayout(scene);
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(WorkbenchTest::all))
        : Stream.of(node);
  }

  private ListView<?> sidebarList() {
    return (ListView<?>) scene.lookup(".sidebar-list");
  }

  /** Brings a line of the sidebar into view and clicks on it. */
  private void choose(String label) {
    HeadlessFx.run(() -> sidebarList().scrollTo(index(label)));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(HeadlessFx.call(() -> cell(label)));
    HeadlessFx.awaitLayout(scene);
  }

  private int index(String label) {
    List<Row> rows = workbench.sidebar().rows();
    for (int i = 0; i < rows.size(); i++) {
      if (rows.get(i).label().equals(label)) {
        return i;
      }
    }
    throw new AssertionError("no line " + label);
  }

  private Node cell(String label) {
    return scene.getRoot().lookupAll(".sidebar-row").stream()
        .filter(node ->
            node instanceof ListCell<?> cell
                && cell.getItem() instanceof Row row
                && row.label().equals(label))
        .findFirst()
        .orElseThrow();
  }

  private static boolean hasText(Node node, String text) {
    return node instanceof Labeled label && label.getText().equals(text);
  }

  private static Row rowOf(Node node) {
    return node instanceof ListCell<?> cell ? (Row) cell.getItem() : null;
  }

  private Set<String> chosen() {
    return HeadlessFx.call(() ->
        scene.getRoot().lookupAll(".sidebar-row").stream()
            .filter(node -> node.getPseudoClassStates().contains(CHOSEN))
            .map(node -> rowOf(node).label())
            .collect(Collectors.toSet()));
  }

  private void clickButton(String text) {
    HeadlessFx.click(
        HeadlessFx.call(() ->
            all(scene.lookup(".content-pane"))
                .filter(node -> node instanceof Button button && button.getText().equals(text))
                .findFirst()
                .orElseThrow()));
    HeadlessFx.awaitLayout(scene);
  }

  private int rows() {
    return HeadlessFx.call(() -> workbench.list().list().listProperty().get().rows());
  }

  // --- First launch ----------------------------------------------------------

  @Test
  void theFirstLaunchAsksForAFolderThenTellsWhatItFound() throws Exception {
    files.write("agenda/demo.org", TestWorkspace.resource("/demo/demo.org"));
    folderToChoose = files.root();
    show(Language.ENGLISH, 1000, 700);
    TestWorkspace.await(session, state -> state.phase() instanceof NoWorkspace);
    HeadlessFx.awaitLayout(scene);
    assertTrue(contentTexts().contains("No folder yet"));
    Snapshots.save("first-launch", scene);

    byte[] before = Files.readAllBytes(files.demo());
    HeadlessFx.typeShortcut(KeyCode.O);
    awaitText("Your folder is open");
    awaitSidebar();

    List<String> texts = contentTexts();
    assertTrue(texts.stream().anyMatch(text -> text.startsWith("FACTURER ")), "keywords");
    assertTrue(texts.stream().anyMatch(text -> text.startsWith("visio ")), "tags");
    Snapshots.save("first-look", scene);
    assertEquals(
        List.of("Today", "Upcoming", "Deadlines", "Stuck Projects"),
        HeadlessFx.call(() ->
            workbench.sidebar().rows().stream()
                .filter(row -> row.key() instanceof SidebarItem.View)
                .map(Row::label)
                .toList()));

    clickButton("Show My Entries");
    awaitTitle("Today");
    assertTrue(files.read(files.preferencesFile()).contains(TestWorkspace.escaped(files.root())));
    org.junit.jupiter.api.Assertions.assertArrayEquals(before, Files.readAllBytes(files.demo()));
  }

  @Test
  void loadingShowsHowManyFilesAreRead() {
    files.withDemo().withoutSpan();
    for (int i = 0; i < 11; i++) {
      files.write("notes/n" + i + ".org", "* N\n");
    }
    CountDownLatch gate = new CountDownLatch(1);
    AtomicInteger tasks = new AtomicInteger();
    Executor pool = files.loader;
    // The scan, then five files.
    files.loader =
        work -> {
          boolean waits = tasks.incrementAndGet() > 6;
          pool.execute(() -> {
            if (waits) {
              try {
                gate.await();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            }
            work.run();
          });
        };
    show(Language.ENGLISH, 1000, 700);
    try {
      TestWorkspace.await(session, state -> state.phase().equals(new Loading(5, 12)));
      HeadlessFx.awaitLayout(scene);
      assertTrue(contentTexts().contains("5 of 12 files"), "" + contentTexts());
      assertEquals(
          "Reading files… 5 of 12",
          HeadlessFx.call(() -> ((Labeled) scene.lookup(".status-bar .label")).getText()));
      Snapshots.save("loading", scene);
    } finally {
      gate.countDown();
    }
    awaitReady();
    assertEquals("Today", title());
  }

  // --- Demo ------------------------------------------------------------------

  @Test
  void theDemoOpensOnTheFirstView() {
    showDemo();

    assertEquals("Today", title());
    assertEquals(Set.of("Today"), chosen());
    assertTrue(rows() > 0);
    Snapshots.save("demo-today", scene);
  }

  @Test
  void theListOfAViewHasAsManyEntriesAsTheSidebarSays() {
    showDemo();
    for (String view : List.of("Hearings", "Deadlines", "Waiting", "Upcoming")) {
      choose(view);
      awaitTitle(view);
      awaitList();
      long entries =
          HeadlessFx.call(() ->
              workbench.list().list().listProperty().get().items().stream()
                  .filter(orgami.app.model.ListItem.EntryRow.class::isInstance)
                  .map(row -> ((orgami.app.model.ListItem.EntryRow) row).entry())
                  .distinct()
                  .count());
      assertEquals(
          HeadlessFx.call(() -> workbench.sidebar().rows().get(index(view)).count()),
          "" + entries,
          view);
      assertEquals(Set.of(view), chosen());
    }
  }

  @Test
  void aCategoryAndATagNarrowTheView() {
    showDemo();
    choose("To bill");
    awaitTitle("To bill");
    awaitList();
    int all = rows();
    assertTrue(all > 0);

    choose("recherches");
    awaitTitle("To bill · recherches");
    awaitList();
    int narrowed = rows();
    assertTrue(narrowed > 0 && narrowed < all, narrowed + " of " + all);
    assertTrue(chosen().contains("recherches"));
    Snapshots.save("demo-filtered", scene);

    choose("recherches");
    awaitTitle("To bill");
    awaitList();
    assertEquals(all, rows());
  }

  private List<String> outlined() {
    return HeadlessFx.call(() ->
        workbench.outline().outline().list().listProperty().get().items().stream()
            .filter(EntryRow.class::isInstance)
            .map(item -> ((EntryRow) item).plainTitle())
            .toList());
  }

  private void awaitOutline(String entry) {
    HeadlessFx.waitUntil(
        entry,
        () ->
            workbench.outline().outline().list().listProperty().get().items().stream()
                .anyMatch(item -> item instanceof EntryRow row && row.plainTitle().equals(entry)));
    HeadlessFx.awaitLayout(scene);
  }

  private List<String> selectedEntries() {
    return HeadlessFx.call(
        () -> workbench.selectedEntriesProperty().get().stream().map(EntryInfo::title).toList());
  }

  @Test
  void aFileShowsItsOutlineAndItsSelectionIsThatOfTheWindow() {
    showDemo();
    assertTrue(HeadlessFx.call(() -> window.commands().get(CommandId.FOLD_ALL).disabled().get()));
    HeadlessFx.run(() -> workbench.list().list().select(_ -> true));
    assertEquals(1, selectedEntries().size());

    choose("demo.org");
    awaitTitle("ALBA");
    awaitOutline("CNALBA");
    assertEquals(Set.of("demo.org"), chosen());
    assertEquals(List.of(), selectedEntries());
    HeadlessFx.run(
        () -> workbench.outline().outline().select(row -> row.plainTitle().equals("Conseil")));
    assertEquals(List.of("Conseil"), selectedEntries());
    Snapshots.save("demo-outline", scene);

    // The entry of the new state of the file, though it is on the same row.
    EntryInfo before = HeadlessFx.call(() -> workbench.selectedEntriesProperty().get().getFirst());
    files.write(
        files.demo(),
        (files.read(files.demo()).stripTrailing() + "\n* Added\n")
            .getBytes(StandardCharsets.UTF_8));
    files.refresh(session, files.demo());
    awaitOutline("Added");
    EntryInfo after = HeadlessFx.call(() -> workbench.selectedEntriesProperty().get().getFirst());
    assertEquals("Conseil", after.title());
    org.junit.jupiter.api.Assertions.assertNotSame(before, after);

    HeadlessFx.run(() -> window.commands().get(CommandId.FOLD_ALL).run());
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of("CNALBA"), selectedEntries());
    assertFalse(outlined().contains("Conseil"));

    choose("Waiting");
    awaitTitle("Waiting");
    awaitList();
    assertFalse(selectedEntries().contains("CNALBA"));
    choose("demo.org");
    awaitTitle("ALBA");
    assertFalse(outlined().contains("Conseil"));
  }

  @Test
  void aFileThatCannotBeWrittenSaysWhyAboveItsOutline() throws Exception {
    files.write(files.root().resolve("agenda/latin.org"), new byte[] {'*', ' ', (byte) 0xe9});
    Path locked = files.write("agenda/locked.org", "* One\n** TODO Two\n");
    assertTrue(locked.toFile().setWritable(false));
    showDemo();
    choose("latin.org");
    awaitTitle("latin.org");
    assertTrue(contentTexts().stream().anyMatch(text -> text.contains("not valid UTF-8")));
    Snapshots.save("file-unreadable", scene);

    choose("locked.org");
    awaitTitle("locked.org");
    awaitOutline("Two");
    assertTrue(contentTexts().stream().anyMatch(text -> text.contains("write-protected")));
    Snapshots.save("file-read-only", scene);
  }

  // --- Month -----------------------------------------------------------------

  @Test
  void theMonthMarksTheDaysOfTheAgendaAndADayShowsItsList() {
    showDemo();
    SessionState state = HeadlessFx.call(() -> session.stateProperty().get());
    List<java.time.LocalDate> range = HeadlessFx.call(() -> workbench.sidebar().month().range());
    Set<java.time.LocalDate> days =
        MarkedDays.between(range.getFirst(), range.getLast(), Filter.NONE, state, false);
    assertTrue(days.contains(files.today) && days.size() > 1, "" + days);
    HeadlessFx.waitUntil(
        "dots",
        () ->
            scene.getRoot().lookupAll(".day-dot").stream().filter(Node::isVisible).count()
                == days.size());

    java.time.LocalDate day =
        days.stream().filter(date -> date.isAfter(files.today)).sorted().findFirst().orElseThrow();
    HeadlessFx.click(
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".month-day").stream()
                .filter(node -> hasText(node.lookup(".day-number"), "" + day.getDayOfMonth()))
                .filter(node ->
                    !node.getPseudoClassStates().contains(PseudoClass.getPseudoClass("outside")))
                .findFirst()
                .orElseThrow()));
    HeadlessFx.waitUntil(
        "day", () -> !((Labeled) scene.lookup(".view-title")).getText().equals("Today"));
    awaitList();
    assertEquals(
        state
            .content()
            .agenda()
            .items(state.content().listedFiles(), day, day, state.today())
            .stream()
            .filter(item -> item.day().isPresent())
            .count(),
        rows());
    assertEquals(Set.of(), chosen());
    Snapshots.save("demo-day", scene);
  }

  @Test
  void theMonthIsWalkedWithTheKeyboard() {
    showDemo();
    HeadlessFx.run(() -> scene.lookup(".month-days").requestFocus());
    HeadlessFx.type(KeyCode.PAGE_DOWN);
    HeadlessFx.awaitLayout(scene);
    assertEquals(
        "January 2027", HeadlessFx.call(() -> ((Labeled) scene.lookup(".month-title")).getText()));
    assertTrue(
        HeadlessFx.call(() ->
                (String)
                    scene.lookup(".month-days").queryAccessibleAttribute(AccessibleAttribute.TEXT))
            .startsWith("Saturday 2 January 2027"));
    HeadlessFx.type(KeyCode.HOME, KeyCode.RIGHT, KeyCode.ENTER);
    awaitTitle("Tomorrow, Thursday 3 December 2026");
  }

  // --- Keyboard and memory ---------------------------------------------------

  @Test
  void theSidebarIsUsedWithTheKeyboardAndItsGroupsAreRemembered() {
    showDemo();
    HeadlessFx.run(() -> sidebarList().requestFocus());
    HeadlessFx.run(() -> sidebarList().getSelectionModel().select(index("Hearings")));
    HeadlessFx.type(KeyCode.ENTER);
    awaitTitle("Hearings");
    assertTrue(HeadlessFx.call(() -> sidebarList().isFocused()));

    HeadlessFx.type(KeyCode.LEFT, KeyCode.LEFT);
    HeadlessFx.awaitLayout(scene);
    assertFalse(
        HeadlessFx.call(() ->
            workbench.sidebar().rows().stream().anyMatch(row -> row.label().equals("Hearings"))));
    WindowState remembered = HeadlessFx.call(window::state);
    HeadlessFx.run(() -> window.stage().close());

    show(Messages.load(Language.ENGLISH), remembered, 1000, 700);
    awaitReady();
    assertFalse(
        HeadlessFx.call(() ->
            workbench.sidebar().rows().stream().anyMatch(row -> row.label().equals("Hearings"))));
  }

  @Test
  void theTabKeyReachesTheMonthAndTheList() {
    showDemo();
    HeadlessFx.run(() -> scene.lookup(".month-days").requestFocus());
    HeadlessFx.type(KeyCode.TAB);
    assertTrue(HeadlessFx.call(() -> sidebarList().isFocused()));
  }

  // --- Problems and changes --------------------------------------------------

  @Test
  void aMissingFolderIsExplainedAndFoundWhenItComesBack() {
    files.withDemo().withoutSpan();
    files.preferences(
        files
            .read(files.preferencesFile())
            .replace(
                TestWorkspace.quoted(files.root()),
                TestWorkspace.quoted(directory.resolve("moved"))));
    show(Language.ENGLISH, 1000, 700);
    awaitText("A folder is missing");
    assertTrue(
        contentTexts().stream()
            .anyMatch(text -> text.contains(directory.resolve("moved").toString())));
    Snapshots.save("folder-missing", scene);

    files.write(
        directory.resolve("moved/agenda/a.org"),
        "* TODO A\nSCHEDULED: <2026-12-02 Wed>\n".getBytes(StandardCharsets.UTF_8));
    clickButton("Try Again");
    awaitTitle("Today");
    awaitList();
    assertEquals(1, rows());
  }

  @Test
  void invalidPreferencesAreExplained() {
    files.preferences("[workspace]\nroots = [\n");
    show(Language.ENGLISH, 1000, 700);
    awaitText("The preferences have errors");
    assertTrue(contentTexts().stream().anyMatch(text -> text.startsWith("Line ")));
    Snapshots.save("preferences-invalid", scene);

    files.withDemo().withoutSpan();
    clickButton("Try Again");
    awaitTitle("Today");
  }

  @Test
  void invalidPreferencesAreExplainedInFrench() {
    files.preferences("[workspace]\nroots = [\n");
    show(Language.FRENCH, 1000, 700);
    awaitText("Les préférences contiennent des erreurs");
    assertTrue(
        contentTexts().stream()
            .anyMatch(text ->
                text.startsWith("Ligne ") && text.contains("trouvé\u00a0: la fin du fichier")),
        () -> contentTexts().toString());
    Snapshots.save("preferences-invalid-fr", scene);
  }

  private Node notice(String text) {
    return HeadlessFx.call(() ->
        all(scene.lookup(".status-bar"))
            .filter(node -> hasText(node, text) && node.isVisible())
            .findFirst()
            .orElse(null));
  }

  private void awaitNotice(String text) {
    HeadlessFx.waitUntil(
        text,
        () ->
            all(scene.lookup(".status-bar"))
                .anyMatch(node -> hasText(node, text) && node.isVisible()));
    HeadlessFx.awaitLayout(scene);
  }

  @Test
  void preferencesThatChangeReachTheWindowWhichStaysWhereItIs() {
    showDemo();
    choose("Waiting");
    awaitTitle("Waiting");
    awaitList();
    String text = files.read(files.preferencesFile());

    files.preferences(text + "\n[strange]\nkey = 1\n");
    session.refresh();
    awaitNotice("1 warning in the preferences");
    assertEquals("Waiting", title());
    Snapshots.save("preferences-warning-notice", scene);
    HeadlessFx.click(notice("1 warning in the preferences"));
    awaitText("The preferences have warnings");
    assertTrue(contentTexts().stream().anyMatch(line -> line.startsWith("Line ")));
    Snapshots.save("preferences-warning", scene);
    clickButton("Continue");
    awaitTitle("Waiting");

    files.preferences(text + "\n[strange\n");
    session.refresh();
    awaitNotice("1 error in the preferences");
    assertEquals("Waiting", title());

    files.preferences(
        text.replaceFirst("(?m)^language = .*$", "language = \"fr\"")
            .replaceFirst("(?m)^density = .*$", "density = \"compact\"")
            .replace("name = \"Waiting\"", "name = \"Stalled\""));
    session.refresh();
    awaitNotice("Language and shortcuts change at the next start");
    // The view that was shown has gone.
    awaitTitle("Today");
    assertTrue(HeadlessFx.call(() -> scene.getRoot().getStyleClass().contains("compact")));
    awaitSidebar();
    HeadlessFx.waitUntil(
        "views",
        () -> workbench.sidebar().rows().stream().anyMatch(row -> row.label().equals("Stalled")));
  }

  @Test
  void theNextWindowShowsWhatTheLastOneDid() {
    showDemo();
    choose("Waiting");
    awaitTitle("Waiting");
    WindowState state = HeadlessFx.call(window::state);
    assertEquals(Optional.of(new WindowState.ShownView("Waiting")), state.shown());
    HeadlessFx.run(window.stage()::hide);

    show(Messages.load(Language.ENGLISH), state, 1000, 760);
    awaitReady();
    assertEquals("Waiting", title());
    choose("demo.org");
    awaitTitle("ALBA");
    state = HeadlessFx.call(window::state);
    HeadlessFx.run(window.stage()::hide);

    show(Messages.load(Language.ENGLISH), state, 1000, 760);
    awaitTitle("ALBA");
  }

  @Test
  void aFolderWithoutOrgFileSaysSo() {
    files.write("a.txt", "text");
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    show(Language.ENGLISH, 1000, 700);
    awaitText("No Org file found");
  }

  @Test
  void aChangeOfAnotherProgramReachesTheListTheCountsAndTheStatus() {
    showDemo();
    choose("Waiting");
    awaitTitle("Waiting");
    awaitList();
    int before = rows();

    files.write(
        files.demo(),
        (files.read(files.demo()).stripTrailing() + "\n* AWAITING Added\n")
            .getBytes(StandardCharsets.UTF_8));
    files.refresh(session, files.demo());

    HeadlessFx.waitUntil(
        "one more row", () -> workbench.list().list().listProperty().get().rows() == before + 1);
    HeadlessFx.waitUntil(
        "count",
        () -> workbench.sidebar().rows().get(index("Waiting")).count().equals("" + (before + 1)));
    assertEquals("Waiting", title());
  }

  @Test
  void everyTextComesFromTheMessages() {
    files.withDemo().withoutSpan();
    show(new Messages(Language.ENGLISH, key -> "[" + key + "]"), WindowState.DEFAULT, 1000, 700);
    awaitReady();
    List<String> names =
        HeadlessFx.call(() ->
            workbench.sidebar().rows().stream()
                .filter(row -> row.key() instanceof SidebarItem.Section)
                .map(Row::label)
                .toList());
    assertEquals(
        List.of("[sidebar.views]", "[sidebar.files]", "[sidebar.categories]", "[sidebar.tags]"),
        names);
    assertEquals("[view.today]", title());
  }

  // --- Narrow ----------------------------------------------------------------

  @Test
  void aNarrowWindowInFrench() {
    withPlans();
    show(Language.FRENCH, 700, 700);
    awaitReady();
    choose("To bill");
    awaitTitle("To bill");
    awaitList();
    Node pane = HeadlessFx.call(() -> scene.lookup(".sidebar-pane"));
    HeadlessFx.run(() -> {
      double right = pane.localToScene(pane.getLayoutBounds()).getMaxX();
      for (Node count : scene.getRoot().lookupAll(".sidebar-count")) {
        assertTrue(count.localToScene(count.getLayoutBounds()).getMaxX() <= right);
      }
    });
    Snapshots.save("demo-narrow-fr", scene);

    choose("demo.org");
    awaitTitle("ALBA");
    awaitOutline("CNALBA");
    HeadlessFx.run(() -> window.commands().get(CommandId.UNFOLD_ALL).run());
    HeadlessFx.run(() -> window.commands().get(CommandId.BODY_PREVIEW).run());
    HeadlessFx.waitUntil(
        "texts",
        () ->
            workbench.outline().outline().list().listProperty().get().items().stream()
                .anyMatch(BodyLine.class::isInstance));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("demo-outline-narrow-fr", scene);
  }

  // --- Preferences -----------------------------------------------------------

  /** The keywords that the rows of the list show. */
  private Set<String> keywords() {
    return workbench.list().list().listProperty().get().items().stream()
        .filter(EntryRow.class::isInstance)
        .flatMap(row -> ((EntryRow) row).keyword().stream())
        .map(keyword -> keyword.word())
        .collect(Collectors.toSet());
  }

  private static Optional<Stage> preferencesStage() {
    return Window.getWindows().stream()
        .filter(Stage.class::isInstance)
        .map(Stage.class::cast)
        .filter(stage -> "Preferences".equals(stage.getTitle()))
        .findFirst();
  }

  @Test
  void thePreferencesOpenFromThePalette() {
    files.withDemo().withoutSpan();
    show(Language.ENGLISH, 700, 700);
    awaitReady();
    HeadlessFx.typeShortcut(KeyCode.K);
    HeadlessFx.run(() -> ((TextField) scene.lookup(".palette-field")).setText("preferences"));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.type(KeyCode.ENTER);
    assertTrue(HeadlessFx.call(() -> preferencesStage().orElseThrow().isShowing()));
  }

  @Test
  void aWordDeclaredInThePreferencesBecomesAKeywordOfTheList() {
    withPlans();
    files.write("agenda/more.org", "* BLOCKED The delivery\nSCHEDULED: <2026-12-02 Wed>\n");
    show(Language.ENGLISH, 700, 700);
    awaitReady();
    assertFalse(HeadlessFx.call(this::keywords).contains("BLOCKED"));

    HeadlessFx.typeShortcut(KeyCode.COMMA);
    Stage preferences = HeadlessFx.call(() -> preferencesStage().orElseThrow());
    HeadlessFx.awaitLayout(HeadlessFx.call(preferences::getScene));
    HeadlessFx.run(() -> {
      Scene shown = preferences.getScene();
      ((ListView<?>) shown.lookup(".preference-navigation")).getSelectionModel().select(1);
      TextArea active = (TextArea) shown.lookup(".preference-page .text-area");
      active.setText(active.getText() + " BLOCKED");
      active.requestFocus();
      shown.lookup(".preference-navigation").requestFocus();
    });

    HeadlessFx.waitUntil("keyword", () -> keywords().contains("BLOCKED"));
    HeadlessFx.run(() -> window.stage().hide());
    HeadlessFx.waitUntil("closed", () -> !preferences.isShowing());
  }

  /** Opens the window of the preferences on the pane of the agenda and returns its fields. */
  private List<TextField> agendaFields() {
    files.withDemo().withoutSpan();
    show(Language.ENGLISH, 700, 700);
    awaitReady();
    HeadlessFx.typeShortcut(KeyCode.COMMA);
    Stage preferences = HeadlessFx.call(() -> preferencesStage().orElseThrow());
    HeadlessFx.awaitLayout(HeadlessFx.call(preferences::getScene));
    HeadlessFx.waitUntil("focused", preferences::isFocused);
    return HeadlessFx.call(() -> {
      Scene shown = preferences.getScene();
      ListView<?> panes = (ListView<?>) shown.lookup(".preference-navigation");
      panes.getSelectionModel().select(8);
      // The other fields are hidden until a value of their own is chosen.
      return all(shown.lookup(".preference-page"))
          .filter(node -> node instanceof TextField && node.isVisible())
          .map(TextField.class::cast)
          .toList();
    });
  }

  private static void type(TextField field, String text) {
    HeadlessFx.run(() -> {
      field.requestFocus();
      assertTrue(field.isFocused());
      field.setText(text);
    });
  }

  /** Quits as the command does, up to the end of JavaFX, which the other tests still need. */
  private void quit() {
    CountDownLatch end = new CountDownLatch(1);
    HeadlessFx.run(() ->
        workbench.quit(() -> {
          // As the end of the JVM does. What came later would not be written.
          session.close();
          end.countDown();
        }));
    HeadlessFx.waitUntil("end", () -> end.getCount() == 0);
    session.closed().toCompletableFuture().join();
  }

  @Test
  void whatIsTypedInThePreferencesIsWrittenBeforeTheEnd() {
    List<TextField> fields = agendaFields();
    String before = files.read(files.preferencesFile());
    assertEquals("20", HeadlessFx.call(fields.get(1)::getText));
    type(fields.get(1), "21");
    assertEquals(before, files.read(files.preferencesFile()));

    quit();
    assertEquals(
        before.replace("day_end_hour = 20", "day_end_hour = 21"),
        files.read(files.preferencesFile()));
  }

  @Test
  void whatTheFileRefusesIsDroppedAtTheEndAndNothingElse() {
    List<TextField> fields = agendaFields();
    String before = files.read(files.preferencesFile());
    type(fields.get(1), "29");
    // It waits for a value that makes it valid; the second attempt writes the other one alone.
    type(fields.get(2), "45");

    quit();
    assertEquals(
        before.replace("default_event_minutes = 60", "default_event_minutes = 45"),
        files.read(files.preferencesFile()));
  }

  @Test
  void aTextThatTheFileRefusesLeavesItAsItWas() {
    List<TextField> fields = agendaFields();
    String before = files.read(files.preferencesFile());
    type(fields.get(1), "evening");
    quit();
    assertEquals(before, files.read(files.preferencesFile()));
  }

  /** Whichever of the two windows is closed, the one of the preferences stays until it is done. */
  @Test
  void whatIsTypedIsWrittenWhenAWindowIsClosed() {
    List<TextField> fields = agendaFields();
    String before = files.read(files.preferencesFile());
    Stage preferences = HeadlessFx.call(() -> preferencesStage().orElseThrow());
    type(fields.get(1), "21");
    HeadlessFx.run(() -> {
      preferences.fireEvent(new WindowEvent(preferences, WindowEvent.WINDOW_CLOSE_REQUEST));
      assertTrue(preferences.isShowing());
    });
    HeadlessFx.waitUntil("closed", () -> !preferences.isShowing());
    String after = before.replace("day_end_hour = 20", "day_end_hour = 21");
    assertEquals(after, files.read(files.preferencesFile()));

    HeadlessFx.typeShortcut(KeyCode.COMMA);
    HeadlessFx.waitUntil("focused", preferences::isFocused);
    TextField again =
        HeadlessFx.call(() ->
            all(preferences.getScene().lookup(".preference-page"))
                .filter(node -> node instanceof TextField field && field.getText().equals("21"))
                .map(TextField.class::cast)
                .findFirst()
                .orElseThrow());
    type(again, "22");
    HeadlessFx.run(() -> {
      window.stage().hide();
      assertTrue(preferences.isShowing());
    });
    HeadlessFx.waitUntil("closed", () -> !preferences.isShowing());
    assertEquals(
        after.replace("day_end_hour = 21", "day_end_hour = 22"),
        files.read(files.preferencesFile()));
  }

  /** What writes the Org files goes on, also when the file had an error before the change. */
  @Test
  void anEntryIsChangedAfterAChangeOfTheInterface() {
    files.withDemo().withoutSpan();
    files.write("a.org", "* TODO A\n");
    show(Language.ENGLISH, 700, 700);
    awaitReady();
    String text = files.read(files.preferencesFile());
    files.preferences("[ui");
    session.refresh();
    TestWorkspace.await(session, state -> state.hasInvalidPreferences());
    // The error stopped the writing, and goes with the same reading as the change.
    files.preferences(text.replace("theme = \"system\"", "theme = \"dark\""));
    session.refresh();
    TestWorkspace.await(
        session, state -> state.preferences().ui().theme() != InterfacePreferences.Theme.SYSTEM);
    choose("a.org");
    awaitTitle("a.org");
    HeadlessFx.waitUntil(
        "rows", () -> workbench.outline().outline().list().listProperty().get().rows() == 1);
    HeadlessFx.run(() -> workbench.outline().outline().list().select(_ -> true));
    HeadlessFx.waitUntil(
        "available", () -> !window.commands().get(CommandId.MARK_DONE).disabled().get());
    HeadlessFx.run(window.commands().get(CommandId.MARK_DONE)::run);
    HeadlessFx.waitUntil(
        "written", () -> files.read(files.root().resolve("a.org")).startsWith("* DONE A"));
  }
}
