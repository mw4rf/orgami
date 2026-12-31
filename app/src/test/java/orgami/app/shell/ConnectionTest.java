package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.history.NewRepositorySheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.session.ConnectionState;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.session.SyncState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.engine.git.ConnectionCheck.Failure;
import orgami.engine.git.ConnectionCheck.Item;
import orgami.engine.git.ConnectionCheck.Report;
import orgami.engine.sync.GitSync;

/**
 * The check of the connection and a repository made here, in the windows, with the real git on
 * temporary repositories and a script in the place of ssh. The shell of the user is never asked.
 */
@ExtendWith(HeadlessFx.class)
class ConnectionTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private TestRepositories repositories;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Session session;
  private MainWindow window;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  /** The folder of the workspace is a clone. */
  private void inClone() {
    repositories = new TestRepositories(directory, files.root(), "* First\n");
  }

  /** The folder of the workspace is in no repository; git knows who commits. */
  private void inNoRepository() throws IOException {
    repositories = new TestRepositories(directory, directory.resolve("clone"), "* First\n");
    Files.writeString(
        directory.resolve("git-config"), "[user]\n\tname = Test\n\temail = test@example.invalid\n");
    files.write("a.org", "* First\n");
    files.write("readme.txt", "not loaded\n");
  }

  private void open(String more) {
    files.git = new GitSync(repositories.starter(), GitSync.Limits.DEFAULT);
    files.preferences(
        "[git]\nenvironment = \"inherit\"\ncommit = \"manual\"\nsync = \"manual\"\nrepository = "
            + TestWorkspace.quoted(files.root())
            + "\n"
            + more
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n");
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
      new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), 1000, 700);
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
  }

  private Command command(CommandId id) {
    return window.commands().get(id);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(
        id + " enabled", () -> command(id).present().get() && !command(id).disabled().get());
    HeadlessFx.run(command(id)::run);
  }

  private Report awaitReport() {
    HeadlessFx.waitUntil(
        "report",
        () -> {
          ConnectionState state = session.connectionProperty().get();
          return !state.running() && state.report().isPresent();
        });
    return HeadlessFx.call(() -> session.connectionProperty().get().report().orElseThrow());
  }

  private Optional<Stage> preferences() {
    return HeadlessFx.call(() ->
        Window.getWindows().stream()
            .filter(Stage.class::isInstance)
            .map(Stage.class::cast)
            .filter(
                one -> one.isShowing() && messages.text("preferences.title").equals(one.getTitle()))
            .findFirst());
  }

  private static Stream<Node> all(Node node) {
    if (!node.isVisible()) {
      return Stream.of();
    }
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(ConnectionTest::all))
        : Stream.of(node);
  }

  private static String texts(Node node) {
    return HeadlessFx.call(() ->
        String.join(
            "\n",
            all(node)
                .filter(Label.class::isInstance)
                .map(label -> ((Label) label).getText())
                .toList()));
  }

  private Scene main() {
    return HeadlessFx.call(window.stage()::getScene);
  }

  private NewRepositorySheet sheet() {
    Scene scene = main();
    HeadlessFx.awaitLayout(scene);
    return HeadlessFx.call(() ->
        all(scene.getRoot())
            .filter(NewRepositorySheet.class::isInstance)
            .map(NewRepositorySheet.class::cast)
            .findFirst()
            .orElseThrow());
  }

  private void press(Node in, String key) {
    HeadlessFx.run(() ->
        all(in)
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(button -> messages.text(key).equals(button.getText()))
            .findFirst()
            .orElseThrow()
            .fire());
  }

  private Scene showChecked() {
    return showChecked(980);
  }

  private Scene showChecked(double width) {
    Stage stage = preferences().orElseThrow();
    HeadlessFx.show(stage, width, 1000);
    Scene scene = HeadlessFx.call(stage::getScene);
    HeadlessFx.awaitLayout(scene);
    // The lines came after the page was scrolled.
    HeadlessFx.run(
        () -> ((javafx.scene.control.ScrollPane) scene.lookup(".page-scroll")).setVvalue(1));
    HeadlessFx.awaitLayout(scene);
    return scene;
  }

  private String suffix() {
    return messages.text("command.sync").equals("Sync") ? "en" : "fr";
  }

  // --- The check -----------------------------------------------------------------

  @Test
  void nothingOfGitRunsWithoutThePreferenceOrTheCommand() {
    inClone();
    open("");
    assertFalse(HeadlessFx.call(() -> command(CommandId.CHECK_CONNECTION).present().get()));
    session.checkConnection();
    files.preferences(
        files.read(files.preferencesFile()).replace("[git]\n", "[git]\nenabled = true\n"));
    session.refresh();
    HeadlessFx.waitUntil("command", () -> command(CommandId.CHECK_CONNECTION).present().get());

    assertFalse(HeadlessFx.call(() -> command(CommandId.CREATE_REPOSITORY).present().get()));
    assertEquals(ConnectionState.NONE, HeadlessFx.call(() -> session.connectionProperty().get()));
    assertEquals(List.of(), repositories.commands);
  }

  @ParameterizedTest
  @EnumSource
  void theCommandShowsThePageWhereEverythingHolds(Language language) {
    messages = Messages.load(language);
    inClone();
    open("enabled = true\n");

    run(CommandId.CHECK_CONNECTION);

    assertTrue(awaitReport().isGood());
    // At the size of the window, without a hand on the page: the last line is in sight.
    Scene first = preferences().orElseThrow().getScene();
    HeadlessFx.awaitLayout(first);
    HeadlessFx.run(() -> {
      Node lines = first.lookup(".connection-lines");
      double end = lines.localToScene(lines.getBoundsInLocal()).getMaxY();
      assertTrue(end <= first.getHeight(), end + " of " + first.getHeight());
    });
    Scene scene = showChecked();
    String texts = texts(scene.getRoot());
    assertTrue(texts.contains(messages.text("connection.good")), texts);
    assertTrue(texts.contains(messages.text("connection.fact.upstream", "origin/main")), texts);
    Snapshots.save("connection-good-" + suffix(), scene);

    // Again, from the page.
    int before = repositories.commands.size();
    press(scene.getRoot(), "connection.check");
    HeadlessFx.waitUntil(
        "second check",
        () ->
            repositories.commands.stream().filter(one -> one.contains("ls-remote")).count() == 2
                && !session.connectionProperty().get().running());
    assertTrue(repositories.commands.size() > before);
  }

  @ParameterizedTest
  @EnumSource
  void aFailureOfSshSaysWhatToDoAndHasTheWordsOfGitFolded(Language language) throws IOException {
    messages = Messages.load(language);
    inClone();
    Path ssh = Files.createDirectory(directory.resolve("fake")).resolve("ssh");
    Files.writeString(
        ssh, "#!/bin/sh\necho 'git@host.invalid: Permission denied (publickey).' >&2\nexit 255\n");
    assertTrue(ssh.toFile().setExecutable(true));
    repositories.git(files.root(), "config", "core.sshCommand", "'" + ssh + "'");
    repositories.git(files.root(), "remote", "set-url", "origin", "git@host.invalid:notes.git");
    open("enabled = true\n");

    run(CommandId.CHECK_CONNECTION);

    assertEquals(Optional.of(Failure.NO_KEY_ACCEPTED), awaitReport().line(Item.REMOTE).failure());
    Scene scene = showChecked();
    String texts = texts(scene.getRoot());
    assertTrue(texts.contains(messages.text("connection.failure.no-key-accepted")), texts);
    assertTrue(texts.contains(messages.text("connection.help.no-key-accepted")), texts);
    HeadlessFx.run(
        () -> ((ToggleButton) scene.lookup(".connection-details-button")).setSelected(true));
    showChecked(980);
    Snapshots.save("connection-failure-" + suffix(), scene);
    showChecked(760);
    Snapshots.save("connection-narrow-" + suffix(), scene);
  }

  // --- A repository made here --------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void aRepositoryIsMadeAfterASheetThatSaysSo(Language language) throws IOException {
    messages = Messages.load(language);
    inNoRepository();
    open("enabled = true\ncommit_message = \"first\"\n");
    run(CommandId.CHECK_CONNECTION);
    assertEquals(Optional.of(Failure.NO_REPOSITORY), awaitReport().line(Item.REPOSITORY).failure());
    Scene page = showChecked();
    Snapshots.save("connection-no-repository-" + suffix(), page);

    press(page.getRoot(), "command.create-repository");
    HeadlessFx.waitUntil("the sheet", () -> window.sheets().openProperty().get());
    assertTrue(preferences().isEmpty());
    NewRepositorySheet sheet = sheet();
    Snapshots.save("connection-create-" + suffix(), main());
    assertFalse(Files.exists(files.root().resolve(".git")));

    press(sheet, "connection.create.do");
    HeadlessFx.waitUntil(
        "the end",
        () ->
            all(sheet)
                .anyMatch(node ->
                    node instanceof Label label
                        && label.getText().equals(messages.count("connection.create.made", 1))));
    Snapshots.save("connection-created-" + suffix(), main());

    assertEquals("a.org", repositories.git(files.root(), "ls-tree", "-r", "--name-only", "HEAD"));
    assertEquals("first", repositories.git(files.root(), "log", "--format=%s"));
    assertEquals("?? readme.txt", repositories.git(files.root(), "status", "--porcelain"));
    assertEquals("* First\n", files.read(files.root().resolve("a.org")));
    // The check runs again by itself, and nothing of the synchronisation is recorded.
    HeadlessFx.waitUntil(
        "on this machine only",
        () ->
            session
                .connectionProperty()
                .get()
                .report()
                .orElseThrow()
                .line(Item.UPSTREAM)
                .failure()
                .equals(Optional.of(Failure.NO_REMOTE)));
    assertEquals(SyncState.NONE, HeadlessFx.call(() -> session.syncProperty().get()));
    assertFalse(HeadlessFx.call(() -> command(CommandId.CREATE_REPOSITORY).present().get()));
    press(sheet, "connection.create.close");
    assertFalse(HeadlessFx.call(() -> window.sheets().openProperty().get()));
  }

  @Test
  void withoutAnIdentityTheSheetSaysWhatToDo() throws IOException {
    inNoRepository();
    Files.writeString(directory.resolve("git-config"), "[user]\n\tuseConfigOnly = true\n");
    open("enabled = true\n");
    run(CommandId.CHECK_CONNECTION);
    awaitReport();
    run(CommandId.CREATE_REPOSITORY);
    NewRepositorySheet sheet = sheet();

    press(sheet, "connection.create.do");

    HeadlessFx.waitUntil(
        "help",
        () ->
            all(sheet)
                .anyMatch(node ->
                    node instanceof Label label
                        && label.getText().equals(messages.text("sync.help.identity-missing"))));
    assertTrue(texts(sheet).contains("The repository is there, but has no version yet"));
    assertTrue(Files.exists(files.root().resolve(".git")));
  }

  @Test
  void theSheetCanBeLeftAndADryRunOffersNone() throws IOException {
    inNoRepository();
    open("enabled = true\n");
    run(CommandId.CHECK_CONNECTION);
    awaitReport();
    // The button of the page closes the preferences, which have the keyboard.
    press(preferences().orElseThrow().getScene().getRoot(), "command.create-repository");
    HeadlessFx.waitUntil("the sheet", () -> window.sheets().openProperty().get());
    HeadlessFx.waitUntil("focus", () -> window.stage().isFocused());
    HeadlessFx.type(KeyCode.ESCAPE);
    assertFalse(HeadlessFx.call(() -> window.sheets().openProperty().get()));
    assertFalse(Files.exists(files.root().resolve(".git")));

    files.preferences(files.read(files.preferencesFile()) + "[safety]\ndry_run = true\n");
    session.refresh();
    TestWorkspace.await(session, state -> state.preferences().safety().dryRun());
    session.checkConnection();
    HeadlessFx.waitUntil(
        "not offered", () -> !command(CommandId.CREATE_REPOSITORY).present().get());
  }
}
