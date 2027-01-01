package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.lang.System.Logger.Level;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.command.PaletteItem;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.NoteSheet;
import orgami.app.controls.SyncIndicator;
import orgami.app.history.ConflictSheet;
import orgami.app.history.GitQuestionSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.session.SyncRecord;
import orgami.app.session.SyncState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.BackupSheet;
import orgami.app.views.SyncLogSheet;
import orgami.app.write.Capture;
import orgami.app.write.Change;
import orgami.app.write.ClockChanges;
import orgami.app.write.Outcome;
import orgami.app.write.Outcome.Obstacle;
import orgami.app.write.PairOutcome;
import orgami.app.write.Part;
import orgami.app.write.PartsOutcome;
import orgami.app.write.SelectedEntry;
import orgami.app.write.StructureChanges;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.ProcessStarter;
import orgami.engine.git.Questions;
import orgami.engine.git.Questions.Kind;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.WrittenPath;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.NewEntry;
import orgami.engine.operations.RestoreEntry;
import orgami.engine.operations.SetTitle;
import orgami.engine.preferences.Preferences;
import orgami.engine.sync.GitSync;
import orgami.engine.sync.StepResult;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;
import orgami.engine.write.OperationRequests;
import orgami.engine.write.OperationRequests.Pair;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.store.Fingerprint;
import orgami.store.GitIndexLock;
import orgami.store.Log;
import orgami.store.VersionRequests;
import orgami.store.WritePolicy;
import orgami.store.WriteRequest;

