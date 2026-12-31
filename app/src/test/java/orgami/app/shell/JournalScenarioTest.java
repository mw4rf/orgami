package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static orgami.app.shell.EntryWindow.fx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Paint;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.calendar.Period;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.FoundRow;
import orgami.app.journal.PageSubject;
import orgami.app.journal.PaneHost;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.DecodedPng;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PreferencePages;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.ItemPlace;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.SetDate;
import orgami.engine.operations.SetState;
import orgami.engine.operations.ToggleCheckbox;
import orgami.engine.operations.When;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * The demonstration of plan/M12.md from its first step to its last, in one window, on a copy of the
 * sample with a few invented files beside it. After each step every Org file is what the step asked
 * for, and no other byte has changed.
 */
@ExtendWith(HeadlessFx.class)
class JournalScenarioTest {
  private static final LocalDate TODAY = LocalDate.of(2027, 2, 2);
  private static final LocalDate TOMORROW = TODAY.plusDays(1);
  private static final LocalDateTime NOW = TODAY.atTime(9, 30);

  private static final String VISIT = "Visit of the building site";
  private static final String QUOTES = "Compare the quotes of the painters";
  private static final String BENCH = "Sand the bench";
  private static final String HOUSE_FILE = "agenda/house.org";
  private static final String PLAN_FILE = "notes/plan.org";
  private static final String TOOLS_FILE = "notes/tools.org";

  /** The sample wants an identifier for every entry of a file that is written: they are there. */
  private static final String HOUSE =
      """
      #+title: House by the lake
      * House by the lake
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000001
      :END:
      ** TODO Visit of the building site
      SCHEDULED: <2027-02-03 Wed 10:30-12:00>
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000002
      :END:
      The scaffold is up on the south side. The rooms are on [[file:../notes/plan.org][the plan]].

      - [X] Way to the yard
      - [ ] Height of the rails
      ** TODO Compare the quotes of the painters
      SCHEDULED: <2027-02-03 Wed>
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000003
      :END:
      ** TODO Sand the bench :bench:
      SCHEDULED: <2027-02-02 Tue 14:00-15:30>
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000004
      :END:
      The long side first. The grain is on the list of [[file:../notes/tools.org][the tools]].
      ** DONE Review of the drawings
      SCHEDULED: <2027-02-02 Tue 08:30-09:15>
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000005
      :END:
      ** TODO Oil for the bench :bench:
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000006
      :END:
      """;

  private static final String PLAN =
      """
      #+title: Plan of the lake room
      The window goes to the south. What is needed is among [[file:tools.org][the tools]].

      * Walls
      - [X] North
      - [ ] South
      * Floor
      Larch, laid along the room.
      """;

  private static final String TOOLS =
      """
      #+title: Tools
      * Sandpaper :bench:
      | Grain | For   |
      |-------+-------|
      |    80 | first |
      |   180 | last  |
      * Saws
      They hang by the door.
      """;

  private static final String NOTE =
      """
      #+title: 2027-02-02
      Frost on the panes this morning. More on [[file:../notes/plan.org][the plan]].

      - [ ] Ask who lends a small digger
      """;

  private static final String NOTE_OF_TOMORROW =
      """
      #+title: 2027-02-03
      The key is with the neighbours.
      """;

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  /** Every Org file as it has to be. */
  private final Map<Path, String> expected = new TreeMap<>();

  private Path house;

  /** The preferences before the first step. */
  private String chosen;

  @AfterEach
  void close() {
    hide();
    files.close();
  }

  // --- The window --------------------------------------------------------------

