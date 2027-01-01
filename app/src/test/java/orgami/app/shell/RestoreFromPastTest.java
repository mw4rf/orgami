package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.PickResult;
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
import orgami.app.controls.ChangeSheet;
import orgami.app.editor.EditorControl;
import orgami.app.history.Against;
import orgami.app.history.PastView;
import orgami.app.history.RestoreSheet;
import orgami.app.history.Sight;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.note.DiscardSheet;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.sync.GitSync;

/**
 * A version, an entry and a passage brought back from the past of a note, in the window: the bytes
 * of the file after each, after its undo and after its redo, and what is refused.
 */
@ExtendWith(HeadlessFx.class)
class RestoreFromPastTest {
  /** Invented. */
  private static final String FIRST =
      """
      #+title: House by the lake
      * House by the lake
      ** TODO Visit of the building site
      The scaffold is up on the south side.
      The ladder is still at the back of the yard.
      The gate is open.
      ** Old plan of the garden
      :PROPERTIES:
      :ID: old-plan
      :END:
      A pond and three trees.
      *** The pond
      Two metres.
      ** Material
      Sand and lime.
      * Shed
      ** Tools
      A saw.
      """;

  private static final String PLAN =
      FIRST.substring(FIRST.indexOf("** Old plan"), FIRST.indexOf("** Material"));
  private static final String LADDER = "The ladder is still at the back of the yard.\n";

