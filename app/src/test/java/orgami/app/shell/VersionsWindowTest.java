package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.command.CommandId;
import orgami.app.controls.SyncIndicator;
import orgami.app.history.ConflictSheet;
import orgami.app.history.ExchangeNews;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.session.Standing;
import orgami.app.session.SyncRecord;
import orgami.app.session.SyncState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.SyncLogSheet;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.sync.ConflictedFile;
import orgami.engine.sync.FileResolution;
import orgami.engine.sync.GitSync;
import orgami.engine.sync.NeedsChoice;
import orgami.engine.sync.StepResult;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;

/** What the window says of the versions that are made and exchanged by themselves. */
@ExtendWith(HeadlessFx.class)
class VersionsWindowTest {
  private static final String TEXT = "* Walk\nTake the long way.\n* Read\nA page.\n* Rest\nNow.\n";

  @TempDir private Path directory;
  private final SettableClock clock = new SettableClock("2026-12-02T09:30", ZoneOffset.UTC);
  private TestWorkspace files;
  private TestRepositories repositories;
  private NoteWindow at;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = clock;
    repositories = new TestRepositories(directory, files.root(), TEXT);
    files.git =
        new GitSync(
            repositories.starter(),
            new GitSync.Limits(Duration.ofSeconds(50), Duration.ofSeconds(50)));
    files.history =
        where -> new GitProcess(repositories.starter(), where, GitEnvironment.inherited());
  }

  @AfterEach
  void close() {
    if (at != null) {
      at.close();
    }
    files.close();
  }

  // --- Support ----------------------------------------------------------------

  private void open(Messages.Language language, String more) {
    at =
        new NoteWindow(
            files,
            TEXT.getBytes(StandardCharsets.UTF_8),
            "[git]\nenabled = true\nrepository = "
                + TestWorkspace.quoted(files.root())
                + "\n"
                + more,
            language);
  }

  private void openQuiet(Messages.Language language) {
    open(language, "");
    await(Standing.Kind.UP_TO_DATE);
  }

  private SyncState await(Standing.Kind kind) {
    HeadlessFx.waitUntil(
        kind.toString(),
        () -> {
          SyncState state = at.session.syncProperty().get();
          return state.running().isEmpty() && state.standing().kind() == kind;
        });
    HeadlessFx.awaitLayout(at.scene);
    return HeadlessFx.call(() -> at.session.syncProperty().get());
  }

  private void pass(int minutes) {
    clock.set(clock.instant().plus(Duration.ofMinutes(minutes)));
    at.session.refresh();
  }

  private SyncIndicator indicator() {
    return NoteWindow.fx(() ->
        NoteWindow.all(at.scene.getRoot())
            .filter(SyncIndicator.class::isInstance)
            .map(SyncIndicator.class::cast)
            .findFirst()
            .orElseThrow());
  }

  private String status() {
    return NoteWindow.fx(() -> indicator().text());
  }

  private Hyperlink link() {
    return NoteWindow.fx(() ->
        NoteWindow.all(indicator())
            .filter(Hyperlink.class::isInstance)
            .map(Hyperlink.class::cast)
            .findFirst()
            .orElseThrow());
  }

  private String whole() {
    return NoteWindow.fx(() -> link().getAccessibleText());
  }

  private String log() {
    return NoteWindow.fx(() ->
        NoteWindow.all(at.scene.getRoot())
            .filter(SyncLogSheet.class::isInstance)
            .flatMap(NoteWindow::all)
            .filter(Label.class::isInstance)
            .map(label -> ((Label) label).getText())
            .collect(Collectors.joining("\n")));
  }

  private long attempts(String command) {
    return repositories.commands.stream().filter(words -> words.contains(command)).count();
  }

  /** Lets time pass until one more attempt has ended. */
  private void attemptAgain(String command, Standing.Kind end) {
    long before = attempts(command);
    pass(24 * 60);
    HeadlessFx.waitUntil(
        "attempt",
        () -> {
          // A look that still runs hides the first one.
          at.session.refresh();
          return attempts(command) > before;
        });
    await(end);
  }

  /** Not by looking at the file: git takes it away before it writes the new one. */
  private void awaitMerge(String text) {
    HeadlessFx.waitUntil(
        "merged",
        () ->
            at.session.syncProperty().get().records().stream()
                .map(SyncRecord::end)
                .anyMatch(end ->
                    end instanceof SyncRecord.Ran(SyncResult result)
                        && result.steps().stream()
                            .filter(StepResult.Done.class::isInstance)
                            .anyMatch(step -> step.step() == SyncStep.MERGE)));
    await(Standing.Kind.UP_TO_DATE);
    at.assertFile(text);
  }

  private void writeB() {
    files.refresh(at.session, files.write("b.org", "* B\n"));
  }

  private NeedsChoice meetConflict(Messages.Language language) {
    openQuiet(language);
    repositories.pushFromThere("a.org", TEXT.replace("long", "steep"));
    files.edit(at.file, "long", "short");
    files.refresh(at.session, at.file);
    pass(15);
    await(Standing.Kind.NEEDS_CHOICE);
    return NoteWindow.fx(() -> at.session.conflictProperty().get()).orElseThrow();
  }

  private List<String> titles() {
    return at.banners().stream().map(Banner::title).toList();
  }

  // --- What another machine brought ---------------------------------------------------

  @Test
  void whatAnExchangeBroughtIsToldOnceMarkedAndListed() {
    openQuiet(Messages.Language.ENGLISH);
    // Both sides go on: there is a merge, and this machine has a note of its own in it.
    writeB();
    repositories.pushFromThere("c.org", "* C\n");
    repositories.pushFromThere("d.org", "* D\n");
    pass(15);
    HeadlessFx.waitUntil("news", () -> !at.banners().isEmpty());
    await(Standing.Kind.UP_TO_DATE);
    assertEquals(
        "2",
        String.valueOf(
            repositories.git(files.root(), "log", "-1", "--format=%P").split(" ").length));
    assertEquals(List.of(at.messages.count("changes.received", 2)), titles());
    Path c = files.root().resolve("c.org");
    Path d = files.root().resolve("d.org");
    ExchangeNews news = NoteWindow.fx(() -> at.workbench.changes().news());
    assertEquals(Set.of(c, d), NoteWindow.fx(() -> news.unopenedProperty().get()));

    Banner.Action show = at.banners().getFirst().actions().getFirst();
    HeadlessFx.run(show.run());
    HeadlessFx.waitUntil("page", () -> at.workbench.changes().page().isReady());
    assertTrue(NoteWindow.fx(() -> at.workbench.changes().page().isSinceExchange()));
    assertEquals(List.of(c, d), NoteWindow.fx(() -> at.workbench.changes().page().files()));
    assertEquals(List.of(), at.banners());

    // Exchanges that bring nothing say nothing, whoever asks for them.
    var last = NoteWindow.fx(news::last);
    attemptAgain("fetch", Standing.Kind.UP_TO_DATE);
    at.run(CommandId.SYNC);
    HeadlessFx.waitUntil(
        "asked",
        () ->
            at.session.syncProperty().get().records().stream()
                .anyMatch(record -> record.kind() == SyncRecord.Kind.ASKED));
    await(Standing.Kind.UP_TO_DATE);
    assertEquals(List.of(), at.banners());
    assertEquals(last, NoteWindow.fx(news::last));
  }

  // --- The states -----------------------------------------------------------------

  @Test
  void whatRunsByItselfIsInTheStatusBarAndInOneLineOfTheLog() {
    openQuiet(Messages.Language.ENGLISH);
    assertEquals("Up to date", status());
    writeB();
    pass(5);
    HeadlessFx.waitUntil("sent", () -> attempts("push") == 1);
    await(Standing.Kind.UP_TO_DATE);
    assertEquals(
        "Up to date. The last version is the same here and on the remote. Last exchange: 9:35.",
        whole());
    assertEquals(List.of(), at.banners());

    HeadlessFx.run(() -> link().fire());
    HeadlessFx.awaitLayout(at.scene);
    String log = log();
    String line =
        log.lines()
            .filter(one -> one.contains("push"))
            .findFirst()
            .orElseThrow(() -> new AssertionError(log));
    assertTrue(line.startsWith("9:35 · by itself · "), line);
    assertTrue(line.contains("commit"), line);
    assertFalse(log.contains("b.org"), log);
    Snapshots.save("versions-log", at.scene);
  }

  @Test
  void runsThatHadNothingToDoHaveOneLineTogetherAtTheHeadOfTheLog() {
    openQuiet(Messages.Language.ENGLISH);
    writeB();
    pass(5);
    HeadlessFx.waitUntil("sent", () -> attempts("push") == 1);
    await(Standing.Kind.UP_TO_DATE);
    for (int i = 1; i <= 10; i++) {
      long before = attempts("fetch");
      pass(15);
      HeadlessFx.waitUntil("fetch", () -> attempts("fetch") > before);
      await(Standing.Kind.UP_TO_DATE);
    }
    HeadlessFx.run(() -> link().fire());
    HeadlessFx.awaitLayout(at.scene);
    String log = log();
    assertEquals(1, log.lines().filter(line -> line.contains("by itself")).count(), log);
    assertEquals(
        1, log.lines().filter(line -> line.equals("Last look: 12:05, nothing new")).count(), log);
    assertTrue(log.indexOf("Last look") < log.indexOf("by itself"), log);
    Snapshots.save("versions-log-idle", at.scene);
  }

  @Test
  void withoutARemoteTheWindowSaysSo() {
    repositories.git(files.root(), "remote", "remove", "origin");
    open(Messages.Language.ENGLISH, "");
    await(Standing.Kind.HERE_ONLY);
    assertEquals("On this computer only", status());
    assertTrue(whole().contains("nothing is exchanged"), whole());
    assertEquals(List.of(), at.banners());
    at.run(CommandId.SYNC);
    HeadlessFx.waitUntil(
        "asked",
        () ->
            at.session.syncProperty().get().records().stream()
                .anyMatch(record -> record.kind() == SyncRecord.Kind.ASKED_WITHOUT_REMOTE));
    HeadlessFx.awaitLayout(at.scene);
    assertEquals(List.of(), at.banners());
  }

  @Test
  void withOnlyTheCommitsWhatIsToSendIsCounted() {
    open(Messages.Language.ENGLISH, "sync = \"manual\"\n");
    await(Standing.Kind.UP_TO_DATE);
    writeB();
    pass(5);
    await(Standing.Kind.TO_SEND);
    assertEquals("1 version to send", status());
  }

  /** Without receiving, what another git has fetched here waits, and is counted. */
  @ParameterizedTest
  @CsvSource({"1, 1 version to receive", "2, 2 versions to receive"})
  void withoutReceivingWhatIsToReceiveIsCounted(int count, String said) {
    open(Messages.Language.ENGLISH, "pull = false\npush = false\n");
    await(Standing.Kind.UP_TO_DATE);
    for (int i = 1; i <= count; i++) {
      repositories.pushFromThere("c.org", "* C\n".repeat(i));
    }
    repositories.git(repositories.here, "fetch", "--quiet");
    writeB();
    pass(5);
    await(Standing.Kind.TO_RECEIVE);
    assertEquals(said, status());
    assertTrue(whole().contains("The remote has versions that are not here yet."), whole());
    assertEquals(List.of(), at.banners());
  }

  @Test
  void underADryRunTheStatusBarSaysWhyNothingRuns() {
    open(Messages.Language.ENGLISH, "[safety]\ndry_run = true\n");
    await(Standing.Kind.REFUSED);
    assertEquals("Not synchronised: this is a dry run", status());
    assertTrue(whole().contains("No version is made and nothing is exchanged."), whole());
    assertEquals(List.of(), at.banners());
    assertEquals(List.of(), repositories.commands);
  }

  // --- Notices ----------------------------------------------------------------------

  @Test
  void aNetworkThatIsAwayIsNeverANotice() throws IOException {
    openQuiet(Messages.Language.ENGLISH);
    Path away = directory.resolve("away.git");
    Files.move(repositories.remote, away);
    for (int i = 0; i < 10; i++) {
      attemptAgain("fetch", Standing.Kind.NO_NETWORK);
      assertEquals(List.of(), at.banners());
    }
    assertTrue(status().startsWith("No network · last exchange: "), status());
    assertTrue(status().endsWith("9:30"), status());
    Files.move(away, repositories.remote);
    attemptAgain("fetch", Standing.Kind.UP_TO_DATE);
  }

  /** The run that mends it has nothing to do, and is no line of the log. */
  @Test
  void whatWasAskedInVainIsForgottenOnceTheRemoteAnswers() throws IOException {
    openQuiet(Messages.Language.ENGLISH);
    Path away = directory.resolve("away.git");
    Files.move(repositories.remote, away);
    at.run(CommandId.SYNC);
    HeadlessFx.waitUntil("told", () -> !at.banners().isEmpty());
    await(Standing.Kind.NO_NETWORK);
    Files.move(away, repositories.remote);
    attemptAgain("fetch", Standing.Kind.UP_TO_DATE);
    assertEquals(List.of(), at.banners());
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void aPushThatIsRefusedIsToldOnceOverTenAttempts() throws IOException {
    openQuiet(Messages.Language.ENGLISH);
    Path hook = repositories.remote.resolve("hooks/pre-receive");
    Files.createDirectories(hook.getParent());
    Files.writeString(hook, "#!/bin/sh\nexit 1\n");
    assertTrue(hook.toFile().setExecutable(true));
    writeB();
    attemptAgain("push", Standing.Kind.TO_SEND);
    List<Banner> told = at.banners();
    assertEquals(1, told.size());
    assertTrue(told.getFirst().title().startsWith("Versions are not sent: "));
    assertTrue(told.getFirst().text().startsWith("1 version waits here."));
    assertTrue(whole().contains("Versions are not sent: "), whole());
    Snapshots.save("versions-refused", at.scene);

    // Once the user has closed it, it does not come back with each attempt.
    HeadlessFx.run(() -> at.window.banners().clear(Banner.Subject.Kind.SYNC));
    for (int i = 0; i < 10; i++) {
      attemptAgain("push", Standing.Kind.TO_SEND);
      assertEquals(List.of(), at.banners());
    }
    Files.delete(hook);
    attemptAgain("push", Standing.Kind.UP_TO_DATE);
  }

  @Test
  void gitThatIsNotReadyIsToldOnceAndOpensTheCheck() {
    openQuiet(Messages.Language.ENGLISH);
    repositories.git(files.root(), "checkout", "--quiet", "--detach");
    pass(24 * 60);
    await(Standing.Kind.NOT_READY);
    assertEquals("Git is not ready", status());
    assertEquals(1, at.banners().size());
    assertTrue(at.banners().getFirst().title().startsWith("Git is not ready: "));
    HeadlessFx.run(() -> at.window.banners().clear(Banner.Subject.Kind.SYNC));
    for (int i = 0; i < 3; i++) {
      attemptAgain("status", Standing.Kind.NOT_READY);
      assertEquals(List.of(), at.banners());
    }
    HeadlessFx.run(() -> link().fire());
    HeadlessFx.waitUntil("check", () -> at.session.connectionProperty().get().report().isPresent());
  }

  @Test
  void aNeededChoiceIsToldOnceAndGoesWithTheConflict() {
    NeedsChoice choice = meetConflict(Messages.Language.ENGLISH);
    assertEquals("Needs your choice", status());
    List<Banner> told = at.banners();
    assertEquals(1, told.size());
    assertEquals("Both sides changed the same notes", told.getFirst().title());
    assertTrue(at.isEnabled(CommandId.RESOLVE_CONFLICT));
    Snapshots.save("versions-choice", at.scene);

    HeadlessFx.run(() -> at.window.banners().clear(Banner.Subject.Kind.SYNC));
    writeB();
    pass(5);
    HeadlessFx.waitUntil("commit", () -> attempts("commit") >= 2);
    await(Standing.Kind.NEEDS_CHOICE);
    assertEquals(List.of(), at.banners());

    HeadlessFx.run(() -> link().fire());
    HeadlessFx.awaitLayout(at.scene);
    assertTrue(
        NoteWindow.fx(
            () -> NoteWindow.all(at.scene.getRoot()).anyMatch(ConflictSheet.class::isInstance)));
    NeedsChoice now = NoteWindow.fx(() -> at.session.conflictProperty().get()).orElse(choice);
    Map<String, FileResolution> theirs =
        now.files().stream()
            .collect(Collectors.toMap(ConflictedFile::path, _ -> new FileResolution.TakeTheirs()));
    HeadlessFx.run(() -> at.session.resolveConflict(now.sides(), theirs, _ -> {}));
    await(Standing.Kind.UP_TO_DATE);
    // What was chosen is what the other machine wrote.
    HeadlessFx.waitUntil("news", () -> !at.banners().isEmpty());
    assertEquals(List.of(at.messages.count("changes.received", 1)), titles());
    assertEquals(Optional.empty(), NoteWindow.fx(() -> at.session.conflictProperty().get()));
    assertFalse(at.isEnabled(CommandId.RESOLVE_CONFLICT));
  }

  @Test
  void theFrenchWindowSaysTheSame() {
    meetConflict(Messages.Language.FRENCH);
    assertEquals("Un choix vous attend", status());
    assertEquals("Les deux côtés ont modifié les mêmes notes", at.banners().getFirst().title());
    Snapshots.save("versions-choice-fr", at.scene);
  }

  // --- A text that is not saved ---------------------------------------------------------

  /** As when the user pulls by hand: the question of the note editor, and no write. */
  @Test
  void aMergeThatChangedTheTextBeingWrittenAsks() {
    openQuiet(Messages.Language.ENGLISH);
    at.edit("Walk");
    at.replace("long", "short");
    String merged = TEXT.replace("Take", "Always take");
    repositories.pushFromThere("a.org", merged);
    pass(15);
    awaitMerge(merged);
    at.run(CommandId.SAVE);
    at.awaitSaid("note-editor.conflict.title");
    at.assertFile(merged);
    assertEquals(0, at.saves());
    assertTrue(at.text().contains("short"));
  }

  @Test
  void aMergeOfTheRestOfTheFileLeavesTheTextToBeSaved() {
    openQuiet(Messages.Language.ENGLISH);
    at.edit("Walk");
    at.replace("long", "short");
    String merged = TEXT.replace("A page", "Two pages");
    repositories.pushFromThere("a.org", merged);
    pass(15);
    awaitMerge(merged);
    at.run(CommandId.SAVE);
    at.awaitSaved();
    at.assertFile(merged.replace("long", "short"));
  }
}
