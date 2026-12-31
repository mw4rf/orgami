package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.ReadOnlyReason.Archive;
import orgami.store.ReadOnlyReason.NoFingerprint;
import orgami.store.ReadOnlyReason.OutsideRoots;

// On another thread, because a pass that never ends would leave join() waiting for ever.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class WorkspaceTest {
  private static final Path ROOT = Path.of("/org").toAbsolutePath();
  private static final Executor DIRECT = Runnable::run;

  private Instant now = Instant.parse("2026-01-02T03:04:05Z");
  private final MemoryFileOps ops = new MemoryFileOps(() -> now = now.plusMillis(1));
  private final List<WorkspaceSnapshot> published = new ArrayList<>();

  WorkspaceTest() {
    ops.putDirectory(ROOT);
  }

  /** The patterns of plan/examples/preferences.toml. */
  private static WorkspaceSettings sample(Path... roots) {
    return new WorkspaceSettings(
        List.of(roots),
        List.of("**/*.org"),
        List.of("**/.*"),
        List.of("**/*.org_archive", "**/*.org_done"),
        4096 * 1024);
  }

  private Workspace workspace(FileOps ops, WorkspaceSettings settings, Executor executor) {
    Workspace workspace = new Workspace(ops, settings, SyntaxResolver.DEFAULTS, executor);
    workspace.addListener(published::add);
    return workspace;
  }

  private Workspace workspace() {
    return workspace(ops, sample(ROOT), DIRECT);
  }

  private void put(String name, String content) {
    Path file = ROOT.resolve(name);
    ops.putDirectory(file.getParent());
    ops.putFile(file, content.getBytes(StandardCharsets.UTF_8));
  }

  private static List<String> names(WorkspaceSnapshot snapshot) {
    return snapshot.files().keySet().stream().map(Systems::name).toList();
  }

  private static String text(WorkspaceSnapshot snapshot, String name) {
    FileSnapshot file = snapshot.file(ROOT.resolve(name)).orElseThrow();
    return assertInstanceOf(OrgText.class, file.content()).source().text();
  }

  // How far it is.

  @Test
  void theProgressCountsWhatAPassLoads() {
    put("a.org", "* A\n");
    put("b.org", "* B\n");
    Workspace workspace = workspace();
    List<Workspace.Progress> progress = new ArrayList<>();
    workspace.addProgressListener(progress::add);

    workspace.refresh().join();
    assertEquals(
        List.of(
            new Workspace.Progress(0, 2),
            new Workspace.Progress(1, 2),
            new Workspace.Progress(2, 2)),
        progress);

    workspace.refresh().join();
    assertEquals(3, progress.size(), "nothing to load");
  }

  // Which files.

  @Test
  void samplePatternsLeaveHiddenFilesOutAndMakeArchivesReadOnly() {
    for (String name :
        List.of(
            "a.org",
            "agenda/b.org",
            "agenda/deep/er/c.org",
            "a.org_archive",
            "agenda/b.org_done",
            ".hidden.org",
            ".hidden.org_archive",
            ".git/inside.org",
            "agenda/.git/deep/inside.org",
            "a.txt",
            "a.org~",
            "#a.org#")) {
      put(name, "* " + name + "\n");
    }
    ops.putLink(ROOT.resolve(".#a.org"), Systems.lockTarget("user@host.1:2"));

    WorkspaceSnapshot snapshot = workspace().refresh().join();

    assertEquals(
        List.of(
            "/org/a.org",
            "/org/a.org_archive",
            "/org/agenda/b.org",
            "/org/agenda/b.org_done",
            "/org/agenda/deep/er/c.org"),
        names(snapshot));
    snapshot
        .files()
        .forEach((path, file) ->
            assertEquals(
                path.toString().endsWith(".org") ? List.of() : List.of(new Archive()),
                file.readOnlyReasons()));
    assertEquals(List.of(), snapshot.problems());
  }

  @Test
  void lockAndTempFilesAreLeftOutWithoutAnyPattern() {
    put("a.org", "");
    ops.putFile(TempFileName.nextTo(ROOT.resolve("a.org")), new byte[0]);
    ops.putLink(ROOT.resolve(".#a.org"), Systems.lockTarget("user@host.1:2"));
    // Emacs makes no link on Windows.
    ops.putFile(ROOT.resolve(".#b.org"), "user@host.1:2".getBytes(StandardCharsets.UTF_8));
    WorkspaceSettings everything =
        new WorkspaceSettings(List.of(ROOT), List.of("**"), List.of(), List.of(), 100);

    WorkspaceSnapshot snapshot = workspace(ops, everything, DIRECT).refresh().join();

    assertEquals(List.of("/org/a.org"), names(snapshot));
    assertEquals(List.of(), snapshot.problems());
  }

  @Test
  void linksAreFollowedWithoutLoopOrDuplicate() {
    put("sub/a.org", "a");
    ops.putDirectory(Path.of("/elsewhere/deep").toAbsolutePath());
    ops.putFile(Path.of("/elsewhere/deep/b.org").toAbsolutePath(), new byte[0]);
    ops.putFile(Path.of("/elsewhere/c.org").toAbsolutePath(), new byte[0]);
    ops.putLink(
        Path.of("/elsewhere/deep/up").toAbsolutePath(), Path.of("/elsewhere").toAbsolutePath());
    // The links come before the real names in path order.
    ops.putLink(ROOT.resolve("alias"), Path.of("sub"));
    ops.putLink(ROOT.resolve("alias.org"), Path.of("sub/a.org"));
    ops.putLink(ROOT.resolve("sub/up"), ROOT);
    ops.putLink(ROOT.resolve("self"), Path.of("self"));
    ops.putLink(ROOT.resolve("ext"), Path.of("/elsewhere/deep").toAbsolutePath());

    WorkspaceSnapshot snapshot = workspace().refresh().join();

    assertEquals(List.of("/org/ext/b.org", "/org/ext/up/c.org", "/org/sub/a.org"), names(snapshot));
    assertEquals(
        List.of(new OutsideRoots(Path.of("/elsewhere/deep/b.org").toAbsolutePath())),
        snapshot.file(ROOT.resolve("ext/b.org")).orElseThrow().readOnlyReasons());
    assertEquals(
        List.of(ROOT.resolve("self")),
        snapshot.problems().stream().map(ScanProblem::path).toList());
  }

  @Test
  void linkToParentOfRootIsNotFollowed() {
    put("a.org", "");
    ops.putFile(Path.of("/private.org").toAbsolutePath(), new byte[0]);
    ops.putLink(ROOT.resolve("up"), Path.of("/").toAbsolutePath());

    WorkspaceSnapshot snapshot = workspace().refresh().join();

    assertEquals(List.of("/org/a.org"), names(snapshot));
    assertEquals(ScanProblem.Kind.LINK_TO_PARENT, snapshot.problems().getFirst().kind());
  }

  @Test
  void rootsMayOverlapAndMayBeMissing() {
    put("sub/a.org", "");
    ops.putDirectory(Path.of("/other").toAbsolutePath());
    ops.putFile(Path.of("/other/b.org").toAbsolutePath(), new byte[0]);
    Path absent = Path.of("/absent").toAbsolutePath();

    WorkspaceSnapshot snapshot =
        workspace(
                ops,
                sample(ROOT.resolve("sub"), absent, ROOT, Path.of("/other").toAbsolutePath()),
                DIRECT)
            .refresh()
            .join();

    assertEquals(List.of("/org/sub/a.org", "/other/b.org"), names(snapshot));
    assertEquals(1, snapshot.problems().size());
    assertEquals(absent, snapshot.problems().getFirst().path());
    assertEquals(ScanProblem.Kind.MISSING_ROOT, snapshot.problems().getFirst().kind());
  }

  @Test
  void filesOfDirectoryThatCannotBeListedAreKept() throws FileOpsException {
    put("sub/a.org", "a");
    put("b.org", "b");
    Workspace workspace = workspace();
    WorkspaceSnapshot before = workspace.refresh().join();

    ops.setPermissions(ROOT.resolve("sub"), PosixFilePermissions.fromString("-wx------"));
    ops.delete(ROOT.resolve("b.org"));
    WorkspaceSnapshot after = workspace.refresh().join();

    assertEquals(List.of("/org/sub/a.org"), names(after));
    Path kept = ROOT.resolve("sub/a.org");
    assertSame(before.files().get(kept), after.files().get(kept));
    assertEquals(ScanProblem.Kind.UNREADABLE, after.problems().getFirst().kind());

    ops.setPermissions(ROOT.resolve("sub"), PosixFilePermissions.fromString("rwx------"));
    assertEquals(List.of(), workspace.refresh().join().problems());
  }

  // Snapshots.

  @Test
  void reloadOfOneFileReplacesOneEntry() {
    for (String name : List.of("a.org", "b.org", "c.org")) {
      put(name, "old " + name);
    }
    Workspace workspace = workspace();
    WorkspaceSnapshot before = workspace.refresh().join();
    put("b.org", "new");

    WorkspaceSnapshot after = workspace.refresh().join();

    assertSame(after, workspace.current());
    assertEquals("new", text(after, "b.org"));
    assertEquals("old b.org", text(before, "b.org"));
    for (String name : List.of("a.org", "c.org")) {
      Path path = ROOT.resolve(name);
      assertSame(before.files().get(path), after.files().get(path));
    }
    assertEquals(List.of(before, after), published);
  }

  @Test
  void snapshotCannotBeModified() {
    put("a.org", "a");
    WorkspaceSnapshot snapshot = workspace().refresh().join();

    assertThrows(UnsupportedOperationException.class, () -> snapshot.files().clear());
    assertThrows(
        UnsupportedOperationException.class, () -> snapshot.files().firstEntry().setValue(null));
    assertThrows(UnsupportedOperationException.class, () -> snapshot.problems().clear());
  }

  @Test
  void requestedReloadParsesAgainWithNewSettings() {
    put("a.org", "* WAIT a");
    put("b.org", "* WAIT b");
    SyntaxSettings[] settings = {SyntaxSettings.DEFAULTS};
    Workspace workspace = new Workspace(ops, sample(ROOT), (file, text) -> settings[0], DIRECT);
    WorkspaceSnapshot before = workspace.refresh().join();
    settings[0] = new SyntaxSettings(Set.of("WAIT"));
    Path a = ROOT.resolve("a.org");
    Path b = ROOT.resolve("b.org");

    assertSame(before.files().get(a), workspace.refresh().join().files().get(a));
    WorkspaceSnapshot after = workspace.reload(List.of(a)).join();

    assertEquals(settings[0], after.files().get(a).writable().orElseThrow().settings());
    assertSame(before.files().get(b), after.files().get(b));
  }

  @Test
  void rewritingTheSameContentTellsNoListener() {
    put("a.org", "a");
    Workspace workspace = workspace();
    WorkspaceSnapshot before = workspace.refresh().join();
    put("a.org", "a");

    WorkspaceSnapshot after = workspace.refresh().join();

    Path a = ROOT.resolve("a.org");
    assertNotSame(before, after);
    assertSame(before.files().get(a).content(), after.files().get(a).content());
    assertEquals(1, published.size());
  }

  // Passes.

  @Test
  void nothingIsPublishedBeforeEveryFileIsLoaded() {
    for (int i = 0; i < 5; i++) {
      put(i + ".org", "old");
    }
    StepExecutor executor = new StepExecutor();
    Workspace workspace = workspace(ops, sample(ROOT), executor);

    CompletableFuture<WorkspaceSnapshot> first = workspace.refresh();
    while (!first.isDone()) {
      assertEquals(0, workspace.current().files().size());
      assertEquals(List.of(), published);
      assertTrue(executor.step());
    }
    assertEquals(5, first.join().files().size());

    for (int i = 0; i < 5; i++) {
      put(i + ".org", "new");
    }
    CompletableFuture<WorkspaceSnapshot> second = workspace.refresh();
    while (!second.isDone()) {
      assertSame(first.join(), workspace.current());
      assertTrue(executor.step());
    }
    for (int i = 0; i < 5; i++) {
      assertEquals("new", text(second.join(), i + ".org"));
    }
    assertEquals(List.of(first.join(), second.join()), published);
  }

  @Test
  void requestsMadeDuringPassAreDoneByOnePassAfterIt() {
    put("a.org", "old");
    FaultyFileOps recorded = new FaultyFileOps(ops, call -> Action.PASS);
    StepExecutor executor = new StepExecutor();
    Workspace workspace = workspace(recorded, sample(ROOT), executor);

    CompletableFuture<WorkspaceSnapshot> first = workspace.refresh();
    executor.step();
    List<CompletableFuture<WorkspaceSnapshot>> others = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      put("a.org", "new " + i);
      others.add(workspace.refresh());
    }
    executor.runAll();

    assertTrue(first.isDone());
    others.forEach(other -> assertEquals("new 19", text(other.join(), "a.org")));
    assertEquals(2, count(recorded, Kind.LIST));
    // The first pass had not read the file yet when it changed.
    assertEquals(1, count(recorded, Kind.READ));
  }

  // What the coordinator adds.

  private FileSnapshot loaded(Workspace workspace, String name) {
    return assertInstanceOf(
            FileLoader.LoadResult.Loaded.class,
            workspace.loader().load(ROOT.resolve(name), Optional.empty()))
        .snapshot();
  }

  @Test
  void nothingIsAddedBeforeTheFirstPassHasEnded() {
    put("a.org", "a");
    put("b.org", "b");
    Workspace workspace = workspace();
    workspace.add(loaded(workspace, "a.org"));
    assertEquals(0, workspace.current().files().size());
    assertEquals(2, workspace.refresh().join().files().size());
  }

  /** At any moment of a pass, whichever of the pass and the writer has read the later content. */
  @Test
  void passNeverHidesWhatWasAddedNorAChangeThatFollowedIt() {
    for (boolean first : new boolean[] {false, true}) {
      for (int steps = 0; steps < 10; steps++) {
        put("a.org", "old");
        put("b.org", "b");
        StepExecutor executor = new StepExecutor();
        Workspace workspace = workspace(ops, sample(ROOT), executor);
        if (!first) {
          workspace.refresh();
          executor.runAll();
          put("a.org", "older");
        }
        CompletableFuture<WorkspaceSnapshot> pass = workspace.refresh();
        for (int i = 0; i < steps; i++) {
          executor.step();
        }
        put("a.org", "written");
        FileSnapshot written = loaded(workspace, "a.org");
        put("a.org", "foreign");
        // A pass may read the foreign content now, before the writer hands over its own.
        workspace.refresh();
        for (int i = 0; i < steps; i++) {
          executor.step();
        }
        workspace.add(written);
        executor.runAll();

        assertTrue(pass.isDone());
        assertEquals("foreign", text(workspace.current(), "a.org"));
        assertEquals("b", text(workspace.current(), "b.org"));
        assertSame(workspace.current(), published.getLast());
      }
    }
  }

  /** The event of a foreign change may have been spent on the very pass that is overlaid. */
  @Test
  void changeReadByThePassThatIsOverlaidIsNotForgotten() {
    put("a.org", "old");
    StepExecutor executor = new StepExecutor();
    Workspace workspace = workspace(ops, sample(ROOT), executor);
    workspace.refresh();
    executor.runAll();
    put("a.org", "written");
    FileSnapshot written = loaded(workspace, "a.org");
    put("a.org", "foreign");
    workspace.refresh();
    executor.step();
    workspace.add(written);
    assertEquals("written", text(workspace.current(), "a.org"));

    executor.runAll();

    assertEquals("foreign", text(workspace.current(), "a.org"));
    assertEquals("foreign", text(published.getLast(), "a.org"));
  }

  @Test
  void completingAnAnswerDoesNotAnswerTheOthers() {
    StepExecutor executor = new StepExecutor();
    Workspace workspace = workspace(ops, sample(ROOT), executor);
    workspace.refresh();
    CompletableFuture<WorkspaceSnapshot> one = workspace.refresh();
    CompletableFuture<WorkspaceSnapshot> other = workspace.refresh();

    one.cancel(false);

    assertFalse(other.isDone());
    executor.runAll();
    assertSame(workspace.current(), other.join());
  }

  private void delete(Path file) {
    try {
      ops.delete(file);
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
  }

  private static long count(FaultyFileOps recorded, Kind kind) {
    return recorded.calls().stream().filter(call -> call.kind() == kind).count();
  }

  @Test
  void fileThatVanishesBetweenScanAndReadingIsLeftOut() {
    put("a.org", "a");
    FaultyFileOps interrupted =
        new FaultyFileOps(
            ops,
            call -> {
              if (call.kind() == Kind.READ) {
                delete(call.path());
              }
              return Action.PASS;
            });

    assertEquals(List.of(), names(workspace(interrupted, sample(ROOT), DIRECT).refresh().join()));
  }

  @Test
  void fileThatKeepsChangingKeepsItsLastSnapshotUntilItCanBeRead() {
    put("a.org", "a");
    boolean[] restless = {true};
    int[] version = {0};
    FaultyFileOps interrupted =
        new FaultyFileOps(
            ops,
            call -> {
              if (restless[0] && call.kind() == Kind.READ) {
                put("a.org", "version " + version[0]++);
              }
              return Action.PASS;
            });
    Workspace workspace = workspace(interrupted, sample(ROOT), DIRECT);
    Path a = ROOT.resolve("a.org");

    FileSnapshot unknown = workspace.refresh().join().files().get(a);
    assertEquals(List.of(new NoFingerprint(a + " keeps changing")), unknown.readOnlyReasons());

    restless[0] = false;
    WorkspaceSnapshot calm = workspace.refresh().join();
    restless[0] = true;
    put("a.org", "changed");
    assertSame(calm.files().get(a), workspace.refresh().join().files().get(a));

    restless[0] = false;
    assertEquals("version " + (version[0] - 1), text(workspace.refresh().join(), "a.org"));
  }

  @Test
  void fileThatCannotBeReadIsTriedAgainWithoutTellingEveryTime() throws FileOpsException {
    put("a.org", "a");
    Path a = ROOT.resolve("a.org");
    ops.setPermissions(a, PosixFilePermissions.fromString("-w-------"));
    Workspace workspace = workspace();

    workspace.refresh();
    workspace.refresh();
    assertEquals(1, published.size());

    ops.setPermissions(a, PosixFilePermissions.fromString("rw-------"));
    assertEquals("a", text(workspace.refresh().join(), "a.org"));
    assertEquals(2, published.size());
  }

  @Test
  void failingListenerDisturbsNobody() {
    put("a.org", "a");
    Workspace workspace = new Workspace(ops, sample(ROOT), SyntaxResolver.DEFAULTS, DIRECT);
    workspace.addListener(snapshot -> {
      throw new IllegalStateException("defect");
    });
    Runnable stop = workspace.addListener(published::add);

    assertSame(workspace.refresh().join(), published.getFirst());
    stop.run();
    put("a.org", "b");
    assertEquals("b", text(workspace.refresh().join(), "a.org"));
    assertEquals(1, published.size());
  }

  @Test
  void refusalOfTheExecutorFailsTheFutureAndNotTheNextPass() {
    put("a.org", "a");
    boolean[] open = {false};
    Executor executor =
        task -> {
          if (!open[0]) {
            throw new RejectedExecutionException();
          }
          task.run();
        };
    Workspace workspace = workspace(ops, sample(ROOT), executor);

    CompletableFuture<WorkspaceSnapshot> refused = workspace.refresh();
    assertInstanceOf(
        RejectedExecutionException.class,
        assertThrows(CompletionException.class, refused::join).getCause());

    open[0] = true;
    assertEquals(1, workspace.refresh().join().files().size());
  }

  // On real threads and files.

  @Test
  void loadingInParallelLeavesTheCallersThreadAndFindsEveryFile() throws Exception {
    for (int i = 0; i < 200; i++) {
      put("d" + i % 7 + "/" + i + ".org", "* " + i);
    }
    Thread caller = Thread.currentThread();
    Set<Thread> parsing = ConcurrentHashMap.newKeySet();
    SyntaxResolver resolver =
        (file, text) -> {
          parsing.add(Thread.currentThread());
          return SyntaxSettings.DEFAULTS;
        };
    WorkspaceSnapshot snapshot;
    try (ExecutorService executor = Executors.newFixedThreadPool(4)) {
      snapshot = new Workspace(ops, sample(ROOT), resolver, executor).refresh().join();
    }

    assertEquals(200, snapshot.files().size());
    snapshot.files().forEach((path, file) -> assertTrue(file.writable().isPresent()));
    assertFalse(parsing.contains(caller));
    // The workspace has no thread of its own: they end with the executor, which is
    // closed once the last of them has said that it ends, a moment before it has.
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    int alive = 0;
    for (Thread thread : parsing) {
      if (!thread.join(Duration.ofNanos(Math.max(0, deadline - System.nanoTime())))) {
        alive++;
      }
    }
    assertEquals(0, alive, "threads that still live");
  }

  @Test
  void oneThreadIsEnoughAndConcurrentRequestsEndOnTheLastContent() throws Exception {
    put("a.org", "0");
    try (ExecutorService executor = Executors.newSingleThreadExecutor();
        ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
      Workspace workspace = new Workspace(ops, sample(ROOT), SyntaxResolver.DEFAULTS, executor);
      for (int i = 1; i <= 100; i++) {
        String content = Integer.toString(i);
        callers.submit(() -> {
          put("a.org", content);
          workspace.refresh().join();
        });
      }
      callers.shutdown();
      assertTrue(callers.awaitTermination(30, TimeUnit.SECONDS));

      String last = new String(ops.read(ROOT.resolve("a.org")), StandardCharsets.UTF_8);
      assertEquals(last, text(workspace.current(), "a.org"));
    }
  }

  @Test
  void realDirectoryIsLoadedAndLeftUntouched(@TempDir Path temporary) throws Exception {
    Path directory = temporary.toRealPath();
    Files.createDirectories(directory.resolve("sub/.git"));
    Files.writeString(directory.resolve("a.org"), "* A\n");
    Files.writeString(directory.resolve("sub/b.org"), "* B\n");
    Files.writeString(directory.resolve("sub/.git/c.org"), "* C\n");
    Systems.link(directory.resolve("sub/up"), directory);
    Systems.link(directory.resolve("sub/.#b.org"), Systems.lockTarget("user@host.1:2"));
    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Workspace workspace = Workspace.open(sample(directory), SyntaxResolver.DEFAULTS, executor);
      WorkspaceSnapshot snapshot = workspace.refresh().join();

      assertEquals(
          Set.of(directory.resolve("a.org"), directory.resolve("sub/b.org")),
          snapshot.files().keySet());
      assertEquals(List.of(), snapshot.problems());
      assertTrue(snapshot.files().values().stream().allMatch(file -> file.writable().isPresent()));
    }
    try (Stream<Path> all = Files.walk(directory)) {
      assertEquals(8, all.count());
    }
  }
}
