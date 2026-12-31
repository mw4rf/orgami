package orgami.app.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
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
import orgami.app.history.TimelineSource;
import orgami.app.history.VersionSource;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.Change;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.git.ProcessStarter;
import orgami.engine.history.Timeline;
import orgami.engine.index.WrittenPath;
import orgami.engine.preferences.HistoryPreferences;
import orgami.engine.sync.ConflictedFile;
import orgami.engine.sync.FileResolution;
import orgami.engine.sync.GitSync;
import orgami.engine.sync.NeedsChoice;
import orgami.engine.sync.StepResult;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;
import orgami.engine.sync.VersionName;
import orgami.engine.sync.VersionRhythm.Result;
import orgami.store.Log;

/**
 * Versions that are made and exchanged by themselves: the real git on temporary repositories, and a
 * clock that the test sets.
 */
@ExtendWith(HeadlessFx.class)
class VersionsTest {
  private static final String TEXT = "* TODO First\n* TODO Second\n* TODO Third\n";
  private static final String AUTO = "";
  private static final String MANUAL = "commit = \"manual\"\nsync = \"manual\"\n";

  @TempDir private Path directory;
  private final SettableClock clock = new SettableClock("2026-12-02T09:30", ZoneOffset.UTC);
  private TestWorkspace files;
  private TestRepositories repositories;
  private Session session;
  private Path file;

  /** Those of git that run now, and the most that ever did. */
  private final AtomicInteger together = new AtomicInteger();

  private final AtomicInteger most = new AtomicInteger();

