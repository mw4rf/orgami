package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.command.PaletteItem;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.ConfirmSheet;
import orgami.app.controls.DraftField;
import orgami.app.controls.NoteSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.InspectorModel;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.Systems;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.WriteBanners;
import orgami.app.work.Background;
import orgami.app.write.DateEditor;
import orgami.app.write.Outcome;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.AddNote;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.Repetition;
import orgami.engine.operations.SetPriority;
import orgami.engine.operations.SetProperty;
import orgami.engine.operations.SetState;
import orgami.engine.operations.SetTags;
import orgami.engine.preferences.EmacsPreferences.LockFiles;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.tree.Document;
import orgami.store.EntryRef;
import orgami.store.OrgText;
import orgami.store.Retention;
import orgami.store.UndoToken;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WriteCoordinator;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/**
 * Changes made in the window, down to the bytes of the files: the window, the session and the
 * coordinator are the real ones, on files in a temporary directory.
 */
@ExtendWith(HeadlessFx.class)
class ChangesTest {
  private static final PseudoClass WAITING = PseudoClass.getPseudoClass("waiting");
  private static final Path CASES = Path.of("..", "oracle", "cases");

  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Background background = TestWorkspace.background();
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path file;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  /** Asks on the JavaFX thread, also from a condition, which is already on it. */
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

  /** Opens the window on a file, with a view that lists all of its entries. */
  private void open(String text, String settings) {
    file = files.write("a.org", text);
    preferences(settings);
    show(Optional.empty(), 1000, 800);
  }

  private static final String ALL =
      "\n[[view]]\nname = \"All\"\n[[view.block]]\nquery = \"done or not done\"\n";