/** Synchronisations asked for in the window, with the real git on temporary repositories. */
@ExtendWith(HeadlessFx.class)
class SyncTest {
  private static final String TEXT = "* TODO First\n* TODO Second\n* TODO Third\n";
  private static final String VIEW =
      "[[view]]\nname = \"All\"\n[[view.block]]\nquery = \"done or not done\"\n";
  private static final String GIT =
      "[git]\nenabled = true\ncommit = \"manual\"\nsync = \"manual\"\ncommit_message = \"from the test\"\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private TestRepositories repositories;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path file;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    repositories = new TestRepositories(directory, files.root(), TEXT);
    file = files.root().resolve("a.org");
    use(repositories.starter());
  }

  /** Lets go of a git that a failed test has left waiting. */
  @AfterEach
  void close() {
    letGo();
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void use(ProcessStarter starter) {
    files.git =
        new GitSync(starter, new GitSync.Limits(Duration.ofSeconds(50), Duration.ofSeconds(50)));
  }

  private void preferences(String settings) {
    files.preferences(
        settings.replace(
                "enabled = true\n",
                "enabled = true\nrepository = " + TestWorkspace.quoted(files.root()) + "\n")
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n"
            + VIEW);
  }

  private void open(String settings) {
    preferences(settings);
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
    HeadlessFx.show(window.stage(), 1000, 700);
    scene = HeadlessFx.call(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
    SidebarLines.click(scene, "All");
    awaitRow("Second");
  }

  private AgendaListView list() {
    return workbench.list().list();
  }

  private void awaitRow(String title) {
    HeadlessFx.waitUntil(
        "row " + title,
        () ->
            list().statusProperty().get() == AgendaListView.Status.READY
                && list().listProperty().get().items().stream()
                    .anyMatch(
                        item -> item instanceof EntryRow row && row.plainTitle().equals(title)));
    HeadlessFx.awaitLayout(scene);
  }

  private void select(String title) {
    HeadlessFx.run(() -> {
      list().requestFocus();
      assertTrue(list().select(row -> row.plainTitle().equals(title)));
    });
  }

  private List<String> selected() {
    return HeadlessFx.call(
        () -> workbench.selectedEntriesProperty().get().stream().map(EntryInfo::title).toList());
  }

  private Command command(CommandId id) {
    return window.commands().get(id);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !command(id).disabled().get());
    HeadlessFx.run(command(id)::run);
  }

  private SyncState sync() {
    return HeadlessFx.call(() -> session.syncProperty().get());
  }

  /** Synchronises and returns what became of it. */
  private SyncRecord synchronise() {
    int before = sync().records().size();
    run(CommandId.SYNC);
    return awaitEnd(before);
  }

  private SyncRecord awaitEnd(int before) {
    HeadlessFx.waitUntil("end", () -> session.syncProperty().get().records().size() > before);
    HeadlessFx.awaitLayout(scene);
    return sync().records().getFirst();
  }

  private static SyncResult result(SyncRecord record) {
    return assertInstanceOf(SyncRecord.Ran.class, record.end()).result();
  }

  private static void assertFailed(SyncStep step, SyncFailure reason, SyncRecord record) {
    var failure = result(record).failure().orElseThrow();
    assertEquals(reason, failure.reason());
    assertEquals(step, failure.step());
  }

  private void awaitStep(SyncStep step) {
    HeadlessFx.waitUntil(
        "step " + step, () -> session.syncProperty().get().running().equals(Optional.of(step)));
  }

  /** Has git wait in the middle of a step, until {@link #letGo}, and not for ever. */
  private void holdAt(String hook) {
    repositories.hook(
        hook,
        "touch '"
            + WrittenPath.of(directory.resolve("held"))
            + "'\n"
            + "i=0\n"
            + "while [ ! -e '"
            + WrittenPath.of(directory.resolve("go"))
            + "' ] && [ $i -lt 900 ]; do\n"
            + "  sleep 0.05; i=$((i+1))\n"
            + "done");
  }

  private void awaitHeld() {
    HeadlessFx.waitUntil("git waits", () -> Files.exists(directory.resolve("held")));
  }

  private void letGo() {
    files.write(directory.resolve("go"), new byte[0]);
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(SyncTest::all))
        : Stream.of(node);
  }

  private <T extends Node> Optional<T> node(Class<T> type) {
    return HeadlessFx.call(
        () -> all(scene.getRoot()).filter(type::isInstance).map(type::cast).findFirst());
  }

  private String status() {
    return node(SyncIndicator.class).map(SyncIndicator::text).orElseThrow();
  }

  private String log() {
    run(CommandId.SHOW_SYNC_LOG);
    HeadlessFx.awaitLayout(scene);
    SyncLogSheet sheet = node(SyncLogSheet.class).orElseThrow();
    return HeadlessFx.call(() ->
        String.join(
            "\n",
            all(sheet)
                .filter(Label.class::isInstance)
                .map(label -> ((Label) label).getText())
                .toList()));
  }

  @Test
  void theLogSaysWhatBecameOfALockThatGitLeft() {
    Messages messages = Messages.load(Language.ENGLISH);
    SyncResult result =
        new SyncResult(
            List.of(
                new StepResult.Failed(
                    SyncStep.ADD, SyncFailure.TIMEOUT, OptionalInt.empty(), List.of())),
            List.of(),
            0,
            List.of(),
            0,
            Optional.of(GitIndexLock.Removal.REMOVED));
    SyncRecord record = new SyncRecord(Instant.EPOCH, Map.of(), new SyncRecord.Ran(result));
    List<String> texts =
        HeadlessFx.call(() -> {
          SyncLogSheet sheet = new SyncLogSheet(messages, () -> {});
          sheet.show(
              new SyncState(Optional.empty(), List.of(record)), LocalDate.EPOCH, ZoneOffset.UTC);
          // The records are the content of a scroll pane, which has no skin yet.
          return all(((ScrollPane) sheet.lookup(".scroll-pane")).getContent())
              .filter(Label.class::isInstance)
              .map(label -> ((Label) label).getText())
              .toList();
        });

    assertTrue(texts.contains(messages.text("sync.log.lock.removed")));
  }

  // --- What ssh asks ------------------------------------------------------------

  /** Reaches the remote by a script that asks for a passphrase and about the host, as ssh does. */
  private void askLikeSsh(String passphrase) throws IOException {
    Path expected = Files.writeString(directory.resolve("expected"), passphrase);
    Path ssh = directory.resolve("ssh");
    Files.writeString(
        ssh,
        """
        #!/bin/sh
        answer=$("$SSH_ASKPASS" "Enter passphrase for key 'k': ") || exit 255
        [ "$answer" = "$(cat '%s')" ] || exit 255
        answer=$("$SSH_ASKPASS" "Continue connecting (yes/no/[fingerprint])? ") || exit 255
        [ "$answer" = yes ] || exit 255
        for command; do :; done
        exec sh -c "$command"
        """
            .formatted(expected));
    assertTrue(ssh.toFile().setExecutable(true));
    repositories.git(repositories.here, "config", "core.sshCommand", "'" + ssh + "'");
    repositories.git(repositories.here, "config", "ssh.variant", "ssh");
    repositories.git(
        repositories.here,
        "remote",
        "set-url",
        "origin",
        "git@example.invalid:" + repositories.remote);
  }

  private void awaitQuestion(Kind kind) {
    HeadlessFx.waitUntil(
        "question " + kind,
        () ->
            all(scene.getRoot())
                .filter(GitQuestionSheet.class::isInstance)
                .map(GitQuestionSheet.class::cast)
                .anyMatch(sheet -> sheet.field().isPresent() == (kind == Kind.SECRET)));
    HeadlessFx.awaitLayout(scene);
  }

  private void answerBoth(String passphrase) {
    awaitQuestion(Kind.SECRET);
    HeadlessFx.run(() -> {
      GitQuestionSheet sheet =
          (GitQuestionSheet)
              all(scene.getRoot())
                  .filter(GitQuestionSheet.class::isInstance)
                  .findFirst()
                  .orElseThrow();
      sheet.field().orElseThrow().setText(passphrase);
    });
    HeadlessFx.type(KeyCode.ENTER);
    awaitQuestion(Kind.CONFIRM);
    HeadlessFx.click(
        scene,
        () ->
            all(scene.getRoot())
                .filter(node ->
                    node instanceof Button button
                        && button.getText().equals(messages.text("git.question.give.confirm")))
                .findFirst()
                .orElseThrow());
  }

  /** Nobody answers: quitting takes its time and no more, and the sheet goes. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void aQuestionThatIsOpenDoesNotKeepOrgamiFromQuitting() throws IOException {
    Path data = Files.createTempDirectory(Path.of("/tmp"), "orgami");
    try {
      askLikeSsh("marker");
      files.git =
          new GitSync(
              repositories.starter(),
              new GitSync.Limits(Duration.ofSeconds(50), Duration.ofSeconds(50)),
              GitEnvironment.inherited().with(new Questions(data)));
      files.edit(file, "First", "Changed here");
      open("[git]\nenabled = true\nquit_seconds = 3\n");
      awaitQuestion(Kind.SECRET);

      long start = System.nanoTime();
      session.close();
      session.closed().toCompletableFuture().join();
      Duration took = Duration.ofNanos(System.nanoTime() - start);
      assertTrue(took.toSeconds() < 20, took::toString);
      HeadlessFx.waitUntil(
          "gone", () -> all(scene.getRoot()).noneMatch(GitQuestionSheet.class::isInstance));
      assertFalse(repositories.pushed("a.org").contains("Changed here"));
    } finally {
      try (Stream<Path> found = Files.walk(data)) {
        for (Path one : found.sorted(Comparator.reverseOrder()).toList()) {
          Files.delete(one);
        }
      }
    }
  }

  /** The sheet makes room for what ssh asks, and comes back with what was chosen. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void whatSshAsksComesBeforeTheChoiceBetweenTwoVersions() throws IOException {
    Path data = Files.createTempDirectory(Path.of("/tmp"), "orgami");
    try {
      files.git =
          new GitSync(
              repositories.starter(),
              new GitSync.Limits(Duration.ofSeconds(50), Duration.ofSeconds(50)),
              GitEnvironment.inherited().with(new Questions(data)));
      open(GIT);
      repositories.pushFromThere("a.org", TEXT.replace("First", "From there"));
      files.edit(file, "First", "Changed here");
      files.refresh(session, file);
      int before = sync().records().size();
      run(CommandId.SYNC);
      awaitEnd(before);
      askLikeSsh("marker");

      run(CommandId.RESOLVE_CONFLICT);
      HeadlessFx.waitUntil("read", () -> choice("conflict.mine").isPresent());
      HeadlessFx.awaitLayout(scene);
      HeadlessFx.run(() -> choice("conflict.mine").orElseThrow().fire());
      HeadlessFx.run(() -> choice("conflict.merge").orElseThrow().fire());
      // What the other side has now; then the merge is sent.
      answerBoth("marker");
      answerBoth("marker");
      HeadlessFx.waitUntil("sent", () -> repositories.pushed("a.org").contains("Changed here"));
      HeadlessFx.waitUntil("closed", () -> !window.sheets().openProperty().get());
    } finally {
      try (Stream<Path> found = Files.walk(data)) {
        for (Path one : found.sorted(Comparator.reverseOrder()).toList()) {
          Files.delete(one);
        }
      }
    }
  }

  private Optional<ButtonBase> choice(String key) {
    return all(scene.getRoot())
        .filter(ConflictSheet.class::isInstance)
        .flatMap(SyncTest::all)
        .filter(ButtonBase.class::isInstance)
        .map(ButtonBase.class::cast)
        .filter(button -> button.getText().equals(messages.text(key)))
        .findFirst();
  }

  /** The pull and the push each ask both questions. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void whatSshAsksIsAnsweredInTheWindow() throws IOException {
    String marker = "marker6f1d0c";
    // Short, as the path of a socket has to be.
    Path data = Files.createTempDirectory(Path.of("/tmp"), "orgami");
    List<String> logged = new CopyOnWriteArrayList<>();
    Log.sendTo(Optional.of(sink(logged)));
    try {
      askLikeSsh(marker);
      files.git =
          new GitSync(
              repositories.starter(),
              new GitSync.Limits(Duration.ofSeconds(50), Duration.ofSeconds(50)),
              GitEnvironment.inherited().with(new Questions(data)));
      open(GIT);
      files.edit(file, "First", "Changed here");
      files.refresh(session, file);
      int before = sync().records().size();

      run(CommandId.SYNC);
      for (int i = 0; i < 2; i++) {
        answerBoth(marker);
      }

      assertTrue(result(awaitEnd(before)).failure().isEmpty());
      assertTrue(repositories.pushed("a.org").contains("Changed here"));
      assertTrue(node(GitQuestionSheet.class).isEmpty());
      assertFalse(log().contains(marker));
      assertTrue(logged.stream().noneMatch(line -> line.contains(marker)));
      Files.delete(directory.resolve("expected"));
      for (Path root : List.of(directory, data)) {
        try (Stream<Path> found = Files.walk(root)) {
          for (Path one : found.filter(Files::isRegularFile).toList()) {
            String content = new String(Files.readAllBytes(one), StandardCharsets.ISO_8859_1);
            assertFalse(content.contains(marker), "in a file");
          }
        }
      }
    } finally {
      Log.sendTo(Optional.empty());
      try (Stream<Path> found = Files.walk(data)) {
        for (Path one : found.sorted(Comparator.reverseOrder()).toList()) {
          Files.delete(one);
        }
      }
    }
  }

  private static Log.Sink sink(List<String> lines) {
    return new Log.Sink() {
      @Override
      public void accept(Level level, String source, String message) {
        lines.add(message);
      }

      @Override
      public CompletableFuture<List<String>> tail(int count) {
        return CompletableFuture.completedFuture(List.of());
      }
    };
  }

  private void closeLog() {
    HeadlessFx.type(KeyCode.ESCAPE);
    assertTrue(node(SyncLogSheet.class).isEmpty());
  }

  private Optional<Banner> refusal() {
    return HeadlessFx.call(() ->
        window.banners().banners().stream()
            .filter(banner -> banner.tone() == Banner.Tone.REFUSAL)
            .findFirst());
  }

  private List<String> menu() {
    return HeadlessFx.call(() ->
        ((MenuBar) scene.lookup(".menu-bar"))
            .getMenus().getFirst().getItems().stream().map(MenuItem::getText).toList());
  }

  private List<String> palette() {
    return HeadlessFx.call(() -> window.paletteItems().stream().map(PaletteItem::title).toList());
  }

  private static <T> T ask(Consumer<Consumer<T>> question) {
    AtomicReference<T> answer = new AtomicReference<>();
    HeadlessFx.run(() -> question.accept(answer::set));
    HeadlessFx.waitUntil("answer", () -> answer.get() != null);
    return answer.get();
  }

  private SelectedEntry entry(String title) {
    return HeadlessFx.call(() ->
        session.stateProperty().get().content().listedFiles().stream()
            .flatMap(outline -> outline.entries().stream())
            .filter(entry -> entry.title().equals(title))
            .map(SelectedEntry::new)
            .findFirst()
            .orElseThrow());
  }

  private static void assertHeld(Outcome outcome) {
    assertEquals(
        Obstacle.SYNCHRONISING, assertInstanceOf(Outcome.Blocked.class, outcome).obstacle());
  }

  // --- When it runs, and when not --------------------------------------------

  @Test
  void nothingOfGitRunsWithoutTheCommand() {
    open(GIT);
    assertEquals("Not synchronised yet", status());
    assertTrue(palette().containsAll(List.of("Sync", "Show Sync Log")));
    assertEquals(1, menu().stream().filter("Sync"::equals).count());

    select("First");
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil("written", () -> files.read(file).startsWith("* DONE First"));
    files.edit(file, "Third", "Fourth");
    session.refresh();
    awaitRow("Fourth");
    assertTrue(log().contains("Nothing was synchronised since orgami started."));
    closeLog();

    assertEquals(List.of(), repositories.commands);
    synchronise();
    assertFalse(repositories.commands.isEmpty());
  }

  @Test
  void thereIsNoCommandWithoutThePreference() {
    // The repository is there, and only the preference stands between it and git.
    String off =
        "[git]\nenabled = false\nrepository = " + TestWorkspace.quoted(files.root()) + "\n";
    open(off);
    for (List<String> names : List.of(palette(), menu())) {
      assertFalse(names.contains("Sync"));
      assertFalse(names.contains("Show Sync Log"));
    }
    assertEquals("", status());
    HeadlessFx.run(command(CommandId.SYNC)::run);
    HeadlessFx.run(command(CommandId.SHOW_SYNC_LOG)::run);
    session.synchronise();

    // The preference counts at once, both ways.
    preferences(GIT);
    session.refresh();
    HeadlessFx.waitUntil("command", () -> command(CommandId.SYNC).present().get());
    assertTrue(palette().contains("Sync"));
    assertEquals(1, menu().stream().filter("Sync"::equals).count());
    preferences(off);
    session.refresh();
    HeadlessFx.waitUntil("no command", () -> !command(CommandId.SYNC).present().get());
    assertFalse(menu().contains("Sync"));
    // The session has long looked at what was asked for before the preferences changed.
    assertEquals(SyncState.NONE, sync());
    assertEquals(List.of(), repositories.commands);
  }

  @Test
  void aDryRunAndInvalidPreferencesRefuseItAndSayWhy() {
    open(GIT + "[safety]\ndry_run = true\n");
    SyncRecord dry = synchronise();
    assertEquals(new SyncRecord.NotStarted(SyncRecord.Reason.DRY_RUN), dry.end());
    assertTrue(status().startsWith("Not synchronised: this is a dry run"));
    assertTrue(refusal().orElseThrow().text().contains("would commit and push"));

    preferences(GIT);
    session.refresh();
    TestWorkspace.await(session, state -> !state.preferences().safety().dryRun());
    preferences(GIT + "[safety]\ndry_run = 3\n");
    session.refresh();
    TestWorkspace.await(session, SessionState::hasInvalidPreferences);
    assertEquals(
        new SyncRecord.NotStarted(SyncRecord.Reason.INVALID_PREFERENCES), synchronise().end());
    assertEquals(List.of(), repositories.commands);
  }

  // --- What it does ------------------------------------------------------------

  @Test
  void aCleanRunCommitsAndPushesTheFilesOfTheWorkspaceOnly() {
    open(GIT);
    files.write("readme.txt", "changed here\n");
    select("First");
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil("written", () -> files.read(file).startsWith("* DONE First"));

    SyncRecord record = synchronise();

    assertTrue(record.isGood());
    assertEquals(List.of("a.org"), repositories.lastCommit());
    assertEquals(files.read(file).strip(), repositories.pushed("a.org"));
    assertEquals(
        "from the test", repositories.git(repositories.remote, "log", "-1", "--format=%s", "main"));
    assertEquals("one", repositories.pushed("readme.txt"));
    assertEquals(1, result(record).leftAlone());
    // The fixed clock of the tests.
    assertEquals("Synchronised · 9:30", status());
    assertEquals(Optional.empty(), refusal());
    String log = log();
    assertTrue(log.contains("1 file committed"), log);
    assertTrue(log.contains("1 branch pushed"), log);
    assertTrue(log.contains("1 changed file of the repository was left as it is"), log);
    // Names, never content.
    assertFalse(log.contains("First"), log);
    closeLog();

    assertEquals(SyncResult.Outcome.NOTHING_TO_DO, result(synchronise()).outcome());
    assertEquals("Already synchronised · 9:30", status());
  }

  /** The session looks for changes only when it is asked to: the run itself has to. */
  @Test
  void whatTheMergeChangesIsShownAndTheSelectionStays() {
    open(GIT);
    select("Second");
    repositories.pushFromThere("a.org", "* TODO New one\n" + TEXT);

    assertTrue(synchronise().isGood());

    awaitRow("New one");
    HeadlessFx.waitUntil(
        "selection",
        () ->
            workbench.selectedEntriesProperty().get().stream()
                .map(EntryInfo::title)
                .toList()
                .equals(List.of("Second")));
    assertEquals(List.of("Second"), selected());
    // What is selected is the entry of the new text.
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil("written", () -> files.read(file).contains("* DONE Second"));
  }

  @Test
  void aConflictTouchesNothingAndIsExplained() {
    open(GIT);
    repositories.pushFromThere("a.org", TEXT.replace("First", "Theirs"));
    files.edit(file, "First", "Ours");
    String text = files.read(file);

    SyncRecord record = synchronise();

    assertFailed(SyncStep.REHEARSE, SyncFailure.NEEDS_CHOICE, record);
    assertEquals(List.of(file), result(record).conflictedFiles());
    assertTrue(repositories.commands.stream().noneMatch(command -> command.contains("push")));
    assertTrue(repositories.commands.stream().noneMatch(command -> command.contains("merge")));
    assertEquals(text, files.read(file));
    assertEquals("Not synchronised: both sides changed the same notes · 9:30", status());
    Banner banner = refusal().orElseThrow();
    assertTrue(banner.text().contains("Your files are as they were"));
    String log = log();
    assertTrue(log.contains(file.toString()), log);
    assertFalse(log.contains("Ours") || log.contains("Theirs"), log);
    closeLog();

    // A write passes again: nothing waits for an end by hand.
    select("Second");
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil("written", () -> files.read(file).contains("* DONE Second"));
  }

  @Test
  void aConflictThatWasMadeByHandIsExplained() {
    open(GIT);
    files.write(".git/MERGE_HEAD", "");
    assertFailed(SyncStep.STATUS, SyncFailure.UNFINISHED_OPERATION, synchronise());
    assertTrue(repositories.commands.stream().noneMatch(command -> command.contains("fetch")));
  }

  @Test
  void localChangesInTheWayAreExplained() {
    open(GIT);
    repositories.pushFromThere("readme.txt", "theirs\n");
    files.write("readme.txt", "ours\n");
    Path readme = files.root().resolve("readme.txt");

    SyncRecord record = synchronise();

    assertFailed(SyncStep.MERGE, SyncFailure.LOCAL_CHANGES_IN_THE_WAY, record);
    assertEquals(List.of(readme), result(record).blockingFiles());
    assertTrue(refusal().orElseThrow().text().contains("orgami does not commit them"));
    assertTrue(log().contains(readme.toString()));
    assertEquals("ours\n", files.read(readme));
  }

  /** The other rule for the locks of Emacs lets the merge be made. */
  @ParameterizedTest
  @ValueSource(strings = {"refuse", "warn"})
  void aFileThatEmacsHoldsMakesTheMergeWait(String rule) {
    open(GIT + "[emacs]\nlock_files = \"" + rule + "\"\n");
    files.write(".#a.org", "ann@elsewhere.7:1");
    repositories.pushFromThere("a.org", TEXT.replace("First", "Theirs"));

    SyncRecord record = synchronise();

    if (rule.equals("refuse")) {
      assertFailed(SyncStep.MERGE, SyncFailure.HELD_BY_ANOTHER_PROGRAM, record);
      assertEquals(List.of(file), result(record).blockingFiles());
      assertEquals(TEXT, files.read(file));
    } else {
      assertTrue(record.isGood());
    }
  }

  // --- Writes while it runs ----------------------------------------------------

  @Test
  void aWriteDuringARunIsRefusedAndSucceedsAfterIt() {
    open(GIT);
    select("First");
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil("written", () -> files.read(file).startsWith("* DONE First"));
    String before = files.read(file);
    holdAt("pre-commit");
    run(CommandId.SYNC);
    awaitHeld();
    awaitStep(SyncStep.COMMIT);
    assertTrue(HeadlessFx.call(() -> command(CommandId.SYNC).disabled().get()));
    assertEquals("Synchronising: commit", status());

    select("Second");
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil("refused", () -> !window.banners().banners().isEmpty());
    assertTrue(refusal().orElseThrow().text().startsWith("A synchronisation is running"));
    HeadlessFx.run(() -> session.writer().undo());
    everyOtherWriteIsRefused();
    assertEquals(before, files.read(file));

    letGo();
    assertTrue(awaitEnd(0).isGood());
    assertEquals(before.strip(), repositories.pushed("a.org"));
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil("done", () -> files.read(file).contains("* DONE Second"));
    // The undo that was refused is not lost either: both steps are there.
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> files.read(file).equals(before));
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> files.read(file).equals(TEXT));
  }

  /** Every way of the writer to a file. */
  private void everyOtherWriteIsRefused() {
    var writer = session.writer();
    SelectedEntry entry = entry("Third");
    assertHeld(ask(done -> writer.submit(Change.title(entry, "Other"), done)));
    Capture capture =
        new Capture(
            file,
            Optional.empty(),
            false,
            new CaptureEntry(
                new CaptureEntry.Target.TopLevel(),
                CaptureEntry.Position.LAST,
                NewEntry.titled("Captured")));
    Capture.Rehearsal rehearsal = ask(done -> writer.rehearse(capture, done));
    // It writes nothing, and the sheet of the capture stays usable.
    Capture.Ready ready = rehearsal.ready().orElseThrow();
    assertHeld(ask(done -> writer.write(ready, done)));
    byte[] version = "* Before\n".getBytes(StandardCharsets.UTF_8);
    Fingerprint compared = Fingerprint.of(files.read(file).getBytes(StandardCharsets.UTF_8));
    Document then = OrgParser.parse(SourceText.of("* Before\n"), SyntaxSettings.DEFAULTS);
    for (WriteRequest request :
        List.of(
            VersionRequests.wholeFile(file, version, compared),
            VersionRequests.deletedFile(file.resolveSibling("deleted.org"), version),
            new OperationRequests(Preferences.DEFAULTS, Clock.systemUTC())
                .onFile(new RestoreEntry(then, 0, then), file))) {
      assertHeld(ask(done -> writer.restore(request.file(), request, done)));
    }
    PairOutcome pair =
        ask(done ->
            writer.submitPair(
                file,
                requests -> {
                  var request =
                      requests.onEntry(new SetTitle("Other"), file, ClockChanges.reference(entry));
                  return new Pair(request, request);
                },
                done));
    assertHeld(assertInstanceOf(PairOutcome.NotMade.class, pair).cause());
  }

  /** A pair is undone by a way of its own. */
  @Test
  void aPairIsNotUndoneDuringARunAndCanBeAfterIt() {
    Path other = files.write("b.org", "* TODO Other\n");
    open(GIT);
    SelectedEntry first = entry("First");
    SelectedEntry second = entry("Other");
    PairOutcome pair =
        ask(done ->
            session
                .writer()
                .submitPair(
                    file,
                    requests ->
                        new Pair(
                            requests.onEntry(
                                new SetTitle("One"), file, ClockChanges.reference(first)),
                            requests.onEntry(
                                new SetTitle("Two"), other, ClockChanges.reference(second))),
                    done));
    String written = files.read(file);
    assertTrue(written.contains("One") && files.read(other).contains("Two"), pair.toString());
    holdAt("pre-commit");
    run(CommandId.SYNC);
    awaitHeld();
    HeadlessFx.run(() -> session.writer().undo());
    HeadlessFx.waitUntil("refused", () -> !window.banners().banners().isEmpty());
    assertEquals(written, files.read(file));
    assertTrue(files.read(other).contains("Two"));
    letGo();
    assertTrue(awaitEnd(0).isGood());
    run(CommandId.UNDO);
    HeadlessFx.waitUntil(
        "undone",
        () -> files.read(file).equals(TEXT) && files.read(other).equals("* TODO Other\n"));
  }

  @Test
  void whatThePolicyRefusedIsNotWrittenDuringARunEither() {
    files.policy =
        _ ->
            (_, _) ->
                new WritePolicy.Answer.Refuse(new WritePolicy.Reason("test", "", Optional.empty()));
    open(GIT);
    SelectedEntry entry = entry("Third");
    Outcome refused = ask(done -> session.writer().submit(Change.title(entry, "Other"), done));
    files.edit(file, "First", "Edited");
    holdAt("pre-commit");
    run(CommandId.SYNC);
    awaitHeld();
    HeadlessFx.run(() -> {
      window.banners().banners().getFirst().actions().getFirst().run().run();
    });
    assertInstanceOf(Outcome.Finished.class, refused);
    HeadlessFx.waitUntil(
        "refused",
        () ->
            window.banners().banners().stream()
                .anyMatch(banner -> banner.text().startsWith("A synchronisation is running")));
    assertFalse(files.read(file).contains("Other"));
  }

  // --- The safety states while it runs -----------------------------------------

  private static final String RUNNING =
      "A synchronisation is running, and git may be changing the files. Nothing was written. Try"
          + " again when it has ended.";

  /** For what waits, on the JavaFX Application Thread. */
  private <T extends Node> Optional<T> shown(Class<T> type) {
    return all(scene.getRoot()).filter(type::isInstance).map(type::cast).findFirst();
  }

  private <T extends Node> T awaitNode(Class<T> type) {
    HeadlessFx.waitUntil(type.getSimpleName(), () -> shown(type).isPresent());
    HeadlessFx.awaitLayout(scene);
    return node(type).orElseThrow();
  }

  private Button button(Node sheet, String key) {
    return HeadlessFx.call(() ->
        all(sheet)
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(button -> messages.text(key).equals(button.getText()))
            .findFirst()
            .orElseThrow());
  }

  private static boolean says(Node sheet, String text) {
    return all(sheet)
        .anyMatch(node ->
            node instanceof Label label && label.isVisible() && text.equals(label.getText()));
  }

  /** Has a first change written and git wait, with the writes held. */
  private String changeAndHold() {
    select("First");
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil("written", () -> files.read(file).startsWith("* DONE First"));
    holdAt("pre-commit");
    run(CommandId.SYNC);
    awaitHeld();
    awaitStep(SyncStep.COMMIT);
    return files.read(file);
  }

  /** The comparison reads only; the reason stays in sight until the user asks again. */
  @Test
  void aRestorationDuringARunIsRefusedAndSucceedsAfterIt() {
    open(GIT);
    String before = changeAndHold();
    run(CommandId.SHOW_BACKUPS);
    BackupSheet sheet = awaitNode(BackupSheet.class);
    Button restore = button(sheet, "backups.restore");
    HeadlessFx.waitUntil("compared", () -> !restore.isDisabled());
    assertFalse(HeadlessFx.call(() -> sheet.diff().rows().rows()).isEmpty());

    HeadlessFx.run(restore::fire);
    HeadlessFx.waitUntil("refused", () -> says(sheet, RUNNING));
    assertFalse(button(sheet, "backups.anyway").isVisible());
    assertEquals(before, files.read(file));
    assertEquals(List.of(), HeadlessFx.call(() -> window.banners().banners()));

    letGo();
    assertTrue(awaitEnd(0).isGood());
    assertEquals(before.strip(), repositories.pushed("a.org"));
    assertEquals(before, files.read(file));
    HeadlessFx.waitUntil("compared again", () -> !restore.isDisabled());
    HeadlessFx.run(restore::fire);
    HeadlessFx.waitUntil("restored", () -> files.read(file).equals(TEXT));
    HeadlessFx.waitUntil("closed", () -> shown(BackupSheet.class).isEmpty());
  }

  /** The preferences may ask for a dry run while git works: it writes nothing, and is shown. */
  @Test
  void aDryRunIsShownDuringARun() {
    open(GIT);
    String before = changeAndHold();
    preferences(GIT + "[safety]\ndry_run = true\n");
    session.refresh();
    TestWorkspace.await(
        session, state -> state.phase() instanceof Ready && state.preferences().safety().dryRun());
    awaitRow("Second");
    select("Second");
    run(CommandId.MARK_DONE);
    ChangeSheet sheet = awaitNode(ChangeSheet.class);
    assertTrue(HeadlessFx.call(() -> says(sheet, messages.text("write.dry-run.title"))));
    assertEquals(List.of(), HeadlessFx.call(() -> window.banners().banners()));
    assertTrue(sync().running().isPresent());
    HeadlessFx.type(KeyCode.ESCAPE);

    // A restoration is a dry run then too, and nobody says that git is in the way.
    run(CommandId.SHOW_BACKUPS);
    BackupSheet backups = awaitNode(BackupSheet.class);
    Button restore = button(backups, "backups.restore");
    HeadlessFx.waitUntil("compared", () -> !restore.isDisabled());
    HeadlessFx.run(restore::fire);
    HeadlessFx.waitUntil("told", () -> says(backups, messages.text("write.dry-run.title")));
    assertFalse(HeadlessFx.call(() -> says(backups, RUNNING)));
    assertEquals(before, files.read(file));
    letGo();
    assertTrue(awaitEnd(0).isGood());
    assertEquals(before, files.read(file));
  }

  @Test
  void theChangesOfSeveralEntriesAreRefusedDuringARun() {
    open(GIT);
    String before = changeAndHold();
    HeadlessFx.run(list()::requestFocus);
    HeadlessFx.typeShortcut(KeyCode.A);
    HeadlessFx.waitUntil("all", () -> workbench.selectedEntriesProperty().get().size() == 3);
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil("refused", () -> !window.banners().banners().isEmpty());
    assertEquals(RUNNING, refusal().orElseThrow().text());
    assertEquals(before, files.read(file));
    letGo();
    assertTrue(awaitEnd(0).isGood());
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil(
        "written",
        () ->
            list().listProperty().get().items().stream()
                .filter(EntryRow.class::isInstance)
                .map(EntryRow.class::cast)
                .allMatch(row -> row.entry().keyword().equals(Optional.of("DONE"))));
    // The last change is that of both entries, in one write.
    run(CommandId.SHOW_LAST_CHANGE);
    HeadlessFx.waitUntil(
        "the change",
        () -> shown(ChangeSheet.class).filter(sheet -> !sheet.pages().isEmpty()).isPresent());
  }

  @Test
  void aNoteOutlivesARun() {
    open(GIT);
    String before = changeAndHold();
    select("Second");
    run(CommandId.ADD_NOTE);
    NoteSheet first = awaitNode(NoteSheet.class);
    HeadlessFx.run(() -> first.text().setText("Typed"));
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "again", () -> shown(NoteSheet.class).filter(sheet -> sheet != first).isPresent());
    NoteSheet again = awaitNode(NoteSheet.class);
    assertTrue(HeadlessFx.call(() -> says(again, RUNNING)));
    assertEquals("Typed", HeadlessFx.call(() -> again.text().getText()));
    assertEquals(before, files.read(file));
    letGo();
    assertTrue(awaitEnd(0).isGood());
    HeadlessFx.run(again.text()::requestFocus);
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    HeadlessFx.waitUntil("written", () -> files.read(file).contains("Typed"));
  }

  /**
   * A change is shown in its sheet; what cannot be rehearsed has a banner, each with one reason.
   */
  @Test
  void aDryRunSpeaksWithOneVoice() {
    Path calendar = directory.resolve("calendar.ics");
    open(
        GIT
            + "[ical]\nenabled = true\noutput = "
            + TestWorkspace.quoted(calendar)
            + "\n[safety]\ndry_run = true\n");
    select("First");
    run(CommandId.MARK_DONE);
    awaitNode(ChangeSheet.class);
    assertEquals(List.of(), HeadlessFx.call(() -> window.banners().banners()));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> shown(ChangeSheet.class).isEmpty());

    synchronise();
    assertEquals(List.of("Not synchronised: this is a dry run"), titles());
    run(CommandId.EXPORT_CALENDAR);
    HeadlessFx.waitUntil("both", () -> window.banners().banners().size() == 2);
    assertEquals(
        Set.of("Not synchronised: this is a dry run", "Calendar not exported: this is a dry run"),
        Set.copyOf(titles()));
    assertTrue(node(ChangeSheet.class).isEmpty());
    assertFalse(Files.exists(calendar));
    assertEquals(List.of(), repositories.commands);
    assertEquals(TEXT, files.read(file));
  }

  private List<String> titles() {
    return HeadlessFx.call(() -> window.banners().banners().stream().map(Banner::title).toList());
  }

  /** Git waits for the end of a write that is on its way, and for those that follow it. */
  @Test
  void gitIsNotStartedBeforeTheLastWriteHasEnded() throws InterruptedException {
    CountDownLatch writing = new CountDownLatch(1);
    CountDownLatch mayEnd = new CountDownLatch(1);
    AtomicBoolean ended = new AtomicBoolean();
    AtomicBoolean early = new AtomicBoolean();
    files.policy =
        _ ->
            (_, _) -> {
              writing.countDown();
              try {
                mayEnd.await();
              } catch (InterruptedException e) {
                throw new IllegalStateException(e);
              }
              return new WritePolicy.Answer.Allow();
            };
    ProcessStarter starter = repositories.starter();
    use(builder -> {
      early.compareAndSet(false, !ended.get());
      return starter.start(builder);
    });
    open(GIT);
    SelectedEntry first = entry("First");
    SelectedEntry second = entry("Second");
    HeadlessFx.run(() -> {
      // Two requests of the coordinator, the second one behind the first.
      session.writer().submit(Change.title(first, "One"), _ -> {});
      session.writer().submit(Change.title(second, "Two"), _ -> ended.set(true));
    });
    writing.await();
    run(CommandId.SYNC);
    // Long enough for a git that does not wait.
    Thread.sleep(200);
    assertEquals(List.of(), repositories.commands);
    ended.set(true);
    mayEnd.countDown();
    assertTrue(awaitEnd(0).isGood());
    assertFalse(early.get());
    assertTrue(repositories.pushed("a.org").contains("One"));
    assertTrue(repositories.pushed("a.org").contains("Two"));
  }

  /** Between two files of a command nothing is being written, and git still waits. */
  @Test
  void gitIsNotStartedInTheMiddleOfACommand() throws InterruptedException {
    Path other = files.write("b.org", "* TODO Other\n");
    CountDownLatch writing = new CountDownLatch(1);
    CountDownLatch mayEnd = new CountDownLatch(1);
    files.policy =
        _ ->
            (path, _) -> {
              // Each file is asked for beforehand, then when it is written: the last one waits.
              if (path.endsWith("b.org") && !files.read(file).contains("First")) {
                writing.countDown();
                try {
                  mayEnd.await(1, TimeUnit.MINUTES);
                } catch (InterruptedException e) {
                  throw new IllegalStateException(e);
                }
              }
              return new WritePolicy.Answer.Allow();
            };
    open(GIT);
    List<Part> parts = StructureChanges.delete(List.of(entry("First"), entry("Other")));
    AtomicReference<PartsOutcome> outcome = new AtomicReference<>();
    HeadlessFx.run(() -> session.writer().submitParts(parts, false, outcome::set));
    assertTrue(writing.await(1, TimeUnit.MINUTES));
    run(CommandId.SYNC);
    // Long enough for a git that does not wait.
    Thread.sleep(200);
    assertEquals(List.of(), repositories.commands);
    mayEnd.countDown();
    assertTrue(awaitEnd(0).isGood());
    assertInstanceOf(PartsOutcome.Made.class, outcome.get());
    assertEquals("", files.read(other));
    assertFalse(repositories.pushed("a.org").contains("First"));

    // Another one is refused as a whole while git works.
    String before = files.read(file);
    holdAt("pre-commit");
    SelectedEntry second = entry("Second");
    files.edit(file, "Third", "Edited");
    run(CommandId.SYNC);
    awaitHeld();
    PartsOutcome refused =
        ask(done ->
            session.writer().submitParts(StructureChanges.delete(List.of(second)), false, done));
    assertHeld(assertInstanceOf(PartsOutcome.NotMade.class, refused).causes().getFirst());
    HeadlessFx.run(() -> session.writer().undo());
    HeadlessFx.waitUntil("refused", () -> !window.banners().banners().isEmpty());
    assertEquals(before.replace("Third", "Edited"), files.read(file));
  }

  /**
   * An export of the calendar and an Org write overtake each other: the coordinator gives its jobs
   * to the executor one by one. Here the earlier write ends when the test says so.
   */
  @Test
  void gitWaitsForAnEarlierWriteThatALaterOneHasOvertaken() throws InterruptedException {
    open(GIT);
    CompletableFuture<Void> earlier = new CompletableFuture<>();
    session.writer().besides(() -> earlier, () -> fail("held"));
    SelectedEntry entry = entry("First");
    Outcome later = ask(done -> session.writer().submit(Change.title(entry, "Later"), done));
    assertInstanceOf(Outcome.Finished.class, later);
    assertTrue(files.read(file).contains("Later"));

    run(CommandId.SYNC);
    awaitStep(SyncStep.STATUS);
    // Long enough for a git that does not wait.
    Thread.sleep(300);
    assertEquals(List.of(), repositories.commands);
    earlier.complete(null);
    assertTrue(awaitEnd(0).isGood());
    assertTrue(repositories.pushed("a.org").contains("Later"));
  }

  /** What the user would change is not yet what the files have. */
  @Test
  void aWriteIsRefusedUntilWhatGitHasLeftIsShown() {
    AtomicBoolean closed = new AtomicBoolean();
    List<Runnable> waiting = new CopyOnWriteArrayList<>();
    Executor loader = files.loader;
    files.loader =
        work -> {
          if (closed.get()) {
            waiting.add(work);
          } else {
            loader.execute(work);
          }
        };
    ProcessStarter starter = repositories.starter();
    use(builder -> {
      // From here on, only the reading after git needs the loader.
      closed.compareAndSet(false, builder.command().contains("fetch"));
      return starter.start(builder);
    });
    open(GIT);
    repositories.pushFromThere("a.org", "* TODO New one\n" + TEXT);
    files.write("b.org", "* TODO Local\n");
    SelectedEntry entry = entry("Second");
    run(CommandId.SYNC);
    HeadlessFx.waitUntil("reading", () -> !waiting.isEmpty());
    // Git has ended: this is its last step.
    assertEquals("* TODO Local", repositories.pushed("b.org"));
    String pulled = files.read(file);
    assertTrue(pulled.contains("New one"));

    assertHeld(ask(done -> session.writer().submit(Change.title(entry, "Other"), done)));
    assertEquals(pulled, files.read(file));
    assertEquals(List.of(), sync().records());

    closed.set(false);
    waiting.forEach(loader::execute);
    assertTrue(awaitEnd(0).isGood());
    awaitRow("New one");
    SelectedEntry now = entry("Second");
    Outcome after = ask(done -> session.writer().submit(Change.title(now, "Other"), done));
    assertInstanceOf(Outcome.Finished.class, after);
    assertEquals(pulled.replace("Second", "Other"), files.read(file));
  }

  /** The second is asked for before the command is disabled, as by two quick clicks. */
  @Test
  void askingTwiceSynchronisesOnce() {
    open(GIT);
    files.edit(file, "First", "Edited");
    holdAt("pre-commit");
    HeadlessFx.waitUntil("enabled", () -> !command(CommandId.SYNC).disabled().get());
    HeadlessFx.run(() -> {
      command(CommandId.SYNC).run();
      command(CommandId.SYNC).run();
    });
    awaitHeld();
    awaitStep(SyncStep.COMMIT);
    // What the user sees: the one that runs, and why there is no other.
    assertEquals("Synchronising: commit", status());
    assertEquals(
        Optional.of("No folder is open, or a synchronisation is running"),
        HeadlessFx.call(() -> command(CommandId.SYNC).disabledReason()));
    session.synchronise();
    SelectedEntry entry = entry("Second");
    assertHeld(ask(done -> session.writer().submit(Change.title(entry, "Other"), done)));
    assertEquals(List.of(), sync().records());

    letGo();
    assertTrue(awaitEnd(0).isGood());
    session.refresh();
    awaitRow("Edited");
    assertEquals(1, sync().records().size());
    assertEquals(Optional.empty(), sync().running());
    assertEquals(
        1, repositories.commands.stream().filter(command -> command.contains("push")).count());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aRunnerThatFailsLeavesWritesPossible(boolean error) {
    use(_ -> {
      if (error) {
        throw new StackOverflowError();
      }
      throw new IllegalStateException();
    });
    open(GIT);
    assertEquals(new SyncRecord.NotStarted(SyncRecord.Reason.DEFECT), synchronise().end());
    assertTrue(status().startsWith("Not synchronised: orgami has made an error"));
    SelectedEntry entry = entry("First");
    Outcome after = ask(done -> session.writer().submit(Change.title(entry, "Other"), done));
    assertInstanceOf(Outcome.Finished.class, after);
    assertTrue(files.read(file).contains("Other"));
    assertFalse(HeadlessFx.call(() -> command(CommandId.SYNC).disabled().get()));
  }

  @Test
  void closingTheApplicationDoesNotWaitForAGitThatHangs() {
    open(GIT);
    files.edit(file, "First", "Edited");
    holdAt("pre-commit");
    run(CommandId.SYNC);
    awaitHeld();
    long start = System.nanoTime();
    files.close();
    assertTrue(Duration.ofNanos(System.nanoTime() - start).toSeconds() < 30);
    assertFalse(Files.exists(directory.resolve("files/.git/index.lock")));
  }

  // --- Failures ----------------------------------------------------------------

  @Test
  void aMissingGitIsNamedWithTheSearchPath() {
    use(_ -> {
      throw new IOException("no such program");
    });
    open(GIT);
    assertFailed(SyncStep.STATUS, SyncFailure.GIT_NOT_FOUND, synchronise());
    assertTrue(refusal().orElseThrow().text().contains("started from the desktop"));
  }

  @Test
  void aRemoteThatAsksForAPasswordFailsAtOnce() throws IOException {
    open(GIT);
    try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
      Thread.ofPlatform().daemon().start(() -> askForPassword(server));
      repositories.git(
          files.root(),
          "remote",
          "set-url",
          "origin",
          "http://127.0.0.1:" + server.getLocalPort() + "/x");
      long start = System.nanoTime();
      assertFailed(SyncStep.FETCH, SyncFailure.AUTHENTICATION, synchronise());
      // Not the limit of a step.
      assertTrue(Duration.ofNanos(System.nanoTime() - start).toSeconds() < 40);
    }
    assertTrue(refusal().orElseThrow().text().startsWith("orgami shows the questions of ssh"));
  }

  private static void askForPassword(ServerSocket server) {
    while (true) {
      try (Socket socket = server.accept()) {
        if (socket.getInputStream().read(new byte[8192]) > 0) {
          socket
              .getOutputStream()
              .write(
                  ("HTTP/1.1 401 Unauthorized\r\nWWW-Authenticate: Basic realm=\"x\"\r\n"
                          + "Content-Length: 0\r\nConnection: close\r\n\r\n")
                      .getBytes(StandardCharsets.US_ASCII));
        }
      } catch (IOException e) {
        return;
      }
    }
  }

  /** Git hides most credentials itself; this one does not. */
  @Test
  void noCredentialOfAnAddressIsShown() {
    ProcessStarter starter = repositories.starter();
    use(builder -> {
      if (builder.command().contains("fetch")) {
        // By the shell that git brings along: Windows has none of its own.
        builder.command(
            "git",
            "-c",
            "alias.refused=!printf 'fatal: unable to access "
                + "\\047https://me:hunter2@example.invalid/x\\047: refused\\n' >&2; exit 128",
            "refused");
      }
      return starter.start(builder);
    });
    open(GIT);
    assertFailed(SyncStep.FETCH, SyncFailure.REMOTE_UNREACHABLE, synchronise());
    String log = log();
    assertTrue(log.contains("example.invalid/x"), log);
    assertFalse(log.contains("hunter2") || log.contains("me:"), log);
  }

  /** The next run takes the explanation of the last failure away. */
  @Test
  void aFailureIsForgottenWithTheNextRun() {
    open(GIT);
    repositories.git(files.root(), "remote", "rename", "origin", "elsewhere");
    repositories.git(files.root(), "branch", "--unset-upstream");
    assertFailed(SyncStep.STATUS, SyncFailure.NO_UPSTREAM, synchronise());
    assertTrue(refusal().isPresent());
    repositories.git(files.root(), "branch", "--set-upstream-to=elsewhere/main");
    assertTrue(synchronise().isGood());
    assertEquals(Optional.empty(), refusal());
    assertEquals(2, sync().records().size());
  }

  // --- For whoever looks at it --------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    messages = Messages.load(language);
    String name = "sync-" + language.name().toLowerCase(Locale.ROOT) + "-";
    open(GIT);
    Snapshots.save(name + "never", scene.lookup(".status-bar"));
    files.edit(file, "First", "Edited");
    holdAt("pre-commit");
    run(CommandId.SYNC);
    awaitHeld();
    awaitStep(SyncStep.COMMIT);
    Snapshots.save(name + "running", scene.lookup(".status-bar"));
    letGo();
    assertTrue(awaitEnd(0).isGood());
    Snapshots.save(name + "done", scene.lookup(".status-bar"));

    repositories.git(repositories.there, "pull", "--quiet");
    repositories.pushFromThere("a.org", TEXT.replace("First", "Theirs"));
    files.edit(file, "Edited", "Ours");
    repositories.git(files.root(), "commit", "--quiet", "-a", "-m", "by hand");
    assertFalse(synchronise().isGood());
    Snapshots.save(name + "failed", scene);
    log();
    Snapshots.save(name + "log", scene);
    SyncLogSheet sheet = node(SyncLogSheet.class).orElseThrow();
    HeadlessFx.run(((Button) sheet.lookup(".primary-button"))::fire);
    assertTrue(node(SyncLogSheet.class).isEmpty());
  }

  // --- What the preferences leave out ------------------------------------------

  @Test
  void whatIsNotPushedStaysHereAndTheWindowSaysNoMore() {
    open(
        GIT.replace("from the test", "{count} of {host}, {yyyy}-{MM}-{dd}")
            + "pull = false\npush = false\n");
    String before = repositories.git(repositories.remote, "rev-parse", "main");
    files.edit(file, "TODO First", "DONE First");

    SyncRecord record = synchronise();

    assertTrue(record.isGood());
    assertEquals(before, repositories.git(repositories.remote, "rev-parse", "main"));
    assertTrue(
        repositories
            .git(repositories.here, "log", "-1", "--format=%s")
            .matches("1 of herons, \\d{4}-\\d\\d-\\d\\d"));
    assertTrue(status().startsWith(messages.text("sync.outcome.in-part")), this::status);

    assertTrue(synchronise().isGood());
    assertTrue(status().startsWith(messages.text("sync.outcome.no-change")), this::status);
  }
}
