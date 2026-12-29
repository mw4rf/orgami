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
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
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
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.DraftField;
import orgami.app.controls.NoteSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.InspectorModel;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.session.Session;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.work.Background;
import orgami.engine.preferences.InterfacePreferences;
import orgami.store.WritePolicy;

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
    files.preferences(settings + "\n[workspace]\nroots = [\"" + files.root() + "\"]" + ALL);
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
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(window, session, Background.standard(), messages, (_, _, _, _) -> {});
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
      HeadlessFx.click(
          fx(() ->
              all(scene.lookup(".sidebar-list"))
                  .filter(ListCell.class::isInstance)
                  .filter(cell ->
                      all(cell)
                          .anyMatch(node ->
                              node instanceof Labeled label && "All".equals(label.getText())))
                  .findFirst()
                  .orElseThrow()));
    } else {
      HeadlessFx.run(window.commands().get(CommandId.SHOW_LIST)::run);
    }
    HeadlessFx.waitUntil(
        "list",
        () ->
            list().listProperty().get().size() > 0
                && list().statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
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

  // --- The bytes that Emacs writes (plan/FIDELITY.md F01, F08, F09) -------------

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
        "property-delete-last"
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
    HeadlessFx.run(button("Continue without a note")::fire);
    awaitFile("#+TODO: TODO WAIT(w@) | DONE\n* WAIT A\n");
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

  @Test
  void whatThePolicyRefusesCanBeWrittenAnyway() {
    files.policy =
        _ ->
            (_, _) ->
                new WritePolicy.Answer.Refuse(new WritePolicy.Reason("emacs.lock", "/x/.#a.org"));
    open("* TODO A\n", "");
    select("A");
    run(CommandId.MARK_DONE);

    Banner banner = awaitBanner(Banner.Tone.REFUSAL);
    assertEquals("Emacs has unsaved changes to this file: /x/.#a.org", banner.text());
    assertEquals("TODO", keyword("A"));
    assertEquals("* TODO A\n", files.read(file));
    Snapshots.save("changes-write-anyway", scene);

    HeadlessFx.run(button("Write anyway")::fire);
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

  @Test
  void aDryRunSaysWhatItWouldDo() {
    open("* TODO A\n", "safety.dry_run = true");
    select("A");
    run(CommandId.MARK_DONE);
    Banner banner = awaitBanner(Banner.Tone.INFORMATION);
    assertEquals("In a.org, lines added: 1, lines removed: 1.", banner.text());
    assertEquals("* TODO A\n", files.read(file));
    assertEquals("TODO", keyword("A"));
    assertTrue(fx(() -> window.commands().get(CommandId.UNDO).disabled().get()));
  }

  // --- Several entries -------------------------------------------------------

  /** Each child changes the counter in the title of its parent, by which it is found. */
  @Test
  void severalEntriesAreChangedOneAfterTheOther() {
    open("* TODO P [0/2]\n** TODO A\n** TODO B\n* TODO C\n", "");
    selectAll();
    HeadlessFx.waitUntil("count", () -> texts().anyMatch("4 selected entries"::equals));
    Snapshots.save("inspector-several", scene);
    choose("State", "DONE");
    awaitFile("* DONE P [2/2]\n** DONE A\n** DONE B\n* DONE C\n");
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    // One write each, so one step each.
    run(CommandId.UNDO);
    awaitFile("* DONE P [2/2]\n** DONE A\n** DONE B\n* TODO C\n");
  }

  @Test
  void theFirstRefusalEndsTheChangesOfSeveralEntries() {
    open("* TODO A\n* TODO B\nText\n* TODO C\n", "");
    selectAll();
    HeadlessFx.waitUntil("count", () -> texts().anyMatch("3 selected entries"::equals));
    files.edit(file, "Text\n", "Other\n");
    choose("State", "DONE");
    awaitBanner(Banner.Tone.REFUSAL);
    awaitBanner(Banner.Tone.WARNING);
    assertEquals("* DONE A\n* TODO B\nOther\n* TODO C\n", files.read(file));
    assertTrue(
        window.banners().banners().stream()
            .anyMatch(banner -> banner.title().equals("1 of 3 entries were changed")));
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

  // --- Properties ------------------------------------------------------------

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

  @Test
  void snapshotsOfTheInspectorOnTheDemonstration() {
    openDemo(1000);
    select(DEMO_TITLE);
    Snapshots.save("inspector-demo", scene);
    assertEquals(
        List.of("BILL_TIME", "PELIKAN_BILLING_LABEL", "PELIKAN_BILLING_DESCRIPTION"),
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
        List.of("TODO → WAIT", "Rescheduled, was 2 days ago", "Clocked 1:30"),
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
                    new WritePolicy.Reason("emacs.lock", "/home/me/org/agenda/.#demo.org"));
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

  @Test
  void snapshotOfTheNote() {
    open("#+TODO: TODO WAIT(w@) | DONE\n* TODO Water the café plants\n", "");
    select("Water the café plants");
    choose("State", "WAIT");
    NoteSheet sheet = awaitSheet();
    HeadlessFx.run(() -> sheet.text().setText("Rain is forecast."));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("changes-note", scene);
  }
}