  private void preferences(String settings) {
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]" + ALL);
  }

  private void openDemo(double width) {
    files.withDemo();
    file = files.demo();
    files.preferences(files.read(files.preferencesFile()) + ALL);
    show(Optional.empty(), width, 900);
  }

  private void show(Optional<Path> override, double width, double height) {
    session = files.session(override);
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              TestWorkspace.PANES,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench = new Workbench(window, session, background, messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), width, height);
    scene = fx(() -> window.stage().getScene());
    session.start();
    var opened =
        TestWorkspace.await(
            session,
            state -> state.phase() instanceof Ready || state.phase() instanceof NoWorkspace);
    assertInstanceOf(Ready.class, opened.phase(), () -> "" + opened.preferenceProblems());
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
    if (!opened.hasInvalidPreferences()) {
      chooseInSidebar("All");
    } else {
      HeadlessFx.run(window.commands().get(CommandId.SHOW_LAST_LIST)::run);
    }
    HeadlessFx.waitUntil(
        "list",
        () ->
            list().listProperty().get().size() > 0
                && list().statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private void chooseInSidebar(String label) {
    SidebarLines.click(scene, label);
  }

  private AgendaListView list() {
    return workbench.list().list();
  }

  private Optional<EntryRow> row(String title) {
    return fx(() ->
        list().listProperty().get().items().stream()
            .filter(EntryRow.class::isInstance)
            .map(EntryRow.class::cast)
            .filter(row -> row.plainTitle().equals(title))
            .findFirst());
  }

  private String keyword(String title) {
    return row(title).orElseThrow().keyword().map(word -> word.word()).orElse("");
  }

  private void select(String title) {
    HeadlessFx.run(() -> {
      list().requestFocus();
      assertTrue(list().select(row -> row.plainTitle().equals(title)));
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

  private InspectorModel model() {
    return fx(() -> workbench.inspector().model().orElseThrow());
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(ChangesTest::all))
        : Stream.of(node);
  }

  private <T extends Node> T find(Class<T> type, String accessibleText) {
    return fx(() ->
        all(scene.getRoot())
            .filter(type::isInstance)
            .map(type::cast)
            .filter(node -> accessibleText.equals(node.getAccessibleText()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no " + accessibleText)));
  }

  private Button button(String text) {
    return fx(() ->
        all(scene.getRoot())
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(node -> text.equals(node.getText()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no button " + text)));
  }

  private void choose(String name, String choice) {
    ChoiceButton button = find(ChoiceButton.class, name);
    HeadlessFx.run(() ->
        button.getItems().stream()
            .filter(item -> item.getText().equals(choice))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no choice " + choice))
            .fire());
  }

  /** Types a text in a field, over what is there, and commits it with Enter. */
  private void type(String name, String text) {
    HeadlessFx.awaitLayout(scene);
    TextField field = find(TextField.class, name);
    HeadlessFx.run(() -> {
      field.requestFocus();
      field.setText(text);
    });
    HeadlessFx.type(KeyCode.ENTER);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
  }

  private static byte[] bytes(Path file) {
    try {
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private void awaitFile(String text) {
    HeadlessFx.waitUntil("file", () -> files.read(file).equals(text));
  }

  private void awaitKeyword(String title, String word) {
    HeadlessFx.waitUntil(
        title + " is " + word, () -> row(title).isPresent() && keyword(title).equals(word));
    HeadlessFx.awaitLayout(scene);
  }

  private Banner awaitBanner(Banner.Tone tone) {
    HeadlessFx.waitUntil(
        "banner",
        () -> window.banners().banners().stream().anyMatch(banner -> banner.tone() == tone));
    HeadlessFx.awaitLayout(scene);
    return fx(() ->
        window.banners().banners().stream()
            .filter(banner -> banner.tone() == tone)
            .findFirst()
            .orElseThrow());
  }

  private NoteSheet awaitSheet() {
    HeadlessFx.waitUntil("sheet", () -> sheet().isPresent());
    HeadlessFx.awaitLayout(scene);
    return fx(() -> sheet().orElseThrow());
  }

  private Optional<NoteSheet> sheet() {
    return all(scene.getRoot())
        .filter(NoteSheet.class::isInstance)
        .map(NoteSheet.class::cast)
        .findFirst();
  }

  private static String text(String oracleCase, String name) {
    return new String(bytes(CASES.resolve(oracleCase).resolve(name)), StandardCharsets.UTF_8);
  }

  // --- The bytes that Emacs writes (plan/FIDELITY.md F01, F03, F04, F08, F09) ---

  @ParameterizedTest
  @ValueSource(
      strings = {
        "todo-done-log-time",
        "todo-reopen-log-time",
        "todo-from-none-to-done",
        "todo-mark-note",
        "todo-done-log-note",
        "title-replace",
        "title-trimmed",
        "property-create",
        "property-replace",
        "property-delete-one",
        "property-delete-last",
        "priority-add",
        "priority-change",
        "priority-remove",
        "tags-add",
        "tags-add-keeps-order",
        "tags-inherited",
        "tags-remove-trailing-space"
      })
  void theFileIsWhatEmacsWritesAndUndoGivesItsBytesBack(String name) {
    String input = text(name, "input.org");
    String expected = text(name, "expected.org");
    open(
        input,
        switch (name) {
          case "todo-done-log-time", "todo-reopen-log-time", "todo-from-none-to-done" ->
              "log.done = \"time\"";
          case "todo-done-log-note" -> "log.done = \"note\"";
          default -> "";
        });
    select(name.equals("todo-done-log-time") ? "Water the café plants" : "Walk");

    switch (name) {
      case "todo-done-log-time" -> {
        HeadlessFx.typeShortcut(KeyCode.ENTER);
        awaitKeyword("Water the café plants", "DONE");
      }
      case "todo-reopen-log-time" -> {
        HeadlessFx.click(fx(() -> scene.lookup(".state-mark")));
        awaitKeyword("Walk", "TODO");
      }
      case "todo-from-none-to-done" -> choose("State", "DONE");
      case "todo-mark-note" -> {
        choose("State", "WAIT");
        note("Rain is forecast.");
      }
      case "todo-done-log-note" -> {
        run(CommandId.MARK_DONE);
        note("All of it.");
      }
      case "title-replace" -> type("Title", "Run far");
      case "title-trimmed" -> type("Title", "  Run   far \t");
      case "property-create" -> {
        choose("Add a property", "Other…");
        type("Name of the property", "Effort");
        HeadlessFx.awaitLayout(scene);
        type("Effort", "1:00");
      }
      case "property-replace" -> type("Effort", "2:00");
      case "property-delete-one", "property-delete-last" ->
          HeadlessFx.run(find(Button.class, "Delete the property Effort")::fire);
      case "priority-add" -> choose("Priority", "A");
      case "priority-change" -> choose("Priority", "C");
      case "priority-remove" -> choose("Priority", "None");
      case "tags-add" -> type("Another tag", "a:b");
      case "tags-add-keeps-order", "tags-inherited" -> type("Another tag", "a");
      case "tags-remove-trailing-space" ->
          HeadlessFx.run(find(Button.class, "Remove the tag a")::fire);
      default -> throw new AssertionError(name);
    }

    awaitFile(expected);
    assertArrayEquals(bytes(CASES.resolve(name).resolve("expected.org")), bytes(file));
    run(CommandId.UNDO);
    awaitFile(input);
    assertArrayEquals(bytes(CASES.resolve(name).resolve("input.org")), bytes(file));
    run(CommandId.REDO);
    awaitFile(expected);
    HeadlessFx.waitUntil(
        "undo again", () -> !window.commands().get(CommandId.UNDO).disabled().get());
    assertEquals(List.of(), fx(() -> window.banners().banners()));
  }

  /**
   * The state (oracle {@code todo-done-log-time} and its neighbours), the priority ({@code
   * priority-add}), the tags ({@code tags-add-keeps-order}) and a property ({@code
   * property-replace}) of an entry of the demonstration file, one after the other: after each one
   * the file has the bytes that the operation of the engine gives to another copy.
   */
  @Test
  void theDemonstrationFileChangesAsTheOperationsOfTheEngineSay() throws Exception {
    openDemo(1000);
    select(DEMO_TITLE);
    Path copy = directory.resolve("copy/agenda/demo.org");
    files.write(copy, bytes(file));
    Preferences preferences =
        new PreferencesReader().read(files.read(files.preferencesFile())).preferences();
    try (var other = new EngineAlone(directory.resolve("copy"), preferences, files.clock)) {
      choose("State", "FACTURER");
      other.apply(copy, DEMO_TITLE, new SetState(Optional.of("FACTURER"), new NoteInput.Unasked()));
      awaitSame(copy);
      choose("State", "TODO");
      other.apply(copy, DEMO_TITLE, new SetState(Optional.of("TODO"), new NoteInput.Unasked()));
      awaitSame(copy);
      choose("Priority", "A");
      other.apply(copy, DEMO_TITLE, new SetPriority(new SetPriority.Choice.Value('A')));
      awaitSame(copy);
      choose("Choose tags", "urgent");
      other.apply(copy, DEMO_TITLE, new SetTags(List.of("visio", "urgent")));
      awaitSame(copy);
      type("Hours", "0.75");
      other.apply(copy, DEMO_TITLE, new SetProperty(PropertyHolder.ENTRY, "BILL_TIME", "0.75"));
      awaitSame(copy);
    }
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    for (int i = 0; i < 5; i++) {
      run(CommandId.UNDO);
    }
    awaitFile(TestWorkspace.resource("/demo/demo.org"));
  }

  private void awaitSame(Path copy) {
    byte[] expected = bytes(copy);
    HeadlessFx.waitUntil("same bytes", () -> Arrays.equals(expected, bytes(file)));
    HeadlessFx.awaitLayout(scene);
  }

  /** The engine and the store without the application, on files of their own. */
  private static final class EngineAlone implements AutoCloseable {
    private final ExecutorService thread = Executors.newSingleThreadExecutor();
    private final OperationRequests requests;
    private final SettingsReader reader;
    private final Workspace workspace;
    private final WriteCoordinator coordinator;

    EngineAlone(Path root, Preferences preferences, Clock clock) {
      requests = new OperationRequests(preferences, clock);
      reader = new SettingsReader(preferences);
      workspace =
          Workspace.open(
              new WorkspaceSettings(
                  List.of(root), List.of("**/*.org"), List.of(), List.of(), 1 << 22),
              reader::syntax,
              thread);
      workspace.refresh().toCompletableFuture().join();
      coordinator =
          WriteCoordinator.open(
              workspace,
              root.resolveSibling("copy-data"),
              new Retention(30, 200),
              WritePolicy.ALWAYS,
              thread);
    }

    void apply(Path file, String title, Operation operation) {
      Document document = ((OrgText) workspace.current().files().get(file).content()).document();
      List<EntryInfo> entries =
          FileOutline.of(new OrgFile(file, document, reader.settings(document))).entries();
      int index =
          IntStream.range(0, entries.size())
              .filter(i -> entries.get(i).title().equals(title))
              .findFirst()
              .orElseThrow();
      assertInstanceOf(
          WriteResult.Written.class,
          coordinator
              .submit(requests.onEntry(operation, file, EntryRef.capture(document, index)))
              .join());
    }

    @Override
    public void close() {
      coordinator.shutDown().join();
      thread.shutdown();
    }
  }

  private void note(String text) {
    NoteSheet sheet = awaitSheet();
    HeadlessFx.run(() -> sheet.text().setText(text));
    HeadlessFx.typeShortcut(KeyCode.ENTER);
  }

  // --- States ----------------------------------------------------------------

  @Test
  void theStatesAreThoseOfTheFile() {
    open("#+TODO: OPEN BUSY | OVER GIVEN_UP\n* BUSY A\n* GIVEN_UP B\n", "");
    select("A");
    assertEquals(
        List.of("OPEN", "BUSY", "OVER", "GIVEN_UP", "No state"),
        fx(() ->
            find(ChoiceButton.class, "State").getItems().stream().map(MenuItem::getText).toList()));

    run(CommandId.MARK_DONE);
    awaitKeyword("A", "OVER");
    select("B");
    run(CommandId.MARK_DONE);
    awaitKeyword("B", "OPEN");
  }

  @Test
  void aNoteCanBeLeftOutAndTheChangeGivenUp() {
    String text = "#+TODO: TODO WAIT(w@) | DONE\n* TODO A\n";
    open(text, "");
    select("A");
    choose("State", "WAIT");
    awaitSheet();
    assertTrue(fx(() -> window.commands().get(CommandId.MARK_DONE).disabled().get()));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("no sheet", () -> sheet().isEmpty());
    ChoiceButton state = find(ChoiceButton.class, "State");
    HeadlessFx.waitUntil("settled", () -> !state.getPseudoClassStates().contains(WAITING));
    assertEquals("TODO", fx(state::getText));
    assertEquals(text, files.read(file));

    choose("State", "WAIT");
    awaitSheet();
    HeadlessFx.run(button("Continue Without a Note")::fire);
    awaitFile("#+TODO: TODO WAIT(w@) | DONE\n* WAIT A\n");
  }

  // --- Notes -----------------------------------------------------------------

  /** Oracle {@code note-new}. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aNoteIsAddedByTheCommandAndInTheInspector(boolean byCommand) throws Exception {
    String input = text("note-new", "input.org");
    open(input, "");
    select("Walk");
    Runnable ask =
        byCommand ? () -> run(CommandId.ADD_NOTE) : () -> HeadlessFx.run(button("Add Note…")::fire);
    ask.run();
    awaitSheet();
    assertTrue(fx(() -> texts().noneMatch("Continue Without a Note"::equals)));
    Snapshots.save("changes-add-note", scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("no sheet", () -> sheet().isEmpty());

    ask.run();
    awaitSheet();
    assertEquals(input, files.read(file));
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    note("Rain is forecast.");
    awaitFile(text("note-new", "expected.org"));
    assertArrayEquals(
        engineAlone(input, "", new AddNote(new NoteInput.Text("Rain is forecast."))), bytes(file));
    HeadlessFx.waitUntil("shown", () -> texts().anyMatch("Rain is forecast."::equals));
    run(CommandId.UNDO);
    awaitFile(input);
    HeadlessFx.waitUntil("gone", () -> texts().noneMatch("Rain is forecast."::equals));
  }

  @Test
  void aNoteIsForOneEntry() {
    open("* A\n* B\n", "");
    selectAll();
    HeadlessFx.waitUntil("count", () -> texts().anyMatch("2 selected entries"::equals));
    assertEquals(Optional.of("Select one entry"), inPalette("Add Note…").reason());
  }

  // --- Entries that repeat ----------------------------------------------------

  /** Oracle {@code repeat-many-steps}. */
  @ParameterizedTest
  @EnumSource
  void anEntryFarBehindGoesOnOnlyIfTheUserSaysYes(Language language) throws Exception {
    messages = Messages.load(language);
    String input = text("repeat-many-steps", "input.org");
    open(input, "");
    select("Walk");
    run(CommandId.MARK_DONE);
    awaitQuestion();
    for (CommandId id : List.of(CommandId.PALETTE, CommandId.SEARCH, CommandId.MARK_DONE)) {
      assertTrue(fx(() -> window.commands().get(id).disabled().get()), id.name());
    }
    Snapshots.save("changes-many-repetitions-" + language.name().toLowerCase(Locale.ROOT), scene);
    // The shortcut of the command, pressed twice, is no answer.
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    assertTrue(fx(() -> question().isPresent()));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("no sheet", () -> question().isEmpty());
    HeadlessFx.waitUntil("focus", () -> list().isFocused());

    // The question comes back: nothing was on its way.
    run(CommandId.MARK_DONE);
    awaitQuestion();
    assertEquals(input, files.read(file));
    assertEquals("TODO", keyword("Walk"));
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile(text("repeat-many-steps", "expected.org"));
    assertArrayEquals(engineAlone(input, "", done(Repetition.CONTINUE_FAR)), bytes(file));
    run(CommandId.UNDO);
    awaitFile(input);
  }

  /** Oracle {@code repeat-cancel-repeater}. */
  @Test
  void aTaskIsFinishedForGood() throws Exception {
    String input = text("repeat-cancel-repeater", "input.org");
    String settings = "log.done = \"time\"";
    open(input + "* TODO Run\n", settings);
    select("Run");
    assertEquals(
        Optional.of("Select one entry whose dates repeat"),
        inPalette("Mark Done and Stop Repeating").reason());
    select("Walk");
    run(CommandId.MARK_DONE_STOP_REPEATING);
    String expected = text("repeat-cancel-repeater", "expected.org") + "* TODO Run\n";
    awaitFile(expected);
    assertArrayEquals(
        engineAlone(input + "* TODO Run\n", settings, done(Repetition.END)), bytes(file));
    awaitKeyword("Walk", "DONE");
    HeadlessFx.waitUntil(
        "no repeater left",
        () -> window.commands().get(CommandId.MARK_DONE_STOP_REPEATING).disabled().get());
    run(CommandId.UNDO);
    awaitFile(input + "* TODO Run\n");
  }

  @Test
  void aFinishedTaskKeepsItsStateWhenItStopsRepeating() {
    open("#+TODO: TODO | DONE DROPPED\n* DROPPED A\nDEADLINE: <2024-03-04 Mon +1w>\n", "");
    select("A");
    run(CommandId.MARK_DONE_STOP_REPEATING);
    awaitFile("#+TODO: TODO | DONE DROPPED\n* DROPPED A\nDEADLINE: <2024-03-04 Mon +0w>\n");
  }

  @Test
  void severalThatAreFarBehindCanBeLeftOutAndTheOthersAreChanged() {
    String far = "SCHEDULED: <2024-02-10 Sat ++1d>\n";
    open("* TODO A\n" + far + "* TODO B\n* TODO C\n" + far, "log.repeat = \"none\"");
    selectAll();
    HeadlessFx.waitUntil("count", () -> texts().anyMatch("3 selected entries"::equals));
    choose("State", "DONE");
    awaitQuestion();
    assertTrue(fx(() -> all(question().orElseThrow()).anyMatch(node -> isText(node, "A\nC"))));
    HeadlessFx.run(button("Leave These 2 Out")::fire);
    awaitFile("* TODO A\n" + far + "* DONE B\n* TODO C\n" + far);
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of(), fx(() -> window.banners().banners()));
  }

  @Test
  void aNoteMayBeAskedForAfterTheQuestion() {
    open("* TODO A\nSCHEDULED: <2024-02-10 Sat ++1d>\n", "log.repeat = \"note\"");
    select("A");
    run(CommandId.MARK_DONE);
    awaitQuestion();
    HeadlessFx.type(KeyCode.ENTER);
    note("At last.");
    HeadlessFx.waitUntil(
        "written",
        () ->
            files.read(file).contains("SCHEDULED: <2024-03-01 Fri ++1d>")
                && files.read(file).contains("  At last.\n"));
  }

  private static SetState done(Repetition repetition) {
    return new SetState(Optional.of("DONE"), new NoteInput.Unasked(), repetition);
  }

  /** Returns what an operation on the entry Walk makes of a text without the application. */
  private byte[] engineAlone(String input, String settings, Operation operation) {
    Path copy = directory.resolve("copy/a.org");
    files.write(copy, input.getBytes(StandardCharsets.UTF_8));
    Preferences preferences = new PreferencesReader().read(settings).preferences();
    try (var other = new EngineAlone(directory.resolve("copy"), preferences, files.clock)) {
      other.apply(copy, "Walk", operation);
    }
    return bytes(copy);
  }

  private static boolean isText(Node node, String text) {
    return node instanceof Labeled label && text.equals(label.getText());
  }

  private Optional<ConfirmSheet> question() {
    return all(scene.getRoot())
        .filter(ConfirmSheet.class::isInstance)
        .map(ConfirmSheet.class::cast)
        .findFirst();
  }

  private void awaitQuestion() {
    HeadlessFx.waitUntil("question", () -> question().isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  // --- What is on its way ----------------------------------------------------

  /** Nothing in the window says what the file does not say yet. */
  @Test
  void aRowAndAFieldChangeOnlyWithTheFile() throws InterruptedException {
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch answer = new CountDownLatch(1);
    files.policy =
        _ ->
            (_, _) -> {
              asked.countDown();
              try {
                answer.await();
              } catch (InterruptedException e) {
                throw new IllegalStateException(e);
              }
              return new WritePolicy.Answer.Allow();
            };
    open("* TODO A\n* TODO B\n", "");
    select("A");
    choose("State", "DONE");
    asked.await();
    HeadlessFx.awaitLayout(scene);

    ChoiceButton state = find(ChoiceButton.class, "State");
    assertTrue(fx(() -> state.getPseudoClassStates().contains(WAITING)));
    assertEquals("TODO", fx(state::getText));
    assertEquals("TODO", keyword("A"));
    // The next change of the same entry waits for the file, and is not lost.
    type("Title", "C");
    assertEquals("* TODO A\n* TODO B\n", files.read(file));

    answer.countDown();
    awaitFile("* DONE C\n* TODO B\n");
    awaitInspector("C");
    HeadlessFx.waitUntil("settled", () -> !state.getPseudoClassStates().contains(WAITING));
    assertEquals("DONE", fx(state::getText));
    assertEquals("DONE", keyword("C"));
  }

  /** Else the undo would be that of the change before, and be refused. */
  @Test
  void anUndoWaitsForTheChangeThatIsOnItsWay() throws InterruptedException {
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch answer = new CountDownLatch(1);
    AtomicInteger writes = new AtomicInteger();
    files.policy =
        _ ->
            (_, _) -> {
              if (writes.incrementAndGet() == 2) {
                asked.countDown();
                try {
                  answer.await();
                } catch (InterruptedException e) {
                  throw new IllegalStateException(e);
                }
              }
              return new WritePolicy.Answer.Allow();
            };
    open("* TODO A\n* TODO B\n", "");
    select("A");
    run(CommandId.MARK_DONE);
    awaitKeyword("A", "DONE");
    select("B");
    run(CommandId.MARK_DONE);
    asked.await();
    run(CommandId.UNDO);
    answer.countDown();
    HeadlessFx.waitUntil("redo", () -> !window.commands().get(CommandId.REDO).disabled().get());
    assertEquals("* DONE A\n* TODO B\n", files.read(file));
    assertEquals(List.of(), fx(() -> window.banners().banners()));
  }

  /** The inspector still holds the entry that was selected before. */
  @Test
  void aCommandGoesToTheEntryThatHasJustBeenSelected() {
    open("* TODO A\n* TODO B\n", "");
    select("A");
    HeadlessFx.run(() -> {
      assertTrue(list().select(row -> row.plainTitle().equals("B")));
      window.commands().get(CommandId.MARK_DONE).run();
    });
    awaitFile("* TODO A\n* DONE B\n");
  }

  /** The inspector still holds the entry as it was before the undo, which is done. */
  @Test
  void aCommandRightAfterAnUndoIsNotLost() {
    open("* TODO A\n", "");
    select("A");
    run(CommandId.MARK_DONE);
    awaitKeyword("A", "DONE");
    awaitInspector("A");
    AtomicInteger runs = new AtomicInteger();
    HeadlessFx.run(() ->
        workbench
            .selectedEntriesProperty()
            .addListener((_, _, now) -> {
              if (now.size() == 1
                  && now.getFirst().keyword().equals(Optional.of("TODO"))
                  && runs.getAndIncrement() == 0) {
                window.commands().get(CommandId.MARK_DONE).run();
              }
            }));
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("run", () -> runs.get() > 0);
    HeadlessFx.waitUntil(
        "redo is forgotten", () -> window.commands().get(CommandId.REDO).disabled().get());
    awaitFile("* DONE A\n");
  }

  /** Made of the entry as the form still has it, the change would not be written. */
  @Test
  void aFieldCommittedWhileTheEntryIsReadIsAppliedToWhatIsRead() {
    // Both are for the JavaFX thread: what the window reads while it is held.
    AtomicBoolean holding = new AtomicBoolean();
    List<Runnable> held = new ArrayList<>();
    background =
        new Background(work -> {
          if (holding.get()) {
            held.add(work);
          } else {
            files.loader.execute(work);
          }
        });
    open("* A :x:\n", "tags.column = 0");
    select("A");
    type("Another tag", "undone");
    awaitFile("* A :x:undone:\n");
    HeadlessFx.waitUntil("form", () -> tagsOfForm().equals(List.of("x", "undone")));
    HeadlessFx.awaitLayout(scene);

    HeadlessFx.run(() -> holding.set(true));
    run(CommandId.UNDO);
    TestWorkspace.await(
        session,
        state ->
            state
                .content()
                .outline(file)
                .orElseThrow()
                .entries()
                .getFirst()
                .ownTags()
                .equals(List.of("x")));
    HeadlessFx.run(() -> {
      assertEquals(List.of("x", "undone"), tagsOfForm());
      commitTag("new");
      holding.set(false);
      held.forEach(files.loader::execute);
    });
    HeadlessFx.waitUntil(
        "written or refused",
        () -> files.read(file).contains("new") || !window.banners().banners().isEmpty());
    assertEquals("* A :x:new:\n", files.read(file));
    assertEquals(List.of(), fx(() -> window.banners().banners()));
  }

  /** What was asked for in the form of an entry is for that one, whatever is selected since. */
  @Test
  void aFieldCommittedWhileAnotherEntryIsReadIsForTheOneOfTheForm() {
    open("* A :x:\n* B :y:\n", "tags.column = 0");
    select("A");
    HeadlessFx.run(() -> {
      assertTrue(list().select(row -> row.plainTitle().equals("B")));
      assertEquals(List.of("x"), tagsOfForm());
      commitTag("new");
    });
    HeadlessFx.waitUntil("written", () -> files.read(file).contains("new"));
    assertEquals("* A :x:new:\n* B :y:\n", files.read(file));
    awaitInspector("B");
    assertEquals(List.of("y"), fx(this::tagsOfForm));
  }

  private List<String> tagsOfForm() {
    return workbench.inspector().model().orElseThrow().entry().info().ownTags();
  }

  private void commitTag(String tag) {
    TextField field = find(TextField.class, "Another tag");
    field.setText(tag);
    field.fireEvent(new ActionEvent());
  }

  @Test
  void aTitleThatIsBeingTypedGoesWithTheCommand() {
    open("* TODO A\n", "");
    select("A");
    TextField title = find(TextField.class, "Title");
    HeadlessFx.run(() -> {
      title.requestFocus();
      title.setText("B");
    });
    run(CommandId.MARK_DONE);
    awaitFile("* DONE B\n");
    assertEquals(List.of(), fx(() -> window.banners().banners()));
  }

  // --- Refusals --------------------------------------------------------------

  /** The session looks for changes only when it is asked to: it does not know of the edit. */
  @Test
  void anEditOfAnotherProgramIsNeverOverwritten() {
    open("* TODO A\nText\n* TODO B\n", "");
    select("A");
    files.edit(file, "Text\n", "Other text\n");
    choose("State", "DONE");

    Banner banner = awaitBanner(Banner.Tone.REFUSAL);
    assertEquals("a.org was not changed", banner.title());
    assertEquals(messages.text("operation.entry-content-changed"), banner.text());
    assertEquals("* TODO A\nOther text\n* TODO B\n", files.read(file));
    HeadlessFx.waitUntil("reloaded", () -> model().source().equals("* TODO A\nOther text\n"));
    assertEquals("TODO", keyword("A"));

    // On what is shown now, the same change is possible, and the banner goes.
    choose("State", "DONE");
    awaitFile("* DONE A\nOther text\n* TODO B\n");
    HeadlessFx.waitUntil("no banner", () -> window.banners().banners().isEmpty());
  }

  /** The other program writes after orgami has read the file, and before it replaces it. */
  @Test
  void aConflictWithAnotherProgramIsTold() {
    files.policy =
        _ ->
            (path, _) -> {
              files.edit(path, "* TODO B\n", "* TODO B, by Emacs\n");
              return new WritePolicy.Answer.Allow();
            };
    open("* TODO A\n* TODO B\n", "");
    select("A");
    run(CommandId.MARK_DONE);
    Banner banner = awaitBanner(Banner.Tone.REFUSAL);
    assertEquals(messages.text("write.changed-on-disk"), banner.text());
    assertEquals("* TODO A\n* TODO B, by Emacs\n", files.read(file));
    HeadlessFx.waitUntil("reloaded", () -> row("B, by Emacs").isPresent());
    assertEquals("TODO", keyword("A"));
    assertTrue(fx(() -> window.commands().get(CommandId.UNDO).disabled().get()));
  }

  /** What the store says of a fault of the disk; its own tests make the faults. */
  @Test
  void aChangeThatIsNotConfirmedIsNoRefusal() {
    open("* TODO A\n", "");
    var result =
        new WriteResult.ReplacedNotConfirmed(
            WriteResult.Step.FLUSH,
            "/x: Input/output error",
            WriteResult.Holds.NEW_CONTENT,
            Optional.empty(),
            new UndoToken(new UUID(0, 1), file));
    HeadlessFx.run(() ->
        new WriteBanners(messages, path -> path.getFileName().toString(), (_, _) -> {})
            .of(new Outcome.Finished("set-state", file, result, Optional.empty()))
            .ifPresent(window.banners()::show));
    Banner banner = awaitBanner(Banner.Tone.UNCONFIRMED);
    assertEquals("a.org: the change is not confirmed", banner.title());
    assertTrue(banner.text().contains("/x: Input/output error"));
    assertTrue(banner.text().endsWith(messages.text("write.unconfirmed.holds.new-content")));
  }

  @Test
  void whatThePolicyRefusesCanBeWrittenAnyway() {
    files.policy =
        _ ->
            (_, _) ->
                new WritePolicy.Answer.Refuse(new WritePolicy.Reason("emacs.locked", "/x/.#a.org"));
    open("* TODO A\n", "");
    select("A");
    run(CommandId.MARK_DONE);

    Banner banner = awaitBanner(Banner.Tone.REFUSAL);
    assertEquals("Emacs has unsaved changes to this file: /x/.#a.org", banner.text());
    assertEquals("TODO", keyword("A"));
    assertEquals("* TODO A\n", files.read(file));
    Snapshots.save("changes-write-anyway", scene);

    HeadlessFx.run(button("Write Anyway")::fire);
    awaitFile("* DONE A\n");
    awaitKeyword("A", "DONE");
    HeadlessFx.waitUntil(
        "a remark in place of the refusal",
        () ->
            window.banners().banners().stream()
                .map(Banner::tone)
                .toList()
                .equals(List.of(Banner.Tone.WARNING)));
  }

  /** With a lock as Emacs makes it, and the policy of the application. */
  @ParameterizedTest
  @EnumSource
  void theLockOfEmacsIsHeededAsThePreferencesSay(LockFiles rule) throws IOException {
    Path lock = lock();
    List<String> logged = new CopyOnWriteArrayList<>();
    Handler handler = recorder(logged);
    Logger root = Logger.getLogger("");
    root.addHandler(handler);
    try {
      open("* TODO A\n", "emacs.lock_files = \"" + rule.word() + "\"");
      select("A");
      run(CommandId.MARK_DONE);
      if (rule == LockFiles.REFUSE) {
        Banner refusal = awaitBanner(Banner.Tone.REFUSAL);
        assertEquals("a.org was not changed", refusal.title());
        assertEquals(LOCKED + lock, refusal.text());
        assertEquals("* TODO A\n", files.read(file));
        assertEquals("TODO", keyword("A"));
        Snapshots.save("changes-emacs-lock", scene);
        HeadlessFx.run(button("Write Anyway")::fire);
      }
      awaitFile("* DONE A\n");
      awaitKeyword("A", "DONE");
      if (rule == LockFiles.IGNORE) {
        HeadlessFx.waitUntil("undo", () -> !window.commands().get(CommandId.UNDO).disabled().get());
        assertEquals(List.of(), fx(() -> window.banners().banners()));
      } else {
        assertEquals(LOCKED + lock, awaitBanner(Banner.Tone.WARNING).text());
        assertEquals(1, fx(() -> window.banners().banners().size()));
      }
      assertTrue(Files.exists(lock, LinkOption.NOFOLLOW_LINKS));
    } finally {
      root.removeHandler(handler);
    }
    assertEquals(rule == LockFiles.IGNORE, logged.isEmpty());
    assertTrue(logged.stream().noneMatch(line -> line.contains("zoltan")), "the holder is logged");
  }

  private static final String LOCKED =
      "Emacs of zoltan on elsewhere.invalid has unsaved changes to this file: ";

  /** An Emacs of another machine: whether it still runs cannot be known. */
  private Path lock() throws IOException {
    Files.createDirectories(files.root());
    return Systems.lock(files.root().resolve("a.org"), "zoltan@elsewhere.invalid.7:1");
  }

  private static Handler recorder(List<String> lines) {
    return new Handler() {
      @Override
      public void publish(LogRecord logged) {
        lines.add(new SimpleFormatter().format(logged));
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
  }

  @Test
  void theRuleForLocksFollowsThePreferences() throws IOException {
    lock();
    open("* TODO A\n", "emacs.lock_files = \"refuse\"");
    select("A");
    run(CommandId.MARK_DONE);
    awaitBanner(Banner.Tone.REFUSAL);

    preferences("emacs.lock_files = \"ignore\"");
    session.refresh();
    TestWorkspace.await(
        session, state -> state.preferences().emacs().lockFiles() == LockFiles.IGNORE);
    run(CommandId.MARK_DONE);
    awaitFile("* DONE A\n");
    HeadlessFx.waitUntil("no banner", () -> window.banners().banners().isEmpty());
  }

  @Test
  void thePaletteHasTheChangesAndSaysWhyTheyAreNotAvailable() {
    open("* A\n* TODO B\n", "");
    select("A");
    assertEquals(Optional.of("No task is selected"), inPalette("Mark Done").reason());
    assertEquals(Optional.of("Nothing to undo"), inPalette("Undo").reason());
    assertEquals(Optional.of("Nothing to redo"), inPalette("Redo").reason());
    select("B");
    HeadlessFx.run(inPalette("Mark Done").action());
    awaitFile("* A\n* DONE B\n");
    HeadlessFx.waitUntil("undo", () -> !window.commands().get(CommandId.UNDO).disabled().get());
    HeadlessFx.run(inPalette("Undo: change of state").action());
    awaitFile("* A\n* TODO B\n");
    HeadlessFx.waitUntil("redo", () -> !window.commands().get(CommandId.REDO).disabled().get());
    assertTrue(inPalette("Redo: change of state").available());
  }

  private PaletteItem inPalette(String title) {
    return fx(() ->
        window.paletteItems().stream()
            .filter(item -> item.title().equals(title))
            .findFirst()
            .orElseThrow());
  }

  @Test
  void aWarningComesWithTheChange() {
    files.policy =
        _ ->
            (_, _) -> new WritePolicy.Answer.Warn(new WritePolicy.Reason("new.kind", "/x/.#a.org"));
    open("* TODO A\n", "");
    select("A");
    run(CommandId.MARK_DONE);
    awaitFile("* DONE A\n");
    Banner banner = awaitBanner(Banner.Tone.WARNING);
    assertTrue(banner.text().contains("new.kind"), "a kind that has no text is named");
  }

  @Test
  void anUndoThatWouldLoseALaterEditIsRefusedOnce() {
    open("* TODO A\n* TODO B\n", "");
    select("B");
    run(CommandId.MARK_DONE);
    awaitKeyword("B", "DONE");
    HeadlessFx.waitUntil(
        "named",
        () -> window.commands().get(CommandId.UNDO).title().equals("Undo: change of state"));
    files.edit(file, "* TODO A\n", "* TODO A, by Emacs\n");

    run(CommandId.UNDO);
    assertEquals(messages.text("undo.changed-since"), awaitBanner(Banner.Tone.REFUSAL).text());
    assertEquals("* TODO A, by Emacs\n* DONE B\n", files.read(file));
    HeadlessFx.waitUntil(
        "nothing to undo", () -> window.commands().get(CommandId.UNDO).disabled().get());
    assertTrue(fx(() -> window.commands().get(CommandId.REDO).disabled().get()));
    assertEquals("Undo", window.commands().get(CommandId.UNDO).title());
  }

  @Test
  void aNewChangeForgetsWhatWasUndone() {
    open("* TODO A\n* TODO B\n", "");
    select("A");
    run(CommandId.MARK_DONE);
    awaitFile("* DONE A\n* TODO B\n");
    run(CommandId.UNDO);
    awaitFile("* TODO A\n* TODO B\n");
    awaitKeyword("A", "TODO");
    HeadlessFx.waitUntil("redo", () -> !window.commands().get(CommandId.REDO).disabled().get());
    select("B");
    run(CommandId.MARK_DONE);
    awaitFile("* TODO A\n* DONE B\n");
    HeadlessFx.waitUntil("no redo", () -> window.commands().get(CommandId.REDO).disabled().get());
  }

  @Test
  void aReadOnlyFileSaysWhyAndHasNoFieldToChange() throws IOException {
    file = files.write("a.org", "* TODO A\n:PROPERTIES:\n:Effort: 1:00\n:END:\n");
    assertTrue(file.toFile().setWritable(false));
    preferences("");
    show(Optional.empty(), 1000, 800);
    select("A");
    assertTrue(texts().anyMatch(text -> text.contains("write-protected")));
    assertTrue(find(TextField.class, "Title").isDisabled());
    assertTrue(find(TextField.class, "Effort").isDisabled());
    assertTrue(find(ChoiceButton.class, "State").isDisabled());
    assertTrue(find(ChoiceButton.class, "Add a property").isDisabled());

    // The list cannot know: the store refuses.
    HeadlessFx.click(fx(() -> scene.lookup(".state-mark")));
    assertTrue(awaitBanner(Banner.Tone.REFUSAL).text().contains("write-protected"));
    assertTrue(file.toFile().setWritable(true));
  }

  @Test
  void nothingIsWrittenWithInvalidPreferences() {
    file = files.write("a.org", "* TODO A\nSCHEDULED: <2026-12-02 Wed>\n");
    files.preferences("[workspace]\nroots = 3\n");
    show(Optional.of(files.root()), 1000, 800);
    select("A");
    run(CommandId.MARK_DONE);
    assertEquals(
        messages.text("write.blocked.invalid-preferences"),
        awaitBanner(Banner.Tone.REFUSAL).text());
    assertEquals("* TODO A\nSCHEDULED: <2026-12-02 Wed>\n", files.read(file));
    assertFalse(Files.exists(files.data().resolve("backups")));
  }

  /** What was written before can still be undone once they are corrected. */
  @Test
  void nothingIsWrittenWhileThePreferencesHaveAnError() {
    open("* TODO A\n* TODO B\n", "");
    select("A");
    run(CommandId.MARK_DONE);
    awaitKeyword("A", "DONE");
    String valid = files.read(files.preferencesFile());
    files.preferences(valid + "\n[ui]\ntheme = 3\n");
    session.refresh();
    TestWorkspace.await(session, SessionState::hasInvalidPreferences);
    select("B");
    HeadlessFx.waitUntil("read-only", () -> find(ChoiceButton.class, "State").isDisabled());
    run(CommandId.MARK_DONE);
    assertEquals(
        messages.text("write.blocked.invalid-preferences"),
        awaitBanner(Banner.Tone.REFUSAL).text());
    assertEquals("* DONE A\n* TODO B\n", files.read(file));

    files.preferences(valid + "\n[ui]\ntheme = \"dark\"\n");
    session.refresh();
    TestWorkspace.await(session, state -> !state.hasInvalidPreferences());
    HeadlessFx.waitUntil("writable", () -> !find(ChoiceButton.class, "State").isDisabled());
    run(CommandId.UNDO);
    awaitFile("* TODO A\n* TODO B\n");
    awaitKeyword("A", "TODO");
    select("B");
    run(CommandId.MARK_DONE);
    awaitFile("* TODO A\n* DONE B\n");
  }

  @Test
  void aDryRunSaysWhatItWouldDo() {
    open("* TODO A\n", "safety.dry_run = true");
    select("A");
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil(
        "sheet", () -> texts().anyMatch("In a.org, lines added: 1, lines removed: 1."::equals));
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    assertEquals("* TODO A\n", files.read(file));
    assertEquals("TODO", keyword("A"));
    assertTrue(fx(() -> window.commands().get(CommandId.UNDO).disabled().get()));
  }

  // --- Several entries -------------------------------------------------------

  /** Each child changes the counter in the title of its parent, by which it is found. */
  @Test
  void severalEntriesAreChangedInOneStep() {
    open("* TODO P [0/2]\n** TODO A\n** TODO B\n* TODO C\n", "");
    selectAll();
    HeadlessFx.waitUntil("count", () -> texts().anyMatch("4 selected entries"::equals));
    Snapshots.save("inspector-several", scene);
    choose("State", "DONE");
    awaitFile("* DONE P [2/2]\n** DONE A\n** DONE B\n* DONE C\n");
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    run(CommandId.UNDO);
    awaitFile("* TODO P [0/2]\n** TODO A\n** TODO B\n* TODO C\n");
  }

  @Test
  void anEntryThatAnotherProgramHasChangedIsLeftOut() {
    open("* TODO A\n* TODO B\nText\n* TODO C\n", "");
    selectAll();
    HeadlessFx.waitUntil("count", () -> texts().anyMatch("3 selected entries"::equals));
    files.edit(file, "Text\n", "Other\n");
    choose("State", "DONE");
    awaitBefore("1 of 3 entries cannot be changed");
    HeadlessFx.run(button("Change the Other 2")::fire);
    awaitBanner(Banner.Tone.UNCONFIRMED);
    assertEquals("* DONE A\n* TODO B\nOther\n* DONE C\n", files.read(file));
    assertEquals(
        List.of("2 of 3 entries were changed"),
        fx(() -> window.banners().banners().stream().map(Banner::title).toList()));
  }

  private void awaitBefore(String title) {
    HeadlessFx.waitUntil(title, () -> texts().anyMatch(title::equals));
    HeadlessFx.awaitLayout(scene);
  }

  private void selectAll() {
    HeadlessFx.run(list()::requestFocus);
    HeadlessFx.type(KeyCode.DOWN);
    HeadlessFx.typeShortcut(KeyCode.A);
  }

  private Stream<String> texts() {
    return fx(() ->
        all(scene.getRoot())
            .filter(Labeled.class::isInstance)
            .map(node -> ((Labeled) node).getText())
            .filter(Objects::nonNull)
            .collect(Collectors.toList()))
        .stream();
  }

  // --- Outline, tags, dates ---------------------------------------------------

  @Test
  void anEntryOfAnOutlineIsChangedInTheSameWay() {
    open("* Garden\n** TODO A\n", "");
    chooseInSidebar("a.org");
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil(
        "outline", () -> workbench.outline().outline().select(row -> row.plainTitle().equals("A")));
    awaitInspector("A");
    run(CommandId.MARK_DONE);
    awaitFile("* Garden\n** DONE A\n");
    HeadlessFx.waitUntil(
        "shown", () -> model().state().filter(state -> state.word().equals("DONE")).isPresent());
    HeadlessFx.awaitLayout(scene);
    choose("Priority", "B");
    awaitFile("* Garden\n** DONE [#B] A\n");
  }

  @Test
  void tagsAreOfferedTypedAndChecked() {
    open("#+FILETAGS: :f:\n* A :x:x:\n", "tags.persistent = [\"home\", \"x\"]\ntags.column = 0");
    select("A");
    assertEquals(
        List.of("home", "x"),
        fx(() ->
            find(ChoiceButton.class, "Choose tags").getItems().stream()
                .map(MenuItem::getText)
                .toList()));
    assertEquals(
        1,
        fx(() ->
            all(scene.getRoot())
                .filter(node -> "f, inherited".equals(node.getAccessibleText()))
                .count()));

    type("Another tag", "to-do");
    DraftField field = fx(() -> (DraftField) find(TextField.class, "Another tag").getParent());
    assertEquals(Optional.of(messages.text("inspector.tags.invalid")), fx(field::problem));
    assertEquals("#+FILETAGS: :f:\n* A :x:x:\n", files.read(file));

    // Two changes at once: the second is made from what the first has left.
    TextField typed = field.field();
    HeadlessFx.run(() -> typed.setText("new, x home"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(texts().anyMatch("In no list of tags: new"::equals));
    HeadlessFx.run(() -> {
      typed.fireEvent(new ActionEvent());
      find(Button.class, "Remove the tag x").fire();
    });
    awaitFile("#+FILETAGS: :f:\n* A :new:home:\n");
    assertEquals(List.of(), fx(() -> window.banners().banners()));
  }

  /** The popover itself is in {@link DatesTest}. */
  @Test
  void aDateOpensTheEditorOfDatesOnTheEntry() {
    open("* TODO A\nDEADLINE: <2024-03-04 Mon>\n", "");
    List<String> asked = new ArrayList<>();
    HeadlessFx.run(() ->
        workbench.setDateEditor((entries, target, place) ->
            asked.add(
                entries.getFirst().info().title()
                    + " "
                    + ((DateEditor.Planned) target).which()
                    + " "
                    + place.getClass().getSimpleName())));
    select("A");
    HeadlessFx.click(find(Button.class, "Scheduled, None"));
    HeadlessFx.click(
        fx(() ->
            list().lookupAll(".date-label").stream()
                .filter(Node::isVisible)
                .findFirst()
                .orElseThrow()));
    assertEquals(List.of("A SCHEDULED Button", "A DEADLINE DateLabel"), asked);
  }

  // --- Properties ------------------------------------------------------------

  @Test
  void aReadOnlyPropertyIsShownOnly() {
    open(
        "* TODO A\n:PROPERTIES:\n:CASE: one\n:END:\n",
        "[[property]]\nkey = \"CASE\"\nlabel = \"Case\"\ntype = \"text\"\nread_only = true\n"
            + "[[property]]\nkey = \"OTHER\"\nlabel = \"Other\"\ntype = \"text\"\nread_only = true\n");
    select("A");
    assertEquals("one", fx(() -> find(TextField.class, "Case").getText()));
    assertTrue(find(TextField.class, "Case").isDisabled());
    assertTrue(find(Button.class, "Delete the property Case").isDisabled());
    assertEquals(
        List.of("Other…"),
        fx(() ->
            find(ChoiceButton.class, "Add a property").getItems().stream()
                .map(MenuItem::getText)
                .toList()));
  }

  @Test
  void aValueOfAnotherTypeIsExplainedAndNotSubmitted() {
    String text = "* TODO A\n:PROPERTIES:\n:COST: 12.50\n:END:\n";
    open(
        text,
        "[[property]]\nkey = \"COST\"\nlabel = \"Cost\"\ntype = \"decimal\"\n"
            + "[[property]]\nkey = \"KIND\"\nlabel = \"Kind\"\ntype = \"enum\"\n"
            + "values = [\"small\", \"large\"]\n");
    select("A");
    type("Cost", "twelve");
    DraftField field = fx(() -> (DraftField) find(TextField.class, "Cost").getParent());
    assertEquals(Optional.of(messages.text("property.invalid.decimal")), fx(field::problem));
    assertEquals(text, files.read(file));
    assertTrue(fx(() -> window.commands().get(CommandId.UNDO).disabled().get()));

    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(Optional.empty(), fx(field::problem));
    assertEquals("12.50", fx(() -> field.field().getText()));

    choose("Add a property", "Kind");
    HeadlessFx.awaitLayout(scene);
    choose("Kind", "large");
    awaitFile("* TODO A\n:PROPERTIES:\n:COST: 12.50\n:KIND:     large\n:END:\n");
  }

  /** The gate wants an entry whose identifier changes to be found by something else. */
  @Test
  void theIdentifierItselfCanBeChanged() {
    open("* TODO A\n:PROPERTIES:\n:ID:       one\n:END:\n", "");
    select("A");
    assertEquals(Optional.of("one"), model().identifier());
    choose("Add a property", "Other…");
    type("Name of the property", "id");
    HeadlessFx.awaitLayout(scene);
    type("id", "two");
    HeadlessFx.waitUntil("written", () -> files.read(file).contains("two"));
    HeadlessFx.waitUntil("shown", () -> model().identifier().equals(Optional.of("two")));
    assertEquals(List.of(), fx(() -> window.banners().banners()));
  }

  // --- What it looks like ----------------------------------------------------

  private static final String DEMO_TITLE = "Visioconférence FNEALBA";

  @ParameterizedTest
  @EnumSource
  void snapshotsOfAnEntryAndOfARefusal(Language language) {
    messages = Messages.load(language);
    files.policy =
        _ ->
            (_, _) ->
                new WritePolicy.Answer.Refuse(
                    new WritePolicy.Reason("emacs.locked", "/home/me/org/agenda/.#demo.org"));
    openDemo(1000);
    select(DEMO_TITLE);
    String suffix = language.name().toLowerCase(Locale.ROOT);
    Snapshots.save("inspector-entry-" + suffix, scene);
    run(CommandId.MARK_DONE);
    awaitBanner(Banner.Tone.REFUSAL);
    Snapshots.save("inspector-refusal-" + suffix, scene);
  }

  @Test
  void snapshotsOfTheInspectorOnTheDemonstration() {
    openDemo(1000);
    select(DEMO_TITLE);
    assertEquals(
        List.of(
            "BILL_TIME", "PELIKAN_BILLING_LABEL", "PELIKAN_BILLING_DESCRIPTION", "PELIKAN_CASE_ID"),
        model().properties().stream().map(InspectorModel.Property::key).toList());

    type("Hours", "half an hour");
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("inspector-invalid", scene);
    assertEquals(TestWorkspace.resource("/demo/demo.org"), files.read(file));
    HeadlessFx.type(KeyCode.ESCAPE);

    type("Hours", "0.75");
    HeadlessFx.waitUntil("written", () -> files.read(file).contains(":BILL_TIME: 0.75\n"));
    run(CommandId.UNDO);
    awaitFile(TestWorkspace.resource("/demo/demo.org"));
  }

  @Test
  void snapshotsOfALogWithTheTextOfTheEntry() {
    files.today = LocalDate.of(2024, 2, 29);
    open(
        """
        #+TODO: TODO WAIT(w@) | DONE
        * Garden
        ** WAIT [#A] Water the *café* plants before the holidays, and those of the neighbours :garden:
        SCHEDULED: <2024-03-01 Fri 09:30> DEADLINE: <2024-03-04 Mon>
        :PROPERTIES:
        :ID:       7a1c52b0-0c1f-4b5d-9d7e-0e8f5c2b7a11
        :Effort:   1:30
        :END:
        :LOGBOOK:
        - State "WAIT"       from "TODO"       [2024-02-28 Wed 14:05] \\\\
          Rain is forecast.
        - Rescheduled from "[2024-02-27 Tue]" on [2024-02-26 Mon 10:00]
        CLOCK: [2024-02-25 Sun 10:00]--[2024-02-25 Sun 11:30] =>  1:30
        :END:
        Twice a day.
        """,
        "");
    HeadlessFx.run(() -> list().select(row -> row.plainTitle().contains("Water")));
    HeadlessFx.waitUntil("inspector", () -> workbench.inspector().model().isPresent());
    HeadlessFx.awaitLayout(scene);
    assertEquals(
        List.of("TODO → WAIT", "Rescheduled, was 2 days ago"),
        model().log().stream().map(InspectorModel.LogLine::text).toList());
    assertEquals("Rain is forecast.", model().log().getFirst().note());
    HeadlessFx.run(button("Show the text of the entry")::fire);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("inspector-log", scene);
    ScrollPane scroll =
        fx(() -> (ScrollPane) scene.lookup(".inspector-pane").lookup(".scroll-pane"));
    HeadlessFx.run(() -> scroll.setVvalue(1));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("inspector-log-end", scene);
  }

  @Test
  void snapshotsInFrenchInANarrowWindow() {
    messages = Messages.load(Language.FRENCH);
    files.policy =
        _ ->
            (_, _) ->
                new WritePolicy.Answer.Refuse(
                    new WritePolicy.Reason("emacs.locked", "/home/me/org/agenda/.#demo.org"));
    openDemo(700);
    HeadlessFx.run(window.commands().get(CommandId.TOGGLE_SIDEBAR)::run);
    HeadlessFx.run(window.commands().get(CommandId.TOGGLE_INSPECTOR)::run);
    HeadlessFx.awaitLayout(scene);
    if (!fx(() -> scene.lookup(".inspector-pane").isVisible())) {
      HeadlessFx.run(window.commands().get(CommandId.TOGGLE_INSPECTOR)::run);
    }
    select(DEMO_TITLE);
    run(CommandId.MARK_DONE);
    awaitBanner(Banner.Tone.REFUSAL);
    Snapshots.save("changes-french-narrow", scene);
  }

  @ParameterizedTest
  @EnumSource
  void snapshotOfTheNote(Language language) {
    messages = Messages.load(language);
    open("#+TODO: TODO WAIT(w@) | DONE\n* TODO Water the café plants\n", "");
    select("Water the café plants");
    choose(messages.text("inspector.state"), "WAIT");
    NoteSheet sheet = awaitSheet();
    HeadlessFx.run(() -> sheet.text().setText("Rain is forecast."));
    HeadlessFx.awaitLayout(scene);
    // The palette would fight with the sheet for the keyboard.
    assertTrue(fx(() -> window.commands().get(CommandId.PALETTE).disabled().get()));
    Snapshots.save("inspector-note-" + language.name().toLowerCase(Locale.ROOT), scene);
  }
}