  /**
   * The processes of git that were started. Whether one still runs is asked of the process itself:
   * the count above goes down a moment after the end, when the next one may have begun.
   */
  private final Set<Process> started = ConcurrentHashMap.newKeySet();

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = clock;
    repositories = new TestRepositories(directory, files.root(), TEXT);
    file = files.root().resolve("a.org");
    use(repositories.starter());
  }

  @AfterEach
  void close() {
    letGo();
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void use(ProcessStarter starter) {
    files.git =
        new GitSync(
            builder -> {
              together.incrementAndGet();
              started.removeIf(earlier -> !earlier.isAlive());
              most.accumulateAndGet(started.size() + 1, Math::max);
              Process process;
              try {
                process = starter.start(builder);
              } catch (IOException | RuntimeException e) {
                together.decrementAndGet();
                throw e;
              }
              started.add(process);
              process.onExit().thenRun(together::decrementAndGet);
              return process;
            },
            new GitSync.Limits(Duration.ofSeconds(50), Duration.ofSeconds(50)));
  }

  private static String preferences(Path root, String git) {
    return "[git]\nenabled = true\nrepository = "
        + TestWorkspace.quoted(root)
        + "\n"
        + git
        + "[workspace]\nroots = ["
        + TestWorkspace.quoted(root)
        + "]\n";
  }

  private void open(String git) {
    files.preferences(preferences(files.root(), git));
    session = files.open();
  }

  /** Opens it and waits for what is done at the start. */
  private void openQuiet(String git) {
    open(git);
    await("first look", state -> state.standing().kind() == Standing.Kind.UP_TO_DATE);
    HeadlessFx.waitUntil("nothing runs", () -> together.get() == 0);
  }

  private SyncState sync() {
    return HeadlessFx.call(() -> session.syncProperty().get());
  }

  private SyncState await(String what, Predicate<SyncState> condition) {
    HeadlessFx.waitUntil(
        what,
        () ->
            session.syncProperty().get().running().isEmpty()
                && condition.test(session.syncProperty().get()));
    return sync();
  }

  private SyncState awaitKind(Standing.Kind kind) {
    return await(kind.toString(), state -> state.standing().kind() == kind);
  }

  private void pass(int minutes) {
    clock.set(clock.instant().plus(Duration.ofMinutes(minutes)));
    session.refresh();
  }

  /** Lets all that was posted so far be done, and what it starts begin. */
  private void settle() {
    AtomicBoolean done = new AtomicBoolean();
    session.rehearseAgain(_ -> done.set(true));
    HeadlessFx.waitUntil("settled", done::get);
  }

  private void write(String name, String text) {
    files.refresh(session, files.write(name, text));
  }

  private SelectedEntry entry(String title) {
    AtomicReference<SelectedEntry> found = new AtomicReference<>();
    HeadlessFx.waitUntil(
        "entry",
        () -> {
          session.stateProperty().get().content().listedFiles().stream()
              .flatMap(outline -> outline.entries().stream())
              .filter(entry -> entry.title().equals(title))
              .findFirst()
              .ifPresent(entry -> found.set(new SelectedEntry(entry)));
          return found.get() != null;
        });
    return found.get();
  }

  private static <T> T ask(Consumer<Consumer<T>> question) {
    AtomicReference<T> answer = new AtomicReference<>();
    HeadlessFx.run(() -> question.accept(answer::set));
    HeadlessFx.waitUntil("answer", () -> answer.get() != null);
    return answer.get();
  }

  private Outcome submit(Change change) {
    return ask(done -> session.writer().submit(change, done));
  }

  private static void assertHeld(Outcome outcome) {
    assertEquals(
        Outcome.Obstacle.SYNCHRONISING,
        assertInstanceOf(Outcome.Blocked.class, outcome).obstacle());
  }

  private long commits(Path repository) {
    return Long.parseLong(repositories.git(repository, "rev-list", "--count", "main"));
  }

  private String head(Path repository) {
    return repositories.git(repository, "rev-parse", "main");
  }

  private void holdAt(String hook) {
    repositories.hook(
        hook,
        "touch '"
            + WrittenPath.of(directory.resolve("held"))
            + "'\ni=0\nwhile [ ! -e '"
            + WrittenPath.of(directory.resolve("go"))
            + "' ] && [ $i -lt 900 ]; do sleep 0.05; i=$((i+1)); done");
  }

  private void awaitHeld() {
    HeadlessFx.waitUntil("git waits", () -> Files.exists(directory.resolve("held")));
  }

  private void letGo() {
    files.write(directory.resolve("go"), new byte[0]);
  }

  private void takeRemoteAway() throws IOException {
    Files.move(repositories.remote, directory.resolve("away.git"));
  }

  private void bringRemoteBack() throws IOException {
    Files.move(directory.resolve("away.git"), repositories.remote);
  }

  private Set<SyncStep> stepsOf(SyncRecord record) {
    return result(record).steps().stream()
        .map(StepResult::step)
        .collect(Collectors.toCollection(TreeSet::new));
  }

  private static SyncResult result(SyncRecord record) {
    return assertInstanceOf(SyncRecord.Ran.class, record.end()).result();
  }

  private boolean ran(String command) {
    return repositories.commands.stream().anyMatch(words -> words.contains(command));
  }

  // --- The rhythm --------------------------------------------------------------

  @Test
  void aWriteIsCommittedAfterTheQuietTimeAndTheOtherWindowReceivesIt() {
    openQuiet(AUTO);
    // Another machine, with the same folder.
    TestWorkspace elsewhere = new TestWorkspace(directory.resolve("elsewhere"));
    elsewhere.clock = clock;
    elsewhere.git = new GitSync(repositories.starter(), GitSync.Limits.DEFAULT);
    repositories.git(
        directory, "clone", "--quiet", repositories.remote.toString(), elsewhere.root().toString());
    elsewhere.preferences(preferences(elsewhere.root(), AUTO));
    try (elsewhere) {
      Session other = elsewhere.open();
      HeadlessFx.waitUntil(
          "other", () -> other.syncProperty().get().standing().kind() == Standing.Kind.UP_TO_DATE);

      assertTrue(submit(Change.state(entry("First"), Optional.of("DONE"))).goesOn());
      pass(4);
      settle();
      assertEquals(1, commits(files.root()));

      pass(1);
      HeadlessFx.waitUntil("sent", () -> commits(repositories.remote) == 2);
      SyncState state = awaitKind(Standing.Kind.UP_TO_DATE);
      SyncRecord record =
          state.records().stream()
              .filter(one -> stepsOf(one).contains(SyncStep.PUSH))
              .findFirst()
              .orElseThrow();
      assertEquals(SyncRecord.Kind.BY_ITSELF, record.kind());
      assertTrue(record.isGood());
      assertTrue(stepsOf(record).contains(SyncStep.COMMIT));
      assertEquals("1 state", repositories.git(files.root(), "log", "-1", "--format=%s"));

      clock.set(clock.instant().plus(Duration.ofMinutes(15)));
      other.refresh();
      TestWorkspace.await(
          other,
          now ->
              now.content().listedFiles().stream()
                  .flatMap(outline -> outline.entries().stream())
                  .anyMatch(entry -> entry.keyword().equals(Optional.of("DONE"))));
      assertEquals(files.read(file), elsewhere.read(elsewhere.root().resolve("a.org")));
    }
  }

  @Test
  void eachWriteIsToldInOneCommit() {
    openQuiet("sync = \"manual\"\n");
    assertTrue(submit(Change.state(entry("First"), Optional.of("DONE"))).goesOn());
    pass(5);
    HeadlessFx.waitUntil("first", () -> commits(files.root()) == 2);
    await("first shown", state -> state.records().size() == 1);
    assertTrue(submit(Change.tags(entry("Second"), List.of("x"))).goesOn());
    assertTrue(submit(Change.tags(entry("Third"), List.of("y"))).goesOn());
    pass(5);
    HeadlessFx.waitUntil("second", () -> commits(files.root()) == 3);

    assertEquals(
        List.of("2 tag changes", "1 state", "start"),
        repositories.git(files.root(), "log", "--format=%s").lines().toList());
  }

  @Test
  void whatChangedBeforeTheStartIsCommittedAtOnce() {
    files.write("new.org", "* New\n");
    open(AUTO);
    HeadlessFx.waitUntil("sent", () -> commits(repositories.remote) == 2);
    awaitKind(Standing.Kind.UP_TO_DATE);
  }

  @Test
  void withoutTheRemoteCommitsGoOnAndAreSentWhenItIsBack() throws IOException {
    openQuiet(AUTO);
    Instant exchanged = clock.instant();
    takeRemoteAway();
    write("b.org", "* B\n");
    pass(5);
    SyncState state = awaitKind(Standing.Kind.NO_NETWORK);
    assertEquals(Optional.of(exchanged), state.standing().lastExchange());
    assertEquals(1, state.standing().toSend());
    write("c.org", "* C\n");
    pass(5);
    HeadlessFx.waitUntil("second", () -> commits(files.root()) == 3);
    awaitKind(Standing.Kind.NO_NETWORK);

    bringRemoteBack();
    pass(15);
    HeadlessFx.waitUntil("sent", () -> commits(repositories.remote) == 3);
    awaitKind(Standing.Kind.UP_TO_DATE);
  }

  /** The rhythm gives each failure its wait, whatever else makes the session look at the time. */
  @Test
  void aFailureIsNotTriedAgainBeforeItsTime() throws IOException {
    openQuiet(AUTO);
    takeRemoteAway();
    pass(15);
    awaitKind(Standing.Kind.NO_NETWORK);
    long tried = repositories.commands.stream().filter(one -> one.contains("fetch")).count();
    for (int i = 0; i < 5; i++) {
      session.refresh();
    }
    write("b.org", "* B\n");
    HeadlessFx.waitUntil("nothing runs", () -> together.get() == 0);
    assertEquals(
        tried, repositories.commands.stream().filter(one -> one.contains("fetch")).count());
  }

  @Test
  void withoutARemoteVersionsAreMadeHere() {
    repositories.git(files.root(), "remote", "remove", "origin");
    open(AUTO);
    awaitKind(Standing.Kind.HERE_ONLY);
    write("b.org", "* B\n");
    pass(5);
    HeadlessFx.waitUntil("commit", () -> commits(files.root()) == 2);
    awaitKind(Standing.Kind.HERE_ONLY);

    // The command does as much, and does not call it a failure.
    files.refresh(session, files.write("c.org", "* C\n"));
    session.synchronise();
    SyncState state =
        await(
            "asked",
            now -> now.records().stream().anyMatch(one -> one.kind() != SyncRecord.Kind.BY_ITSELF));
    assertEquals(SyncRecord.Kind.ASKED_WITHOUT_REMOTE, state.records().getFirst().kind());
    assertTrue(state.records().getFirst().isGood());
    assertEquals(3, commits(files.root()));
    assertFalse(ran("fetch") || ran("push"));
  }

  @Test
  void oneRunAtATimeAndWhatIsAskedMeanwhileOnce() {
    openQuiet(AUTO);
    int before = sync().records().size();
    holdAt("pre-commit");
    write("b.org", "* B\n");
    pass(5);
    awaitHeld();
    for (int i = 0; i < 3; i++) {
      session.synchronise();
      session.refresh();
    }
    write("c.org", "* C\n");
    // A commit holds no write.
    assertTrue(submit(Change.state(entry("First"), Optional.of("DONE"))).goesOn());
    letGo();
    HeadlessFx.waitUntil("all", () -> commits(repositories.remote) == 3);
    await("both", state -> state.records().size() == before + 2);
    settle();

    assertEquals(1, most.get());
    assertEquals(
        List.of(SyncRecord.Kind.ASKED, SyncRecord.Kind.BY_ITSELF),
        sync().records().stream()
            .filter(record -> stepsOf(record).contains(SyncStep.COMMIT))
            .map(SyncRecord::kind)
            .toList());
    assertTrue(sync().records().stream().allMatch(SyncRecord::isGood));
    // What was written while the first one was made is told in the second.
    assertTrue(
        repositories.git(files.root(), "log", "-1", "--format=%s").contains("1 state"),
        () -> repositories.git(files.root(), "log", "--format=%s"));
  }

  // --- What does not run -------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {AUTO, MANUAL})
  void nothingRunsUnderADryRun(String git) {
    files.write("b.org", "* B\n");
    files.preferences(preferences(files.root(), git) + "[safety]\ndry_run = true\n");
    session = files.open();
    SyncState state = awaitKind(Standing.Kind.REFUSED);
    assertEquals(Optional.of(SyncRecord.Reason.DRY_RUN), state.standing().refused());
    pass(60);
    session.synchronise();
    state = await("refused", now -> !now.records().isEmpty());
    assertEquals(
        new SyncRecord.NotStarted(SyncRecord.Reason.DRY_RUN), state.records().getFirst().end());
    NeedsChoice.Sides sides = new NeedsChoice.Sides("a", "b", Optional.empty());
    SyncResult refused = ask(done -> session.resolveConflict(sides, Map.of(), done));
    assertEquals(SyncFailure.DRY_RUN, refused.failure().orElseThrow().reason());
    assertEquals(
        Optional.<NeedsChoice>empty(),
        VersionsTest.<Optional<NeedsChoice>>ask(session::rehearseAgain));

    files.close();
    assertEquals(List.of(), repositories.commands);
  }

  @Test
  void nothingRunsWithInvalidPreferences() {
    openQuiet(AUTO);
    files.preferences(preferences(files.root(), "fetch_minutes = \"often\"\n"));
    session.refresh();
    SyncState state = awaitKind(Standing.Kind.REFUSED);
    assertEquals(Optional.of(SyncRecord.Reason.INVALID_PREFERENCES), state.standing().refused());
    repositories.commands.clear();
    write("b.org", "* B\n");
    pass(60);
    session.synchronise();
    await("refused", now -> !now.records().stream().allMatch(SyncRecord::isGood));
    files.close();
    assertEquals(List.of(), repositories.commands);
  }

  @Test
  void onDemandNothingRunsByItselfNotEvenALook() {
    files.write("b.org", "* B\n");
    open(MANUAL);
    write("c.org", "* C\n");
    pass(60);
    assertEquals(SyncState.NONE, sync());
    assertEquals(List.of(), repositories.commands);

    session.synchronise();
    SyncState state = await("asked", now -> !now.records().isEmpty());
    assertTrue(state.records().getFirst().isGood());
    assertEquals(Standing.UNKNOWN, state.standing());
    assertEquals(2, commits(repositories.remote));
    write("d.org", "* D\n");
    repositories.commands.clear();
    files.close();
    assertEquals(List.of(), repositories.commands);
  }

  @Test
  void withOneOnDemandTheOtherRuns() {
    openQuiet("sync = \"manual\"\n");
    write("b.org", "* B\n");
    pass(60);
    HeadlessFx.waitUntil("commit", () -> commits(files.root()) == 2);
    assertEquals(1, awaitKind(Standing.Kind.TO_SEND).standing().toSend());
    assertFalse(ran("fetch") || ran("push"));
    files.close();
    assertFalse(ran("fetch") || ran("push"));

    repositories.commands.clear();
    openQuiet("commit = \"manual\"\n");
    HeadlessFx.waitUntil("sent", () -> commits(repositories.remote) == 2);
    write("c.org", "* C\n");
    pass(60);
    settle();
    assertEquals(1, awaitKind(Standing.Kind.UP_TO_DATE).standing().changed());
    files.close();
    assertFalse(ran("commit"));
  }

  /** As the checks of a start do, on a demonstration whose preferences turn git on. */
  @Test
  void aRunWithoutGitStartsNeitherGitNorAShell() {
    List<GitEnvironment.Source> shells = new CopyOnWriteArrayList<>();
    files.gitPlaces =
        (source, _) -> {
          shells.add(source);
          return GitEnvironment.inherited();
        };
    files.withoutGit = true;
    files.write("b.org", "* B\n");
    open(AUTO);
    // Long enough for a version to be due: git is as if it were turned off, and nothing is said.
    pass(30);
    SyncState state = awaitKind(Standing.Kind.UNKNOWN);
    assertEquals(Optional.empty(), state.standing().trouble());
    files.close();
    assertEquals(List.of(), repositories.commands);
    assertEquals(List.of(), shells);
  }

  // --- The merge ----------------------------------------------------------------

  @Test
  void duringAMergeAWriteIsRefusedAndPassesAfterwardsOnTheMergedText() {
    openQuiet(AUTO);
    repositories.pushFromThere("a.org", "* TODO New one\n" + TEXT);
    // Runs once git has changed the files, before orgami knows.
    holdAt("post-merge");
    SelectedEntry second = entry("Second");
    pass(15);
    awaitHeld();
    String merged = files.read(file);
    assertTrue(merged.contains("New one"));
    assertHeld(submit(Change.title(second, "Other")));
    assertEquals(merged, files.read(file));

    letGo();
    entry("New one");
    await("over", state -> state.standing().kind() == Standing.Kind.UP_TO_DATE);
    assertTrue(submit(Change.title(entry("Second"), "Other")).goesOn());
    assertEquals(merged.replace("Second", "Other"), files.read(file));
  }

  /** The end of git is not the end of the wait: what is shown is still the text before. */
  @Test
  void writesPassOnlyOnceTheFilesAreReadAgain() {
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
    AtomicBoolean merging = new AtomicBoolean();
    ProcessStarter starter = repositories.starter();
    use(builder -> {
      if (merging.get() && builder.command().contains("merge")) {
        closed.set(true);
      }
      return starter.start(builder);
    });
    openQuiet(AUTO);
    repositories.pushFromThere("a.org", "* TODO New one\n" + TEXT);
    SelectedEntry second = entry("Second");
    merging.set(true);
    pass(15);
    HeadlessFx.waitUntil("reading", () -> !waiting.isEmpty());
    HeadlessFx.waitUntil("git has ended", () -> together.get() == 0);
    String merged = files.read(file);
    assertTrue(merged.contains("New one"));

    assertHeld(submit(Change.title(second, "Other")));
    assertEquals(merged, files.read(file));

    closed.set(false);
    waiting.forEach(loader::execute);
    entry("New one");
    awaitKind(Standing.Kind.UP_TO_DATE);
    assertTrue(submit(Change.title(entry("Second"), "Other")).goesOn());
    assertEquals(merged.replace("Second", "Other"), files.read(file));
  }

  @Test
  void whatMergesByEntriesAsksNothingAndIsSent() {
    openQuiet(AUTO);
    // Two entries added at one place: a conflict for git, none for orgami.
    repositories.pushFromThere("a.org", TEXT + "* Theirs\n");
    files.edit(file, "* TODO Third\n", "* TODO Third\n* Ours\n");
    files.refresh(session, file);
    pass(5);
    HeadlessFx.waitUntil("committed", () -> commits(files.root()) == 2);
    pass(15);
    HeadlessFx.waitUntil("sent", () -> head(repositories.remote).equals(head(files.root())));
    SyncState state = awaitKind(Standing.Kind.UP_TO_DATE);

    assertTrue(state.records().getFirst().isGood());
    assertEquals(Optional.empty(), conflict());
    String text = files.read(file);
    assertTrue(text.contains("* Ours\n") && text.contains("* Theirs\n"), text);
    assertEquals(4, commits(repositories.remote));
  }

  // --- A choice -------------------------------------------------------------------

  private Optional<NeedsChoice> conflict() {
    return HeadlessFx.call(() -> session.conflictProperty().get());
  }

  /** Both sides change the title of the same entry. */
  private NeedsChoice meetConflict() {
    openQuiet(AUTO);
    repositories.pushFromThere("a.org", TEXT.replace("First", "Theirs"));
    files.edit(file, "First", "Ours");
    files.refresh(session, file);
    pass(15);
    awaitKind(Standing.Kind.NEEDS_CHOICE);
    // It comes just after the state.
    HeadlessFx.waitUntil("conflict", () -> session.conflictProperty().get().isPresent());
    return conflict().orElseThrow();
  }

  private static Map<String, FileResolution> theirs(NeedsChoice choice) {
    return choice.files().stream()
        .collect(Collectors.toMap(ConflictedFile::path, _ -> new FileResolution.TakeTheirs()));
  }

  @Test
  void aConflictHoldsTheExchangesAndNotTheCommits() {
    NeedsChoice choice = meetConflict();
    assertEquals(1, choice.files().size());
    assertEquals(TEXT.replace("First", "Ours"), files.read(file));
    long remote = commits(repositories.remote);
    write("b.org", "* B\n");
    pass(5);
    HeadlessFx.waitUntil("commit", () -> commits(files.root()) == 3);
    // This machine has moved: the two sides are compared again, and the choice is still there.
    HeadlessFx.waitUntil(
        "again",
        () ->
            session
                .conflictProperty()
                .get()
                .filter(now -> !now.sides().equals(choice.sides()))
                .isPresent());
    awaitKind(Standing.Kind.NEEDS_CHOICE);
    assertEquals(head(files.root()), conflict().orElseThrow().sides().head());
    repositories.commands.clear();
    pass(60);
    HeadlessFx.waitUntil("nothing runs", () -> together.get() == 0);
    assertFalse(ran("fetch") || ran("push"));
    assertEquals(remote, commits(repositories.remote));
  }

  @Test
  void theChoiceOfTheUserIsMergedAndSent() {
    NeedsChoice choice = meetConflict();
    holdAt("post-merge");
    AtomicReference<SyncResult> end = new AtomicReference<>();
    session.resolveConflict(choice.sides(), theirs(choice), end::set);
    awaitHeld();
    assertHeld(submit(Change.title(entry("Second"), "Other")));
    letGo();
    HeadlessFx.waitUntil("end", () -> end.get() != null);

    assertEquals(SyncResult.Outcome.SYNCHRONISED, end.get().outcome());
    assertTrue(end.get().steps().stream().anyMatch(step -> step.step() == SyncStep.PUSH));
    assertEquals(Optional.empty(), conflict());
    awaitKind(Standing.Kind.UP_TO_DATE);
    assertEquals(TEXT.replace("First", "Theirs"), files.read(file));
    assertEquals(head(repositories.remote), head(files.root()));
    assertTrue(submit(Change.title(entry("Second"), "Other")).goesOn());
  }

  @Test
  void aChoiceForSidesThatHaveMovedIsRefusedAndRehearsedAgain() {
    NeedsChoice choice = meetConflict();
    // By another program: orgami does not know.
    files.write("b.org", "* B\n");
    repositories.git(files.root(), "add", "b.org");
    repositories.git(files.root(), "commit", "--quiet", "-m", "by hand");
    String text = files.read(file);

    SyncResult result = ask(done -> session.resolveConflict(choice.sides(), theirs(choice), done));

    assertEquals(SyncFailure.STALE, result.failure().orElseThrow().reason());
    assertEquals(text, files.read(file));
    NeedsChoice again =
        VersionsTest.<Optional<NeedsChoice>>ask(session::rehearseAgain).orElseThrow();
    assertNotEquals(choice.sides(), again.sides());
    assertEquals(Optional.of(again), conflict());
    SyncResult end = ask(done -> session.resolveConflict(again.sides(), theirs(again), done));
    assertEquals(Optional.empty(), end.failure());
    assertEquals(Optional.empty(), conflict());
  }

  /** The command does what runs by itself, on demand too. */
  @Test
  void theCommandKeepsAConflictForTheUser() {
    open(MANUAL);
    repositories.pushFromThere("a.org", TEXT.replace("First", "Theirs"));
    files.edit(file, "First", "Ours");
    files.refresh(session, file);
    session.synchronise();
    await("asked", state -> !state.records().isEmpty());
    NeedsChoice choice = conflict().orElseThrow();
    SyncResult end = ask(done -> session.resolveConflict(choice.sides(), theirs(choice), done));
    assertEquals(Optional.empty(), end.failure());
    assertEquals(head(repositories.remote), head(files.root()));
    assertEquals(Optional.empty(), conflict());
  }

  @Test
  void theCommandMergesByEntriesAndSends() {
    open(MANUAL);
    repositories.pushFromThere("a.org", TEXT + "* Theirs\n");
    files.edit(file, "* TODO Third\n", "* TODO Third\n* Ours\n");
    files.refresh(session, file);
    session.synchronise();
    SyncState state = await("asked", now -> !now.records().isEmpty());
    assertTrue(state.records().getFirst().isGood());
    assertEquals(head(repositories.remote), head(files.root()));
    assertTrue(files.read(file).contains("Theirs"));
  }

  // --- What an exchange brought -----------------------------------------------------

  private List<SyncResult.Arrival> arrivals() {
    List<SyncResult.Arrival> all = new CopyOnWriteArrayList<>();
    HeadlessFx.run(() -> session.setOnArrival(all::add));
    return all;
  }

  private String parent(String commit) {
    return repositories.git(files.root(), "rev-parse", commit);
  }

  @Test
  void eachExchangeThatBroughtSomethingIsToldOnce() {
    openQuiet(AUTO);
    List<SyncResult.Arrival> told = arrivals();
    String start = head(files.root());
    repositories.pushFromThere("b.org", "* Theirs\n");
    pass(15);
    HeadlessFx.waitUntil("told", () -> told.size() == 1);
    String first = head(repositories.there);
    assertEquals(List.of(new SyncResult.Arrival(start, first)), told);
    awaitKind(Standing.Kind.UP_TO_DATE);

    // Only from here: nothing is received.
    write("c.org", "* Ours\n");
    pass(5);
    HeadlessFx.waitUntil("sent", () -> commits(repositories.remote) == 3);
    pass(15);
    settle();
    session.synchronise();
    await("asked", state -> state.records().getFirst().kind() == SyncRecord.Kind.ASKED);
    assertEquals(1, told.size());

    // Both sides go on, and the user asks.
    repositories.git(repositories.there, "pull", "--quiet", "--ff-only");
    repositories.pushFromThere("b.org", "* Theirs again\n");
    write("c.org", "* Ours again\n");
    session.synchronise();
    HeadlessFx.waitUntil("told", () -> told.size() == 2);
    assertEquals(new SyncResult.Arrival(parent("HEAD^1"), parent("HEAD")), told.getLast());
    assertEquals(
        "b.org",
        repositories.git(
            files.root(), "diff", "--name-only", told.getLast().before(), told.getLast().after()));
  }

  @Test
  void aConflictThatEndsByEntriesTellsWhatCame() {
    openQuiet(AUTO);
    List<SyncResult.Arrival> told = arrivals();
    repositories.pushFromThere("a.org", TEXT + "* Theirs\n");
    files.edit(file, "* TODO Third\n", "* TODO Third\n* Ours\n");
    files.refresh(session, file);
    pass(15);
    HeadlessFx.waitUntil("told", () -> told.size() == 1);
    assertEquals(List.of(new SyncResult.Arrival(parent("HEAD^1"), parent("HEAD"))), told);
  }

  @Test
  void aConflictThatTheUserEndsTellsWhatCame() {
    NeedsChoice choice = meetConflict();
    List<SyncResult.Arrival> told = arrivals();
    SyncResult end = ask(done -> session.resolveConflict(choice.sides(), theirs(choice), done));
    assertEquals(Optional.empty(), end.failure());
    assertEquals(List.of(new SyncResult.Arrival(choice.sides().head(), head(files.root()))), told);
    assertEquals(Optional.of(told.getFirst()), end.arrival());
  }

  /** The window may come later than the exchange. */
  @Test
  void whatCameBeforeAnybodyListensIsToldThen() {
    openQuiet(AUTO);
    repositories.pushFromThere("b.org", "* Theirs\n");
    pass(15);
    HeadlessFx.waitUntil("received", () -> head(files.root()).equals(head(repositories.there)));
    awaitKind(Standing.Kind.UP_TO_DATE);
    assertEquals(1, arrivals().size());
    assertEquals(List.of(), arrivals());
    assertEquals(List.of(), session.untoldArrivals());
  }

  /** The session ends while git moves the files: nobody is told, and the next start has to know. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void whatCameDuringTheQuitIsKept() {
    openQuiet(AUTO);
    List<SyncResult.Arrival> told = arrivals();
    String before = head(files.root());
    repositories.pushFromThere("b.org", "* Theirs\n");
    holdAt("post-merge");
    pass(15);
    awaitHeld();
    session.close();
    letGo();
    session.closed().toCompletableFuture().join();
    HeadlessFx.run(() -> {});
    assertEquals(List.of(), told);
    assertEquals(
        List.of(new SyncResult.Arrival(before, head(repositories.there))),
        session.untoldArrivals());
    assertEquals(List.of(), session.untoldArrivals());
  }

  // --- The log ----------------------------------------------------------------------

  @Test
  void runsThatHadNothingToDoLeaveNoRecord() {
    openQuiet(AUTO);
    assertEquals(List.of(), sync().records());
    for (int i = 0; i < 10; i++) {
      pass(15);
      Instant now = clock.instant();
      await("looked", state -> state.lastLook().equals(Optional.of(now)));
      assertEquals(List.of(), sync().records());
    }
    session.synchronise();
    SyncState asked = await("asked", state -> !state.records().isEmpty());
    assertEquals(SyncResult.Outcome.NOTHING_TO_DO, result(asked.records().getFirst()).outcome());
    assertEquals(Optional.empty(), asked.lastLook(), "the record is later");

    write("b.org", "* B\n");
    pass(5);
    await("done", state -> state.records().size() == 2);
    pass(15);
    assertEquals(2, await("again", state -> state.lastLook().isPresent()).records().size());
  }

  // --- The end --------------------------------------------------------------------

  @Test
  void quittingCommitsAndSendsWhatIsWritten() {
    openQuiet(AUTO);
    assertTrue(submit(Change.state(entry("First"), Optional.of("DONE"))).goesOn());
    files.close();
    assertEquals(2, commits(repositories.remote));
    assertEquals("1 state", repositories.git(files.root(), "log", "-1", "--format=%s"));
    assertEquals(1, most.get());
  }

  /** Quitting is short, whatever the remote does, and the next start sends. */
  @Test
  void whatIsNotSentInTimeGoesAtTheNextStart() {
    openQuiet("quit_seconds = 6\n");
    write("b.org", "* B\n");
    holdAt("pre-push");
    long start = System.nanoTime();
    session.close();
    awaitHeld();
    session.closed().toCompletableFuture().join();
    Duration took = Duration.ofNanos(System.nanoTime() - start);
    assertTrue(took.toMillis() > 1_000 && took.toMillis() < 25_000, took::toString);
    assertEquals(2, commits(files.root()));
    assertEquals(1, commits(repositories.remote));

    letGo();
    open(AUTO);
    HeadlessFx.waitUntil("sent", () -> commits(repositories.remote) == 2);
  }

  @Test
  void withoutTimeForItQuittingSendsNothing() {
    openQuiet("quit_seconds = 0\n");
    write("b.org", "* B\n");
    repositories.commands.clear();
    files.close();
    assertEquals(2, commits(files.root()));
    assertFalse(ran("push"));
  }

  /** The time that quitting may take is no time to keep a session that has ended. */
  @Test
  void aClosedSessionIsNotKeptForTheRestOfTheTime() {
    openQuiet("quit_seconds = 60\n");
    WeakReference<Session> ended = new WeakReference<>(session);
    files.close();
    session = null;
    HeadlessFx.waitUntil(
        "gone",
        Duration.ofSeconds(20),
        () -> {
          System.gc();
          return ended.get() == null;
        });
  }

  // --- Where git is found ------------------------------------------------------------

  /** As when orgami is started from the Finder, which knows neither of the two. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void gitHasThePathAndTheAgentOfTheShellWhichIsAskedOnce() throws IOException {
    Path shell = directory.resolve("shell");
    Path asked = directory.resolve("asked");
    Path programs = Files.createDirectory(directory.resolve("programs"));
    Files.writeString(
        shell,
        "#!/bin/sh\necho asked >> '"
            + asked
            + "'\nexport SSH_AUTH_SOCK='"
            + directory.resolve("agent")
            + "'\nexport PATH='"
            + programs
            + "':\"$PATH\"\n/bin/sh -c \"$4\"\n",
        StandardCharsets.UTF_8);
    assertTrue(shell.toFile().setExecutable(true));
    files.gitPlaces =
        (source, executable) -> {
          assertEquals(GitEnvironment.Source.SHELL, source);
          return GitEnvironment.of(shell, executable);
        };
    Set<String> sockets = new TreeSet<>();
    Set<Boolean> paths = new TreeSet<>();
    ProcessStarter starter = repositories.starter();
    use(builder -> {
      synchronized (sockets) {
        sockets.add(String.valueOf(builder.environment().get("SSH_AUTH_SOCK")));
        paths.add(String.valueOf(builder.environment().get("PATH")).startsWith(programs + ":"));
      }
      return starter.start(builder);
    });
    openQuiet(AUTO);
    session.synchronise();
    await(
        "asked",
        now -> now.records().stream().anyMatch(one -> one.kind() == SyncRecord.Kind.ASKED));
    session.checkConnection();
    HeadlessFx.waitUntil("checked", () -> session.connectionProperty().get().report().isPresent());

    assertTrue(ran("fetch"));
    assertEquals(Set.of(directory.resolve("agent").toString()), sockets);
    assertEquals(Set.of(true), paths);
    assertEquals(List.of("asked"), Files.readAllLines(asked));

    // Another preference asks nobody again; one of the two does.
    files.preferences(preferences(files.root(), "fetch_minutes = 30\n"));
    session.refresh();
    TestWorkspace.await(session, state -> state.preferences().git().fetchMinutes() == 30);
    settle();
    assertEquals(List.of("asked"), Files.readAllLines(asked));
    files.preferences(preferences(files.root(), "executable = \"/usr/bin/git\"\n"));
    session.refresh();
    TestWorkspace.await(session, state -> !state.preferences().git().executable().isEmpty());
    settle();
    assertEquals(List.of("asked", "asked"), Files.readAllLines(asked));
    assertEquals("/usr/bin/git", repositories.commands.getLast().getFirst());
  }

  // --- Tables --------------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(SyncFailure.class)
  void eachFailureHasItsMeaningForTheRhythm(SyncFailure failure) {
    Result expected =
        switch (failure) {
          case REMOTE_UNREACHABLE, TIMEOUT -> Result.NO_NETWORK;
          case NEEDS_CHOICE -> Result.CONFLICT;
          default -> Result.FAILED;
        };
    assertEquals(expected, Knowledge.resultOf(failure));
  }

  // --- A version with a name ----------------------------------------------------

  private Marking mark(String words) {
    return ask(done -> session.mark(new VersionName(words), done));
  }

  private String lastSubject(Path repository) {
    return repositories.git(repository, "log", "-1", "--format=%s", "main");
  }

  /** The names of the versions of a note, as the bar of time gets them. */
  private List<String> named(Path clone) throws Exception {
    HistoryAccess access =
        new HistoryAccess(
            where -> new GitProcess(repositories.starter(), where, GitEnvironment.inherited()),
            session.history().orElseThrow().vault());
    try (VersionSource source =
        TimelineSource.of(
            clone.resolve("a.org"),
            access,
            Timeline.Untouched.MARKS,
            HistoryPreferences.DEFAULTS,
            clock)) {
      return source.next(50).stream().flatMap(version -> version.name().stream()).toList();
    }
  }

  @Test
  void aMarkedVersionIsListedWithItsWordsOnBothMachines() throws Exception {
    open(MANUAL);
    files.edit(file, "First", "Ours");
    assertInstanceOf(Marking.Marked.class, mark("Before the move"));
    assertEquals("* TODO Ours", files.read(file).lines().findFirst().orElseThrow());
    assertEquals("", repositories.git(files.root(), "status", "--porcelain"));
    // Nothing waits any more: a commit without changes.
    assertInstanceOf(Marking.Marked.class, mark("--amend"));
    assertEquals(3, commits(files.root()));
    assertFalse(ran("fetch") || ran("push"));
    assertEquals(1, commits(repositories.remote));

    session.synchronise();
    HeadlessFx.waitUntil("sent", () -> commits(repositories.remote) == 3);
    repositories.git(repositories.there, "pull", "--quiet");
    List<String> expected = List.of("--amend", "Before the move", "start");
    assertEquals(expected, named(files.root()));
    assertEquals(expected, named(repositories.there));
  }

  @Test
  void aVersionThatIsMarkedByItsWordsGoesWithTheNextExchangeByItself() {
    openQuiet(AUTO);
    assertInstanceOf(Marking.Marked.class, mark("Before the move"));
    SyncRecord record = sync().records().getFirst();
    assertEquals(SyncRecord.Kind.MARKED, record.kind());
    assertTrue(record.isGood());
    assertEquals(1, sync().standing().toSend());
    pass(15);
    HeadlessFx.waitUntil("sent", () -> commits(repositories.remote) == 2);
    assertEquals("Before the move", lastSubject(repositories.remote));
  }

  @Test
  void aMarkWaitsForTheRunBeforeAndHoldsNoWrite() {
    openQuiet(AUTO);
    holdAt("pre-commit");
    write("b.org", "* B\n");
    pass(5);
    awaitHeld();
    AtomicReference<Marking> end = new AtomicReference<>();
    HeadlessFx.run(() -> session.mark(new VersionName("Before the move"), end::set));
    assertTrue(submit(Change.state(entry("First"), Optional.of("DONE"))).goesOn());
    assertEquals(null, end.get());
    letGo();
    HeadlessFx.waitUntil("marked", () -> end.get() != null);
    assertInstanceOf(Marking.Marked.class, end.get());
    assertEquals(1, most.get());
    assertEquals("Before the move", lastSubject(files.root()));
  }

  @Test
  void noVersionIsMarkedWhileSomethingStandsInTheWay() {
    open("[safety]\ndry_run = true\n");
    assertEquals(new Marking.NotStarted(SyncRecord.Reason.DRY_RUN), mark("Before"));
    files.preferences(
        "[git]\nenabled = false\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n");
    session = files.open();
    assertEquals(new Marking.NoGit(), mark("Before"));
    files.preferences(preferences(files.root(), MANUAL));
    session = files.open();
    files.preferences(preferences(files.root(), "commit = \"never heard of\"\n"));
    session.refresh();
    TestWorkspace.await(session, SessionState::hasInvalidPreferences);
    assertEquals(new Marking.NotStarted(SyncRecord.Reason.INVALID_PREFERENCES), mark("Before"));
    assertEquals(List.of(), repositories.commands);
    assertEquals(1, commits(files.root()));
  }

  @Test
  void noVersionIsMarkedWhileAConflictWaits() {
    meetConflict();
    long before = commits(files.root());
    assertEquals(new Marking.ConflictWaits(), mark("Before the choice"));
    assertEquals(before, commits(files.root()));
  }

  @Test
  void whatGitRefusesIsTold() throws IOException {
    open(MANUAL);
    Files.move(files.root().resolve(".git"), directory.resolve("aside"));
    assertEquals(new Marking.Failed(SyncFailure.NOT_A_REPOSITORY), mark("Before"));
    Files.move(directory.resolve("aside"), files.root().resolve(".git"));
    Files.writeString(files.root().resolve(".git/MERGE_HEAD"), head(files.root()) + "\n");
    assertEquals(new Marking.Failed(SyncFailure.UNFINISHED_OPERATION), mark("Before"));
    assertEquals(1, commits(files.root()));
  }

  /** The words are in the commit, and nowhere in what orgami writes or tells of itself. */
  @Test
  void theWordsAreInNoLogAndNoFileOfOrgami() throws IOException {
    List<String> lines = new CopyOnWriteArrayList<>();
    Log.sendTo(Optional.of((_, _, line) -> lines.add(line)));
    try {
      openQuiet(AUTO);
      assertInstanceOf(Marking.Marked.class, mark("Heronry"));
      repositories.hook("pre-commit", "echo Heronry >&2; exit 1");
      assertEquals(new Marking.Failed(SyncFailure.COMMIT_REFUSED), mark("Heronry again"));
      lines.add(sync().toString() + sync().records());
    } finally {
      files.close();
      Log.sendTo(Optional.empty());
    }
    assertTrue(lines.size() > 1);
    assertTrue(lines.stream().noneMatch(line -> line.contains("Heronry")), lines::toString);
    try (var all = Files.walk(files.data())) {
      for (Path one : all.filter(Files::isRegularFile).toList()) {
        String text = new String(Files.readAllBytes(one), StandardCharsets.ISO_8859_1);
        assertFalse(text.contains("Heronry"), one::toString);
      }
    }
  }

  @Test
  void theLogIsBounded() {
    SyncState state = SyncState.NONE;
    for (int i = 0; i < 50; i++) {
      state =
          state.after(
              new SyncRecord(
                  Instant.ofEpochSecond(i),
                  Map.of(),
                  new SyncRecord.NotStarted(SyncRecord.Reason.DEFECT),
                  SyncRecord.Kind.BY_ITSELF));
    }
    assertEquals(20, state.records().size());
    assertEquals(Instant.ofEpochSecond(49), state.records().getFirst().time());
  }
}