  private void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    files.clock = Clock.fixed(Instant.parse("2027-02-02T09:30:00Z"), ZoneOffset.UTC);
    Sample.FIRST.copyTo(files);
    house = files.write(HOUSE_FILE, HOUSE);
    files.write(PLAN_FILE, PLAN);
    files.write(TOOLS_FILE, TOOLS);
    files.write("journal/2027-02-02.org", NOTE);
    files.write("journal/2027-02-03.org", NOTE_OF_TOMORROW);
    expected.putAll(tree());
    chosen = files.read(files.preferencesFile());
    assertFalse(chosen.contains("\nlayout ="), "the layout is the one of a new installation");
    assertFalse(chosen.contains("\npalette ="));
  }

  private void open() {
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
    HeadlessFx.show(window.stage(), 1000, 700);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    awaitPage();
  }

  private void hide() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
      window = null;
    }
  }

  private void awaitPage() {
    // What is shown may ask for more, such as the links of a page.
    for (int i = 0; i < 2; i++) {
      HeadlessFx.waitUntil("page", this::isComplete);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private boolean isComplete() {
    Node found = workbench.foundPage().node();
    return found.getScene() != null && EntryWindow.isInSight(found)
        ? workbench.foundPage().isReady()
        : workbench.isComplete();
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    awaitPage();
  }

  private void type(KeyCode key) {
    HeadlessFx.type(key);
    HeadlessFx.awaitLayout(scene);
  }

  /** Types a text, with the two events that each letter of a real keyboard has. */
  private void write(String text) {
    HeadlessFx.run(() ->
        text.chars()
            .mapToObj(Character::toString)
            .forEach(letter -> {
              fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED);
              fire(KeyEvent.KEY_TYPED, letter);
            }));
    HeadlessFx.awaitLayout(scene);
  }

  private void fire(EventType<KeyEvent> type, String letter) {
    Event.fireEvent(
        scene.getFocusOwner(),
        new KeyEvent(type, letter, "", KeyCode.UNDEFINED, false, false, false, false));
  }

  // --- What is on the disk -------------------------------------------------------

  private Map<Path, String> tree() {
    Map<Path, String> found = new TreeMap<>();
    try (Stream<Path> all = Files.walk(files.root())) {
      all.filter(file -> file.toString().endsWith(".org"))
          .forEach(file -> found.put(file, files.read(file)));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return found;
  }

  /** What an operation of the engine makes of the file of the house. */
  private String after(Operation operation, String title) {
    return Sample.after(
        operation,
        session.stateProperty().get().preferences(),
        house,
        expected.get(house),
        Sample.index(entry(title)),
        NOW);
  }

  private EntryInfo entry(String title) {
    return Sample.only(session, one -> one.title().equals(title));
  }

  /** Waits until the file of the house has a text and the window has read it. */
  private void awaitHouse(String text) {
    assertNotEquals(expected.get(house), text, "the step changes something");
    HeadlessFx.waitUntil("written", () -> files.read(house).equals(text));
    TestWorkspace.await(
        session,
        state ->
            state.content().outline(house).stream()
                .anyMatch(one -> one.file().document().text().equals(text)));
    awaitPage();
    expected.put(house, text);
    assertNothingElse("the change");
  }

  private void assertNothingElse(String step) {
    assertEquals(expected, tree(), step);
    assertEquals(List.of(), fx(() -> List.copyOf(window.banners().banners())), step);
  }

  // --- What is in sight ------------------------------------------------------------

  private Stream<Node> inSight() {
    return EntryWindow.all(scene.getRoot()).filter(EntryWindow::isInSight);
  }

  private Stream<Node> inSight(String styleClass) {
    return inSight().filter(node -> node.getStyleClass().contains(styleClass));
  }

  private boolean isThere(String styleClass) {
    return fx(() -> inSight(styleClass).findAny().isPresent());
  }

  private String text(String styleClass) {
    return fx(
        () -> inSight(styleClass).map(node -> ((Labeled) node).getText()).findFirst().orElse(""));
  }

  private List<String> tabs() {
    return fx(() ->
        inSight("top-bar-tab")
            .map(ToggleButton.class::cast)
            .filter(ToggleButton::isSelected)
            .map(Labeled::getText)
            .toList());
  }

  /** The title of the entry of a page, or the name of its file. */
  private static String shown(PaneHost page) {
    return fx(() -> shown(page.pane().shownProperty().get()));
  }

  private static String shown(Optional<PageSubject> of) {
    return of.map(subject ->
            switch (subject) {
              case PageSubject.OfEntry(EntryInfo entry) -> entry.title();
              case PageSubject.OfFile(Path path) -> path.getFileName().toString();
            })
        .orElse("");
  }

  private void awaitShown(PaneHost page, String name) {
    HeadlessFx.waitUntil(name, () -> isShowing(page) && name.equals(shown(page)));
    awaitPage();
  }

  private static boolean isShowing(PaneHost page) {
    return page.pane().getScene() != null && EntryWindow.isInSight(page.pane());
  }

  private Node line(String title) {
    return inSight("journal-row")
        .filter(row ->
            EntryWindow.all(row)
                .anyMatch(node ->
                    node.getStyleClass().contains("journal-row-title")
                        && ((Text) node).getText().equals(title)))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no line " + title));
  }

  private static Node part(Node node, String styleClass) {
    return EntryWindow.all(node)
        .filter(one -> one.getStyleClass().contains(styleClass))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no " + styleClass));
  }

  private static Node box(PaneHost page, String text) {
    return EntryWindow.all(page.pane())
        .filter(node -> node.getStyleClass().contains("page-box"))
        .filter(node -> node.getAccessibleText().startsWith(text))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no box " + text));
  }

  private static boolean says(PaneHost page, String text) {
    return EntryWindow.all(page.pane())
        .filter(EntryWindow::isInSight)
        .anyMatch(node -> node instanceof Text one && one.getText().contains(text));
  }

  private Node chip(String title) {
    return inSight("entry-chip")
        .filter(node -> String.valueOf(node.getAccessibleText()).contains(title))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no bar " + title));
  }

  /** The middle of the line of a day of the week, from the top of the scene. */
  private double lineOf(int day) {
    return fx(() ->
        EntryWindow.all(workbench.calendar().lines())
            .filter(node -> node.getStyleClass().contains("day-heading"))
            .filter(Node::isVisible)
            .sorted(Comparator.comparing(Node::getLayoutY))
            .skip(day)
            .findFirst()
            .map(node -> node.localToScene(node.getLayoutBounds()).getCenterY())
            .orElseThrow());
  }

  private void chooseNote(String name) {
    clickNote(workbench.wikiView(), fx(() -> workbench.wikiView().lines().rows()), name);
    awaitShown(workbench.wikiView(), Path.of(name).getFileName().toString());
  }

  /** Clicks the line that a note has in a list of the sidebar or in the column of the Wiki. */
  private void clickNote(Node pane, List<Row> rows, String name) {
    int index =
        rows.stream()
            .map(Row::key)
            .toList()
            .indexOf(new SidebarItem.Note(files.root().resolve(name)));
    assertTrue(index >= 0, "the note has a line");
    ListView<?> list = fx(() -> (ListView<?>) pane.lookup(".sidebar-list"));
    HeadlessFx.run(() -> list.scrollTo(index));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(
        scene,
        () ->
            list.lookupAll(".sidebar-row").stream()
                .filter(node ->
                    node instanceof ListCell<?> cell && !cell.isEmpty() && cell.getIndex() == index)
                .findFirst()
                .orElseThrow()
                .lookup(".sidebar-name"));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> list.scrollTo(0));
  }

  // --- The search --------------------------------------------------------------------

  private static String title(FoundRow row) {
    return row.entry()
        .map(EntryInfo::title)
        .orElseGet(() -> row.file().file().path().getFileName().toString());
  }

  private List<String> results() {
    return fx(() ->
        workbench.foundPage().list().getItems().stream().map(JournalScenarioTest::title).toList());
  }

  private void search(String query) {
    run(CommandId.SEARCH);
    HeadlessFx.waitUntil("field", () -> workbench.foundPage().field().isFocused());
    write(query);
    HeadlessFx.waitUntil("results", workbench.foundPage()::isReady);
    awaitPage();
  }

  private void chooseResult(String title) {
    for (int i = 0; i < results().size() && !title.equals(selectedResult()); i++) {
      type(KeyCode.DOWN);
    }
    assertEquals(title, selectedResult());
    awaitPage();
  }

  private String selectedResult() {
    return fx(() ->
        workbench.foundPage().selectedProperty().get().map(JournalScenarioTest::title).orElse(""));
  }

  // --- The preferences -----------------------------------------------------------------

  private Optional<Stage> preferences() {
    return fx(() ->
        Window.getWindows().stream()
            .filter(Stage.class::isInstance)
            .map(Stage.class::cast)
            .filter(stage ->
                stage.isShowing() && messages.text("preferences.title").equals(stage.getTitle()))
            .findFirst());
  }

  private void chooseInThePreferences(String page, String key, String choice) {
    HeadlessFx.run(window.commands().get(CommandId.PREFERENCES)::run);
    HeadlessFx.waitUntil("preferences", () -> preferences().isPresent());
    Scene shown = fx(() -> preferences().orElseThrow().getScene());
    HeadlessFx.awaitLayout(shown);
    String name = messages.text(key);
    HeadlessFx.run(() -> PreferencePages.show(shown, page));
    HeadlessFx.awaitLayout(shown);
    HeadlessFx.run(() -> choose(field(shown, name).orElseThrow(), choice));
  }

  private static Optional<ComboBox<?>> field(Scene shown, String name) {
    return fx(() ->
        EntryWindow.all(shown.getRoot())
            .filter(ComboBox.class::isInstance)
            .<ComboBox<?>>map(node -> (ComboBox<?>) node)
            .filter(box -> name.equals(box.getAccessibleText()))
            .findFirst());
  }

  private static <T> void choose(ComboBox<T> field, String choice) {
    field.setValue(
        field.getItems().stream()
            .filter(item -> choice.equals(field.getConverter().toString(item)))
            .findFirst()
            .orElseThrow());
  }

  /** The preferences are those of the user with these lines more, wherever they are. */
  private void assertPreferences(String... lines) {
    String text = files.read(files.preferencesFile());
    for (String line : lines) {
      assertTrue(text.contains("\n" + line + "\n"), line);
      text = text.replace(line + "\n", "");
    }
    assertEquals(chosen, text);
  }

  private Paint background() {
    return fx(() -> {
      scene.getPreferences().setColorScheme(ColorScheme.LIGHT);
      scene.getRoot().applyCss();
      Paint found = ((Region) scene.getRoot()).getBackground().getFills().getFirst().getFill();
      scene.getPreferences().setColorScheme(null);
      return found;
    });
  }

  // --- The scenario ------------------------------------------------------------------------

  @Test
  void theDemonstrationOfTheJournalLayout() throws IOException {
    prepare();
    open();
    journal();
    agenda();
    wiki();
    search();
    otherColoursAndPanes();
    assertFalse(fx(workbench::hasFailed));
  }

  private void journal() {
    // The window opens on today, with its note.
    awaitShown(workbench.journalView(), "2027-02-02.org");
    assertEquals(List.of("Journal"), tabs());
    assertEquals("2", text("day-column-number"));
    assertEquals("Tuesday", text("day-column-weekday"));
    assertFalse(isThere("sidebar-pane") || isThere("inspector-pane"));
    assertTrue(isThere("day-now-time"), "the line of now");
    assertEquals("2027-02-02.org", text("status-file"));
    assertEquals("Saved", text("status-text"));

    // Another day of the week, and a line of it.
    HeadlessFx.click(fx(() -> inSight("week-day").toList().get(2)));
    awaitShown(workbench.journalView(), "2027-02-03.org");
    assertEquals("3", text("day-column-number"));
    assertFalse(isThere("day-now-time"));
    HeadlessFx.click(scene, () -> part(line(VISIT), "journal-row-title"));
    awaitPage();
    assertEquals("2027-02-03.org", shown(workbench.journalView()), "the note stays");
    assertTrue(isThere("open-line"), "the line is open in its place");
    type(KeyCode.LEFT);
    assertFalse(isThere("open-line"));
    type(KeyCode.ENTER);
    awaitShown(workbench.journalView(), VISIT);
    assertEquals("house.org", text("status-file"));
    assertNothingElse("looking writes nothing");
    Snapshots.save("m12-journal", scene);

    // A box of its page, as the editor checks it.
    HeadlessFx.click(scene, () -> box(workbench.journalView(), "Height of the rails"));
    String checked = HOUSE.replace("[ ] Height", "[X] Height");
    String own = Sample.ownText(entry(VISIT));
    int line = (int) own.substring(0, own.indexOf("- [ ] Height")).lines().count();
    assertEquals(
        checked,
        after(new ToggleCheckbox(ItemPlace.inEntry(line, "- [ ] Height of the rails")), VISIT));
    awaitHouse(checked);
    HeadlessFx.waitUntil(
        "checked",
        () ->
            box(workbench.journalView(), "Height of the rails")
                .getAccessibleText()
                .contains(", checked"));

    // The pencil, a line more, and back.
    HeadlessFx.click(scene, () -> part(workbench.journalView().pane(), "page-pencil"));
    HeadlessFx.waitUntil(
        "editor",
        () ->
            workbench.journalView().pane().isEditor()
                && workbench.notes().editor().focusedProperty().get());
    String place = "[[file:../notes/plan.org][the plan]].";
    HeadlessFx.run(() -> {
      var editor = workbench.notes().editor();
      editor.moveTo(editor.text().indexOf(place) + place.length());
    });
    type(KeyCode.ENTER);
    write("The key is with the neighbours.");
    assertEquals("Modified", text("status-text"));
    type(KeyCode.ESCAPE);
    awaitHouse(checked.replace(place + "\n", place + "\nThe key is with the neighbours.\n"));
    HeadlessFx.waitUntil("page", () -> !workbench.journalView().pane().isEditor());
    awaitShown(workbench.journalView(), VISIT);
    HeadlessFx.waitUntil(
        "the line on the page", () -> says(workbench.journalView(), "The key is with"));
    assertEquals("Saved", text("status-text"));

    // A line of To do is done.
    String done = after(new SetState(Optional.of("DONE"), new NoteInput.Unasked()), QUOTES);
    assertTrue(done.contains("** DONE " + QUOTES + "\nCLOSED: [2027-02-02 "), done);
    HeadlessFx.click(scene, () -> part(line(QUOTES), "day-mark-box"));
    awaitHouse(done);
  }

  private void agenda() {
    // The week by lines; a bar goes to the day after.
    run(CommandId.SHOW_AGENDA);
    assertEquals(List.of("Agenda"), tabs());
    assertEquals(Period.Kind.WEEK, fx(() -> workbench.calendar().kind()));
    HeadlessFx.click(scene, () -> chip(VISIT));
    awaitShown(workbench.agendaView(), VISIT);
    assertTrue(fx(() -> says(workbench.agendaView(), "The scaffold is up")));
    Snapshots.save("m12-agenda-week", scene);
    String moved =
        after(
            new SetDate(
                PlanningKeyword.SCHEDULED,
                new When(
                    OrgDate.of(TOMORROW.plusDays(1)),
                    Optional.of(new ClockTime(10, 30)),
                    Optional.of(new ClockTime(12, 0))),
                Optional.empty(),
                Optional.empty(),
                new NoteInput.Unasked()),
            VISIT);
    assertTrue(moved.contains("SCHEDULED: <2027-02-04 Thu 10:30-12:00>\n"), moved);
    HeadlessFx.drag(fx(() -> chip(VISIT)), 0, lineOf(3) - lineOf(2));
    awaitHouse(moved);
    double middle =
        fx(() -> {
          Node bar = chip(VISIT);
          return bar.localToScene(bar.getLayoutBounds()).getCenterY();
        });
    assertTrue(lineOf(2) < middle && middle < lineOf(4), "the bar is on its new day");

    // A day of the month, opened and closed.
    run(CommandId.SHOW_MONTH);
    HeadlessFx.run(() -> {
      workbench.calendar().month().goTo(TODAY);
      workbench.calendar().requestFocus();
    });
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("the day", () -> opened().equals(Optional.of(TODAY)));
    awaitPage();
    assertTrue(
        fx(() ->
                inSight("day-glance")
                    .flatMap(node -> node.lookupAll(".journal-row-title").stream())
                    .map(node -> ((Text) node).getText())
                    .toList())
            .contains(BENCH));
    assertEquals(
        "2027-02-02.org",
        fx(() -> shown(workbench.openedBand().orElseThrow().pane().shownProperty().get())));
    Snapshots.save("m12-agenda-month", scene);
    HeadlessFx.click(scene, () -> inSight("band-close").findFirst().orElseThrow());
    HeadlessFx.awaitLayout(scene);
    assertEquals(Optional.empty(), opened());
    assertFalse(isThere("day-glance"));
    assertNothingElse("the month");
  }

  private Optional<LocalDate> opened() {
    return fx(() -> workbench.calendar().month().openedDayProperty().get());
  }

  private void wiki() {
    run(CommandId.SHOW_WIKI);
    assertEquals(List.of("Wiki"), tabs());
    chooseNote(PLAN_FILE);
    assertEquals("plan.org", text("status-file"));
    HeadlessFx.waitUntil(
        "links to here",
        () ->
            workbench.wikiView().pane().links().stream()
                .anyMatch(one -> VISIT.equals(one.getText())));
    awaitPage();
    Snapshots.save("m12-wiki", scene);

    HeadlessFx.click(
        scene,
        () ->
            EntryWindow.all(workbench.wikiView().pane())
                .filter(node -> node.getStyleClass().contains("page-run"))
                .filter(node -> node instanceof Text one && one.getText().contains("the tools"))
                .findFirst()
                .orElseThrow());
    awaitShown(workbench.wikiView(), "tools.org");
    assertEquals(List.of("Wiki"), tabs(), "a link stays in the Wiki");
    run(CommandId.GO_BACK);
    awaitShown(workbench.wikiView(), "plan.org");
    assertNothingElse("the Wiki");
  }

  private void search() {
    search(":bench:");
    assertEquals(List.of(), tabs());
    // The heading of a note has the tag too: theSearchFindsTheNotesOutsideTheAgenda is about it.
    assertEquals(List.of(BENCH, "Oil for the bench"), results().subList(0, 2), "by day first");
    chooseResult(BENCH);
    HeadlessFx.waitUntil(
        "preview",
        () ->
            inSight("found-preview")
                .flatMap(EntryWindow::all)
                .anyMatch(node ->
                    node instanceof Text one && one.getText().contains("The long side first")));
    awaitPage();
    Snapshots.save("m12-search", scene);

    // An entry with a date opens in the Journal on its day.
    type(KeyCode.ENTER);
    awaitShown(workbench.journalView(), BENCH);
    assertEquals(List.of("Journal"), tabs());
    assertEquals("2", text("day-column-number"));
    assertNothingElse("the search");
  }

  /**
   * The sample leaves its notes out of the agenda, with an area that has {@code agenda = false}.
   * The page of the search finds them all the same, after the entries.
   */
  @Test
  void theSearchFindsTheNotesOutsideTheAgenda() {
    prepare();
    open();
    search(":bench:");
    assertEquals(List.of(BENCH, "Oil for the bench", "Sandpaper"), results());
  }

  private void otherColoursAndPanes() throws IOException {
    final Paint garnet = background();
    chooseInThePreferences("appearance/theme", "preferences.field.ui.palette", "Slate");
    TestWorkspace.await(session, state -> state.preferences().ui().palette().equals("slate"));
    awaitPage();
    assertPreferences("palette = \"slate\"");
    final Paint slate = background();
    assertNotEquals(garnet, slate);
    assertTrue(isThere("top-bar"), "the layout stays");

    chooseInThePreferences("appearance/layout", "preferences.field.ui.layout", "Three panes");
    TestWorkspace.await(session, state -> state.preferences().ui().layout() == Layout.PANES);
    HeadlessFx.run(() -> preferences().orElseThrow().hide());
    awaitPage();
    assertPreferences("palette = \"slate\"", "layout = \"panes\"");
    assertThreePanes(slate);
    Snapshots.Images changed = theSameDay("m12-panes");
    final List<String> sidebar = sidebar();
    assertNothingElse("the three panes");

    // A window that starts so, with the colours of its layout, is the same to the last point.
    hide();
    files.preferences(chosen.replace("\n[ui]\n", "\n[ui]\nlayout = \"panes\"\n"));
    open();
    assertThreePanes(slate);
    // The group Recent of the sidebar has the notes that were read in the Wiki.
    for (String name : List.of(TOOLS_FILE, PLAN_FILE)) {
      clickNote(
          fx(() -> scene.lookup(".sidebar-pane")), fx(() -> workbench.sidebar().rows()), name);
      HeadlessFx.waitUntil(
          "editor", () -> workbench.notes().file().equals(Optional.of(files.root().resolve(name))));
    }
    Snapshots.Images started = theSameDay("m12-panes-started");
    assertEquals(sidebar, sidebar());
    assertSameImage(started.light(), changed.light());
    assertSameImage(started.dark(), changed.dark());
    assertEquals(expected, tree());
  }

  /**
   * Compares two images but for the scroll bar of the sidebar: JavaFX guesses the length of its
   * thumb from the lines that were drawn so far, which are others in a window that was used.
   */
  private void assertSameImage(Path expected, Path actual) throws IOException {
    DecodedPng one = DecodedPng.decode(Files.readAllBytes(expected));
    DecodedPng other = DecodedPng.decode(Files.readAllBytes(actual));
    assertEquals(one.width(), other.width());
    assertEquals(one.height(), other.height());
    Bounds bar =
        fx(() -> {
          Node node = scene.lookup(".sidebar-pane").lookup(".scroll-bar:vertical");
          return node.localToScene(node.getLayoutBounds());
        });
    assertTrue(bar.getWidth() < 20, "nothing else is left out");
    for (int i = 0; i < one.argb().length; i++) {
      int x = i % one.width();
      int y = i / one.width();
      if (one.argb()[i] != other.argb()[i] && !bar.contains(x + 0.5, y + 0.5)) {
        fail(actual.getFileName() + " differs at " + x + ", " + y);
      }
    }
  }

  private List<String> sidebar() {
    return fx(() -> workbench.sidebar().rows().stream().map(Row::label).toList());
  }

  private void assertThreePanes(Paint colour) {
    assertTrue(isThere("window-header"));
    assertTrue(isThere("sidebar-pane") && isThere("inspector-pane"));
    assertFalse(isThere("top-bar") || isThere("top-bar-tab"));
    assertEquals(colour, background());
  }

  /** The day of the Journal as this layout shows it: the note, and the list of the day beside. */
  private Snapshots.Images theSameDay(String name) {
    run(CommandId.SHOW_DAY_NOTE);
    HeadlessFx.waitUntil("day", () -> workbench.dayPage().node().getScene() != null);
    run(CommandId.GO_TODAY);
    awaitPage();
    return Snapshots.save(name, scene);
  }
}