  private static final String SECOND =
      FIRST.replace(LADDER, "").replace(PLAN, "").replace("TODO Visit", "DONE Visit");
  private static final String NOW =
      SECOND.replace("Sand and lime.", "Sand, lime and water.")
          + "** Paint\nGreen.\n* Neighbour\nHe is away.\n";

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private TestRepositories repositories;
  private Path house;
  private Path other;
  private String more = "";
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = LocalDate.of(2026, 12, 13);
    files.clock = new SettableClock("2026-12-13T09:40:00", ZoneOffset.UTC);
    repositories = new TestRepositories(directory, files.root(), "* Nothing\n");
    house = files.root().resolve("notes/house.org");
    commit(FIRST, "2026-12-02T18:05:00Z");
    commit(SECOND, "2026-12-11T08:12:00Z");
    commit(NOW, "2026-12-12T16:01:00Z");
    other = files.write("notes/other.org", "* Another\n");
    files.history =
        where -> new GitProcess(repositories.starter(), where, GitEnvironment.inherited());
  }

  private void commit(String text, String date) {
    files.write("notes/house.org", text);
    repositories.git(files.root(), "add", "notes/house.org");
    repositories.git(files.root(), "commit", "--quiet", "--date=" + date, "-m", "change");
  }

  @AfterEach
  void close() throws IOException {
    letGo();
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private String preferences(String and) {
    return "[notes]\nfile_id = false\nroots = [\"notes\"]\n[workspace]\nroots = ["
        + TestWorkspace.quoted(files.root())
        + "]\n"
        + and;
  }

  private void open(double width) {
    files.preferences(preferences(more));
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
          new Workbench(
              window,
              session,
              TestWorkspace.background(),
              messages,
              (_, _, _, _) -> {},
              new FakeSystemCalendar(),
              Optional.empty());
    });
    HeadlessFx.show(window.stage(), width, 760);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    settle();
    HeadlessFx.run(() -> workbench.openFile(house));
    settle();
  }

  private static <T> T fx(Callable<T> question) {
    return NoteWindow.fx(question);
  }

  private PastView past() {
    return workbench.notes().past();
  }

  private EditorControl reader() {
    return past().reader().control();
  }

  private EditorControl today() {
    return workbench.notes().editor().control();
  }

  private void settle() {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.awaitLayout(scene);
  }

  private boolean isEnabled(CommandId id) {
    return fx(() -> !window.commands().get(id).disabled().get());
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    settle();
  }

  /** Shows a version, 0 for the last one, and waits for its marks. */
  private void go(int index) {
    go(index, new Against.Before());
  }

  private void go(int index, Against against) {
    showHistory();
    // Restorations have made versions of their own meanwhile.
    HeadlessFx.run(() -> {
      var commits =
          past().versions().stream()
              .filter(one -> one.id() instanceof orgami.engine.history.VersionId.Commit)
              .toList();
      past().open(house, commits.get(index).id(), new Sight.Nothing(), against);
    });
    String text = List.of(NOW, SECOND, FIRST).get(index);
    HeadlessFx.waitUntil(
        "version", () -> past().pastProperty().get() && text.equals(reader().text()));
    if (index < 2 || against instanceof Against.Now) {
      HeadlessFx.waitUntil("changes", () -> workbench.notes().marks().changes().isPresent());
    }
    settle();
  }

  private void showHistory() {
    if (!fx(() -> past().isShowing())) {
      run(CommandId.SHOW_HISTORY);
      HeadlessFx.waitUntil(
          "versions", () -> past().versions().size() >= 3 && !past().loadingProperty().get());
    }
  }

  private void caretAt(String text) {
    HeadlessFx.run(() -> {
      reader().moveTo(reader().document().pointAt(reader().text().indexOf(text)));
      reader().requestFocus();
    });
    settle();
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(RestoreFromPastTest::all))
        : Stream.of(node);
  }

  private <T extends Node> Optional<T> sheet(Class<T> type) {
    return fx(() -> all(scene.getRoot()).filter(type::isInstance).map(type::cast).findFirst());
  }

  private <T extends Node> T awaitSheet(Class<T> type) {
    HeadlessFx.waitUntil(type.getSimpleName(), () -> sheet(type).isPresent());
    settle();
    return sheet(type).orElseThrow();
  }

  private void awaitNo(Class<? extends Node> type) {
    HeadlessFx.waitUntil("no " + type.getSimpleName(), () -> sheet(type).isEmpty());
    settle();
  }

  private Button button(String key) {
    return fx(() ->
        all(scene.getRoot())
            .filter(node -> node instanceof Button one && one.getText().equals(messages.text(key)))
            .map(Button.class::cast)
            .findFirst()
            .orElseThrow());
  }

  private String texts(Node in) {
    return fx(() ->
        String.join(
            "\n",
            all(in)
                .filter(node -> node instanceof Labeled && NoteWindow.isInSight(node))
                .map(node -> ((Labeled) node).getText())
                .toList()));
  }

  /** Opens the sheet and waits until it has compared. */
  private RestoreSheet ask() {
    run(CommandId.RESTORE_VERSION);
    RestoreSheet sheet = awaitSheet(RestoreSheet.class);
    awaitCompared();
    return sheet;
  }

  private void awaitCompared() {
    HeadlessFx.waitUntil("compared", () -> !button("restore.sheet.restore").isDisabled());
    settle();
  }

  private void awaitFile(String text) {
    HeadlessFx.waitUntil("file", () -> files.read(house).equals(text));
    HeadlessFx.waitUntil(
        "state",
        () ->
            session
                .stateProperty()
                .get()
                .content()
                .outline(house)
                .filter(outline -> outline.file().document().source().text().equals(text))
                .isPresent());
    settle();
  }

  private void awaitToday(String text) {
    HeadlessFx.waitUntil(
        "today", () -> !past().pastProperty().get() && text.equals(today().text()));
    settle();
    assertFalse(fx(() -> workbench.notes().isUnsaved()));
    assertEquals(List.of(), banners(Banner.Tone.REFUSAL));
  }

  private List<Banner> banners(Banner.Tone tone) {
    return fx(() -> window.banners().banners().stream().filter(one -> one.tone() == tone).toList());
  }

  private Banner awaitBanner(Banner.Tone tone) {
    HeadlessFx.waitUntil("banner", () -> !banners(tone).isEmpty());
    settle();
    return banners(tone).getLast();
  }

  /** By the keys, in the text of today. */
  private void undoAndRedo(String before, String after) {
    HeadlessFx.run(() -> workbench.notes().editor().requestFocus());
    HeadlessFx.typeShortcut(KeyCode.Z);
    awaitFile(before);
    awaitToday(before);
    run(CommandId.REDO);
    awaitFile(after);
    awaitToday(after);
    run(CommandId.UNDO);
    awaitFile(before);
    awaitToday(before);
  }

  private Optional<ContextMenu> menu() {
    return fx(() ->
        Window.getWindows().stream()
            .filter(one -> one instanceof ContextMenu && one.isShowing())
            .map(ContextMenu.class::cast)
            .findFirst());
  }

  /** Asks for the context menu with the pointer at a point of the reader. */
  private List<String> openMenu(Point2D at) {
    HeadlessFx.run(() -> {
      Point2D inScene = reader().localToScene(at);
      Point2D screen = reader().localToScreen(at);
      reader()
          .fireEvent(
              new ContextMenuEvent(
                  ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                  inScene.getX(),
                  inScene.getY(),
                  screen.getX(),
                  screen.getY(),
                  false,
                  new PickResult(reader(), inScene.getX(), inScene.getY())));
    });
    HeadlessFx.waitUntil("menu", () -> menu().isPresent());
    return fx(() ->
        menu().orElseThrow().getItems().stream()
            .map(MenuItem::getId)
            .filter(java.util.Objects::nonNull)
            .toList());
  }

  /** The middle of a line of the version. */
  private Point2D line(String text) {
    return fx(() -> {
      int line = reader().document().pointAt(reader().text().indexOf(text)).line();
      for (double y = 1; y < reader().getHeight(); y += 4) {
        if (reader().textAt(60, y).line() == line
            && reader().textAt(60, y + 8).line() == line
            && reader().removedAt(60, y + 4).isEmpty()) {
          return new Point2D(60, y + 4);
        }
      }
      throw new AssertionError("not in sight");
    });
  }

  /** The middle of a removed text that is displayed. */
  private Point2D removed(String text) {
    return fx(() -> {
      Node node =
          reader().lookupAll(".change-removed").stream()
              .filter(one -> ((javafx.scene.text.Text) one).getText().startsWith(text))
              .findFirst()
              .orElseThrow();
      Bounds bounds = node.localToScene(node.getLayoutBounds());
      return reader().sceneToLocal(new Point2D(bounds.getCenterX(), bounds.getCenterY()));
    });
  }

  private Scene reopen(Point2D at) {
    menu().ifPresent(open -> HeadlessFx.run(open::hide));
    openMenu(at);
    return fx(() -> menu().orElseThrow().getScene());
  }

  private void choose(CommandId command) {
    HeadlessFx.run(() -> {
      ContextMenu menu = menu().orElseThrow();
      MenuItem item =
          menu.getItems().stream()
              .filter(one -> command.action().equals(one.getId()))
              .findFirst()
              .orElseThrow();
      menu.hide();
      item.fire();
    });
    settle();
  }

  // --- A version -------------------------------------------------------------

  @Test
  void aVersionIsRestoredUndoneAndMadeAgain() {
    open(1000);
    go(2);
    RestoreSheet sheet = ask();
    String said = texts(sheet);
    // The old plan and the pond come back; the paint and the neighbour go.
    for (String expected :
        List.of(
            "notes/house.org will be again what it was on 2 Dec 2026, 18:05 (",
            messages.count("restore.sheet.added", 2),
            messages.count("restore.sheet.removed", 2),
            messages.count("restore.sheet.changed-entries", 2),
            messages.text("restore.sheet.lines", "10", "6"))) {
      assertTrue(said.contains(expected), said);
    }
    HeadlessFx.run(() -> button("restore.sheet.restore").fire());
    awaitNo(RestoreSheet.class);
    awaitFile(FIRST);
    awaitToday(FIRST);
    undoAndRedo(NOW, FIRST);
  }

  /** It is said and not refused: only the user knows which of the two is the copy. */
  @Test
  void anIdentifierThatAnotherNoteHasByNowIsSaidBeforeTheVersionIsRestored() {
    String moved = "* Another\n:PROPERTIES:\n:ID: old-plan\n:END:\n";
    files.write("notes/other.org", moved);
    open(1000);
    go(2);
    String said = texts(ask());
    assertTrue(
        said.contains(messages.text("restore.identifier-elsewhere", "notes/other.org")), said);
    HeadlessFx.run(() -> button("restore.sheet.restore").fire());
    awaitFile(FIRST);
    assertEquals(moved, files.read(other));
  }

  @Test
  void aVersionInTheMiddleIsTheOneThatIsRestored() {
    open(1000);
    go(1);
    ask();
    HeadlessFx.run(() -> button("restore.sheet.restore").fire());
    awaitFile(SECOND);
    awaitToday(SECOND);
  }

  @Test
  void enterAndEscapeGiveUp() {
    open(1000);
    go(2);
    for (KeyCode key : new KeyCode[] {KeyCode.ENTER, KeyCode.ESCAPE}) {
      ask();
      assertTrue(fx(() -> button("restore.sheet.cancel").isFocused()));
      HeadlessFx.type(key);
      awaitNo(RestoreSheet.class);
      assertEquals(NOW, files.read(house));
      assertTrue(fx(() -> past().pastProperty().get()));
    }
  }

  @Test
  void aNoteThatChangedSinceItWasComparedIsNotRestoredAndIsComparedAgain() {
    open(1000);
    go(2);
    RestoreSheet sheet = ask();
    String changed = NOW + "* From elsewhere\n";
    HeadlessFx.run(() -> {
      files.write("notes/house.org", changed);
      button("restore.sheet.restore").fire();
    });
    HeadlessFx.waitUntil(
        "refusal", () -> texts(sheet).contains(messages.text("restore.changed-since")));
    assertEquals(changed, files.read(house));
    HeadlessFx.waitUntil(
        "counted again", () -> texts(sheet).contains(messages.count("restore.sheet.removed", 3)));
    awaitCompared();
    HeadlessFx.run(() -> button("restore.sheet.restore").fire());
    awaitFile(FIRST);
    awaitToday(FIRST);
  }

  @Test
  void theSheetFollowsAFileThatChanges() {
    open(1000);
    go(2);
    RestoreSheet sheet = ask();
    files.write("notes/house.org", FIRST);
    files.refresh(session, house);
    HeadlessFx.waitUntil(
        "the same", () -> texts(sheet).contains(messages.text("restore.sheet.same")));
    assertTrue(texts(sheet).contains(messages.text("restore.sheet.changed")));
    assertTrue(fx(() -> button("restore.sheet.restore").isDisabled()));
  }

  @Test
  void whatIsTypedIsSavedBeforeAVersionTakesItsPlace() {
    more = SLOWLY;
    open(1000);
    String typed = typed(NOW);
    typeFirst();
    go(2);
    assertTrue(fx(() -> workbench.notes().isUnsaved()));
    assertEquals(NOW, files.read(house));
    ask();
    assertEquals(typed, files.read(house));
    HeadlessFx.run(() -> button("restore.sheet.restore").fire());
    awaitFile(FIRST);
    awaitToday(FIRST);
    undoAndRedo(typed, FIRST);
  }

  /** What is typed is saved by itself long after the end of a test. */
  private static final String SLOWLY = "[editor]\nautosave_seconds = 600\n";

  private static String typed(String text) {
    return text.replace("A saw.", "Typed.\nA saw.");
  }

  private void typeFirst() {
    // The note is open to be written from then on.
    showHistory();
    HeadlessFx.run(() -> {
      workbench.notes().editor().requestFocus();
      today().moveTo(today().document().pointAt(today().text().indexOf("A saw.")));
      today().type("Typed.\n");
    });
  }

  /** What is typed and what the file has are two texts: only the user can say which one goes. */
  private void typeOverAChange(String elsewhere) {
    typeFirst();
    HeadlessFx.run(() -> files.write("notes/house.org", elsewhere));
    files.refresh(session, house);
    HeadlessFx.waitUntil(
        "conflict",
        () -> texts(scene.getRoot()).contains(messages.text("note-editor.conflict.title")));
    settle();
  }

  @Test
  void whatCannotBeSavedIsAskedAboutBeforeAVersionTakesItsPlace() {
    more = SLOWLY;
    open(1000);
    String elsewhere = NOW + "* From elsewhere\n";
    String typed = typed(NOW);
    typeOverAChange(elsewhere);
    go(2);
    run(CommandId.RESTORE_VERSION);
    awaitSheet(DiscardSheet.class);
    assertTrue(sheet(RestoreSheet.class).isEmpty());
    HeadlessFx.run(() -> button("note-editor.leave.keep").fire());
    awaitNo(DiscardSheet.class);
    assertTrue(sheet(RestoreSheet.class).isEmpty());
    assertEquals(typed, fx(() -> today().text()));
    assertFalse(fx(() -> past().pastProperty().get()));
    assertEquals(elsewhere, files.read(house));

    go(2);
    run(CommandId.RESTORE_VERSION);
    awaitSheet(DiscardSheet.class);
    HeadlessFx.run(() -> button("note-editor.leave.discard").fire());
    awaitSheet(RestoreSheet.class);
    awaitCompared();
    HeadlessFx.waitUntil("the version again", () -> past().pastProperty().get());
    assertEquals(elsewhere, files.read(house));
    HeadlessFx.run(() -> button("restore.sheet.restore").fire());
    awaitFile(FIRST);
    awaitToday(FIRST);
  }

  @Test
  void aVersionWithoutALastLineBreakSaysWhyItCannotBeWritten() {
    commit("* No end", "2026-12-12T17:00:00Z");
    commit(NOW, "2026-12-12T18:00:00Z");
    open(1000);
    run(CommandId.SHOW_HISTORY);
    HeadlessFx.waitUntil(
        "versions", () -> past().versions().size() == 5 && !past().loadingProperty().get());
    HeadlessFx.run(() ->
        past()
            .open(house, past().versions().get(1).id(), new Sight.Nothing(), new Against.Before()));
    HeadlessFx.waitUntil("version", () -> "* No end".equals(reader().text()));
    run(CommandId.RESTORE_VERSION);
    RestoreSheet sheet = awaitSheet(RestoreSheet.class);
    assertTrue(texts(sheet).contains(messages.text("restore.no-newline")));
    assertTrue(fx(() -> button("restore.sheet.restore").isDisabled()));
  }

  // --- An entry ----------------------------------------------------------------

  private static final String WITH_PLAN = NOW.replace("** Material", PLAN + "** Material");

  @Test
  void anEntryIsRestoredFromTheMenuOfItsHeadingUndoneAndMadeAgain() {
    open(1000);
    go(2);
    assertEquals(List.of("restore-entry"), openMenu(line("** Old plan")).subList(0, 1));
    choose(CommandId.RESTORE_ENTRY);
    awaitFile(WITH_PLAN);
    awaitToday(WITH_PLAN);
    assertEquals(
        WITH_PLAN.indexOf("** Old plan"), fx(() -> workbench.notes().editor().caretInFile()));
    undoAndRedo(NOW, WITH_PLAN);
  }

  @Test
  void theCommandRestoresTheEntryOfTheCaretInPlaceOfTheOneThatIsThere() {
    open(1000);
    go(2);
    caretAt("The gate is open");
    run(CommandId.RESTORE_ENTRY);
    String expected =
        NOW.replace("DONE Visit", "TODO Visit").replace("The gate", LADDER + "The gate");
    awaitFile(expected);
    awaitToday(expected);
    undoAndRedo(NOW, expected);
  }

  @Test
  void onlyAHeadingHasTheEntryInItsMenu() {
    open(1000);
    go(2);
    assertFalse(openMenu(line("Sand and lime")).contains("restore-entry"));
    HeadlessFx.run(() -> menu().orElseThrow().hide());
    caretAt("#+title");
    assertFalse(isEnabled(CommandId.RESTORE_ENTRY));
    assertTrue(isEnabled(CommandId.RESTORE_VERSION));
  }

  @Test
  void anEntryThatIsThereAsItWasSaysIt() {
    open(1000);
    go(2);
    caretAt("** Tools");
    run(CommandId.RESTORE_ENTRY);
    assertEquals(
        messages.text("restore.entry.same.text"), awaitBanner(Banner.Tone.INFORMATION).text());
    assertEquals(NOW, files.read(house));
    assertTrue(fx(() -> past().pastProperty().get()));
  }

  @Test
  void anEntryWithoutItsParentGoesToTheEndAndThatIsSaid() {
    String now = NOW.replace("* Shed\n** Tools\nA saw.\n** Paint\nGreen.\n", "");
    open(1000);
    files.write("notes/house.org", now);
    files.refresh(session, house);
    go(2);
    caretAt("** Tools");
    run(CommandId.RESTORE_ENTRY);
    awaitFile(now + "* Tools\nA saw.\n");
    assertEquals(
        messages.text("restore.entry.at-end.text"), awaitBanner(Banner.Tone.INFORMATION).text());
  }

  @Test
  void anEntryWhoseIdentifierIsInAnotherNoteIsRefusedWithTheNameOfThatNote() {
    String moved = "* Another\n:PROPERTIES:\n:ID: old-plan\n:END:\n";
    files.write("notes/other.org", moved);
    open(1000);
    go(2);
    caretAt("** Old plan");
    run(CommandId.RESTORE_ENTRY);
    assertEquals(
        messages.text("restore.entry.identifier-elsewhere", "notes/other.org"),
        awaitBanner(Banner.Tone.REFUSAL).text());
    assertEquals(NOW, files.read(house));
    assertEquals(moved, files.read(other));
    assertTrue(fx(() -> past().pastProperty().get()));
  }

  @Test
  void anEntryIsNotRestoredInANoteThatChangedSince() {
    open(1000);
    go(2);
    caretAt("** Old plan");
    String changed = NOW + "* From elsewhere\n";
    HeadlessFx.run(() -> {
      files.write("notes/house.org", changed);
      window.commands().get(CommandId.RESTORE_ENTRY).run();
    });
    assertEquals(
        messages.text("operation.changed-since-comparison"),
        awaitBanner(Banner.Tone.REFUSAL).text());
    assertEquals(changed, files.read(house));
    assertTrue(fx(() -> past().pastProperty().get()));
  }

  // --- A passage -----------------------------------------------------------------

  private static final String WITH_LADDER = NOW.replace("The gate", LADDER + "The gate");

  @Test
  void aPassageIsTakenBackAsTypedTextUndoneAndMadeAgain() {
    open(1000);
    go(1);
    assertEquals(List.of("take-back-passage"), openMenu(removed("The ladder")).subList(0, 1));
    choose(CommandId.TAKE_BACK_PASSAGE);
    HeadlessFx.waitUntil("typed", () -> WITH_LADDER.equals(today().text()));
    assertFalse(fx(() -> past().pastProperty().get()));
    assertEquals(WITH_LADDER.indexOf(LADDER), fx(() -> workbench.notes().editor().caretInFile()));
    // As the editor saves: of itself on a page, or by the command.
    HeadlessFx.run(workbench.notes()::save);
    awaitFile(WITH_LADDER);
    HeadlessFx.typeShortcut(KeyCode.Z);
    HeadlessFx.waitUntil("undone", () -> NOW.equals(today().text()));
    HeadlessFx.run(workbench.notes()::save);
    awaitFile(NOW);
    run(CommandId.REDO);
    HeadlessFx.waitUntil("again", () -> WITH_LADDER.equals(today().text()));
    HeadlessFx.run(workbench.notes()::save);
    awaitFile(WITH_LADDER);
  }

  @Test
  void aPassageGoesIntoWhatIsTypedAndNotSaved() {
    more = SLOWLY;
    open(1000);
    typeFirst();
    go(1);
    openMenu(removed("The ladder"));
    choose(CommandId.TAKE_BACK_PASSAGE);
    HeadlessFx.waitUntil("typed", () -> typed(WITH_LADDER).equals(today().text()));
  }

  @Test
  void aPassageWhosePlaceIsGoneIsRefusedAndCanBeCopied() {
    String now = NOW.replace("The gate is open.", "The gate is shut.");
    open(1000);
    files.write("notes/house.org", now);
    files.refresh(session, house);
    go(1);
    openMenu(removed("The ladder"));
    choose(CommandId.TAKE_BACK_PASSAGE);
    Banner refusal = awaitBanner(Banner.Tone.REFUSAL);
    assertEquals(messages.text("restore.passage.changed"), refusal.text());
    assertEquals(now, fx(() -> today().text()));
    assertEquals(now, files.read(house));
    assertTrue(fx(() -> past().pastProperty().get()));
    HeadlessFx.run(refusal.actions().getFirst().run());
    assertEquals(LADDER.strip(), fx(() -> Clipboard.getSystemClipboard().getString()).strip());
  }

  @Test
  void aPassageWithAnIdentifierOfAnotherNoteIsRefused() {
    files.write("notes/other.org", "* Another\n:PROPERTIES:\n:ID: old-plan\n:END:\n");
    open(1000);
    go(1);
    caretAt("** Material");
    run(CommandId.TAKE_BACK_PASSAGE);
    assertEquals(
        messages.text("restore.passage.identifier", "notes/other.org"),
        awaitBanner(Banner.Tone.REFUSAL).text());
    assertEquals(NOW, fx(() -> today().text()));
  }

  @Test
  void thereIsNothingToTakeBackFromTheNoteOfNow() {
    open(1000);
    go(1, new Against.Now());
    caretAt("* Shed");
    assertFalse(isEnabled(CommandId.TAKE_BACK_PASSAGE));
    HeadlessFx.run(past()::backToNow);
    for (CommandId id :
        List.of(CommandId.RESTORE_VERSION, CommandId.RESTORE_ENTRY, CommandId.TAKE_BACK_PASSAGE)) {
      assertFalse(isEnabled(id), id::toString);
    }
  }

  // --- When nothing is written ---------------------------------------------------

  @Test
  void aDryRunShowsTheDifferenceOfEachAndWritesNothing() {
    more = "[safety]\ndry_run = true\n";
    open(1000);
    Map<Path, String> before = notes();
    go(2);
    ask();
    HeadlessFx.run(() -> button("restore.sheet.restore").fire());
    assertRehearsed("10", "6");
    caretAt("** Old plan");
    run(CommandId.RESTORE_ENTRY);
    assertRehearsed("7", "0");
    go(1);
    openMenu(removed("The ladder"));
    choose(CommandId.TAKE_BACK_PASSAGE);
    assertRehearsed("1", "0");
    assertEquals(NOW, fx(() -> today().text()));
    assertEquals(before, notes());
    assertEquals(Optional.empty(), fx(() -> session.writer().undoableProperty().get()));
  }

  /** What is in the folder, with its times, without what git has. */
  private Map<Path, String> notes() {
    Map<Path, String> found = files.disk();
    found
        .keySet()
        .removeIf(file ->
            !file.startsWith(files.root()) || file.startsWith(files.root().resolve(".git")));
    return found;
  }

  private void assertRehearsed(String added, String removed) {
    ChangeSheet sheet = awaitSheet(ChangeSheet.class);
    String said = texts(sheet);
    assertTrue(
        said.contains(messages.text("write.dry-run.lines", "notes/house.org", added, removed)),
        said);
    assertTrue(fx(() -> past().pastProperty().get()));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNo(ChangeSheet.class);
  }

  /** Each of the three, refused for one reason. */
  private void assertAllRefused(String why) {
    go(2);
    run(CommandId.RESTORE_VERSION);
    assertEquals(why, awaitBanner(Banner.Tone.REFUSAL).text());
    assertTrue(sheet(RestoreSheet.class).isEmpty());
    clearBanners();
    caretAt("** Old plan");
    run(CommandId.RESTORE_ENTRY);
    assertEquals(why, awaitBanner(Banner.Tone.REFUSAL).text());
    clearBanners();
    go(1);
    openMenu(removed("The ladder"));
    choose(CommandId.TAKE_BACK_PASSAGE);
    assertEquals(why, awaitBanner(Banner.Tone.REFUSAL).text());
    assertEquals(NOW, fx(() -> today().text()));
    assertEquals(NOW, files.read(house));
  }

  private void clearBanners() {
    HeadlessFx.run(() ->
        List.copyOf(window.banners().banners())
            .forEach(one -> window.banners().clear(one.subject())));
    settle();
  }

  @Test
  void nothingIsRestoredWhileThePreferencesHaveAnError() {
    open(1000);
    files.preferences(preferences("[ui]\ntheme = 3\n"));
    session.refresh();
    TestWorkspace.await(session, SessionState::hasInvalidPreferences);
    assertAllRefused(messages.text("write.blocked.invalid-preferences"));
  }

  @Test
  void nothingIsRestoredWhileASynchronisationRuns() throws IOException {
    holdCommits();
    files.git = new GitSync(repositories.starter(), GitSync.Limits.DEFAULT);
    more =
        // On demand: a version made by itself holds no write, and the Sync that is asked does.
        "[git]\nenabled = true\ncommit = \"manual\"\nsync = \"manual\"\ncommit_message = \"x\"\nrepository = "
            + TestWorkspace.quoted(files.root())
            + "\n";
    open(1000);
    go(2);
    ask();
    HeadlessFx.run(session::synchronise);
    HeadlessFx.waitUntil("git waits", () -> Files.exists(directory.resolve("held")));
    // One that was asked for before the run began.
    HeadlessFx.run(() -> button("restore.sheet.restore").fire());
    RestoreSheet sheet = sheet(RestoreSheet.class).orElseThrow();
    HeadlessFx.waitUntil(
        "refusal", () -> texts(sheet).contains(messages.text("write.blocked.synchronising")));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNo(RestoreSheet.class);
    assertAllRefused(messages.text("write.blocked.synchronising"));
    letGo();
    HeadlessFx.waitUntil("end", () -> session.syncProperty().get().running().isEmpty());
    assertEquals(NOW, files.read(house));
  }

  private void holdCommits() throws IOException {
    Path hook = files.root().resolve(".git/hooks/pre-commit");
    Files.createDirectories(hook.getParent());
    Files.writeString(
        hook,
        "#!/bin/sh\ntouch '"
            + directory.resolve("held")
            + "'\ni=0\nwhile [ ! -e '"
            + directory.resolve("go")
            + "' ] && [ $i -lt 900 ]; do sleep 0.05; i=$((i+1)); done\n",
        StandardCharsets.UTF_8);
    assertTrue(hook.toFile().setExecutable(true));
  }

  private void letGo() throws IOException {
    Files.write(directory.resolve("go"), new byte[0]);
  }

  // --- Looks -----------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Language.class)
  void images(Language language) {
    messages = Messages.load(language);
    files.write("notes/other.org", "* Another\n:PROPERTIES:\n:ID: old-plan\n:END:\n");
    for (int width : new int[] {1000, 760}) {
      String end = "-" + width + "-" + language.name().toLowerCase(Locale.ROOT);
      open(width);
      go(2);
      RestoreSheet sheet = ask();
      Snapshots.save("restore-version" + end, scene);
      HeadlessFx.run(() -> {
        files.write("notes/house.org", NOW + "* From elsewhere\n");
        button("restore.sheet.restore").fire();
      });
      HeadlessFx.waitUntil(
          "refusal", () -> texts(sheet).contains(messages.text("restore.changed-since")));
      HeadlessFx.waitUntil(
          "counted again", () -> texts(sheet).contains(messages.count("restore.sheet.removed", 3)));
      awaitCompared();
      Snapshots.save("restore-changed-since" + end, scene);
      HeadlessFx.type(KeyCode.ESCAPE);
      awaitNo(RestoreSheet.class);
      caretAt("** Old plan");
      run(CommandId.RESTORE_ENTRY);
      awaitBanner(Banner.Tone.REFUSAL);
      Snapshots.save("restore-entry-refused" + end, scene);
      Snapshots.saveMenu("restore-menu-heading" + end, scene, () -> reopen(line("** Old plan")));
      HeadlessFx.run(() -> menu().orElseThrow().hide());
      clearBanners();
      go(1);
      Snapshots.saveMenu("restore-menu-passage" + end, scene, () -> reopen(removed("The ladder")));
      HeadlessFx.run(() -> menu().orElseThrow().hide());
      HeadlessFx.run(window.stage()::hide);
      files.write("notes/house.org", NOW);
    }
  }

  @Test
  void theSheetHasItsNamesAndItsContrast() {
    AccessibilityAudit audit = new AccessibilityAudit();
    open(1000);
    go(2);
    RestoreSheet sheet = ask();
    HeadlessFx.run(() -> {
      audit.readNames("restore a version", sheet);
      audit.readMarks("restore a version", sheet);
      audit.readSizes("restore a version", sheet);
    });
    audit.measure("restore a version", scene, () -> sheet);
    audit.walk("restore a version", scene, () -> sheet);
    AccessibilityBaseline.check("restore", audit);
  }
}
