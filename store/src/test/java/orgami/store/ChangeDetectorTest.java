package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import orgami.store.ChangeDetector.Timing;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;

@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class ChangeDetectorTest {
  private static final Path ROOT = Path.of("/org").toAbsolutePath();
  private static final Path A = ROOT.resolve("a.org");
  private static final Path B = ROOT.resolve("b.org");
  private static final Duration MOMENT = Duration.ofMillis(1);
  private static final Duration POLL = Timing.DEFAULT.poll();
  private static final Duration WAKE_UP = Timing.DEFAULT.wakeUp();
  private static final Duration VERIFY = Timing.DEFAULT.verify();

  /** Time that passes only when the test says so; it is also the clock of the files. */
  private static final class FakeTime implements Scheduler {
    private record Task(Instant due, Runnable work) {}

    private final List<Task> tasks = new ArrayList<>();
    private Instant now = Instant.parse("2026-01-02T03:04:05Z");

    @Override
    public Runnable schedule(Runnable work, Duration delay) {
      Task task = new Task(now.plus(delay), work);
      tasks.add(task);
      return () -> tasks.remove(task);
    }

    void pass(Duration duration) {
      Instant end = now.plus(duration);
      while (true) {
        Optional<Task> next =
            tasks.stream()
                .filter(task -> !task.due().isAfter(end))
                .min(Comparator.comparing(Task::due));
        if (next.isEmpty()) {
          now = end;
          return;
        }
        tasks.remove(next.get());
        now = next.get().due();
        next.get().work().run();
      }
    }
  }

  private final FakeTime time = new FakeTime();
  private final MemoryFileOps files = new MemoryFileOps(() -> time.now);
  private final FaultyFileOps recorded = new FaultyFileOps(files, call -> Action.PASS);
  private final List<Runnable> wakeUps = new ArrayList<>();
  private int stopped;

  private final WakeUpSource source =
      (root, wakeUp) -> {
        assertEquals(ROOT, root);
        wakeUps.add(wakeUp);
        return Optional.of(() -> stopped++);
      };

  ChangeDetectorTest() {
    files.putDirectory(ROOT);
    write(A, "a");
    write(B, "b");
  }

  private void write(Path file, String content) {
    files.putFile(file, content.getBytes(StandardCharsets.UTF_8));
  }

  private static WorkspaceSettings settings(Path root) {
    return new WorkspaceSettings(
        List.of(root), List.of("**/*.org"), List.of("**/.*"), List.of(), 1000);
  }

  private Workspace workspace(Executor executor) {
    return new Workspace(recorded, settings(ROOT), SyntaxResolver.DEFAULTS, executor);
  }

  private Workspace start(WakeUpSource wakeUpSource) {
    Workspace workspace = workspace(Runnable::run);
    new ChangeDetector(workspace, Timing.DEFAULT, time, wakeUpSource).start();
    return workspace;
  }

  private static String text(Workspace workspace, Path file) {
    return workspace.current().file(file).orElseThrow().writable().orElseThrow().source().text();
  }

  private long count(Kind kind) {
    return recorded.calls().stream().filter(call -> call.kind() == kind).count();
  }

  @Test
  void startLoadsTheWorkspace() {
    assertEquals(2, start(WakeUpSource.NONE).current().files().size());
  }

  @Test
  void changeIsNoticedWithinThePollingIntervalWithoutWakeUp() {
    Workspace workspace = start(WakeUpSource.NONE);
    write(A, "new");

    time.pass(POLL.minus(MOMENT));
    assertEquals("a", text(workspace, A));
    time.pass(MOMENT);
    assertEquals("new", text(workspace, A));

    write(A, "newer");
    time.pass(POLL);
    assertEquals("newer", text(workspace, A));
  }

  @Test
  void changeIsNoticedSoonerWithWakeUp() {
    Workspace workspace = start(source);
    write(A, "new");
    wakeUps.getFirst().run();

    time.pass(WAKE_UP);

    assertEquals("new", text(workspace, A));
  }

  @Test
  void burstOfWakeUpsIsOneScanAndOneReloadPerFile() {
    Workspace workspace = start(source);
    long scans = count(Kind.LIST);
    long reads = count(Kind.READ);

    for (int i = 0; i < 50; i++) {
      write(A, "a" + i);
      write(B, "b" + i);
      wakeUps.getFirst().run();
      time.pass(MOMENT);
    }
    time.pass(WAKE_UP);

    assertEquals("a49", text(workspace, A));
    assertEquals("b49", text(workspace, B));
    assertEquals(1, count(Kind.LIST) - scans);
    assertEquals(2, count(Kind.READ) - reads);
  }

  @Test
  void wakeUpAfterScanCausesAnother() {
    Workspace workspace = start(source);
    for (String content : List.of("first", "second")) {
      write(A, content);
      wakeUps.getFirst().run();
      time.pass(WAKE_UP);
      assertEquals(content, text(workspace, A));
    }
  }

  @Test
  void rescanDoesNotWait() {
    Workspace workspace = workspace(Runnable::run);
    ChangeDetector detector =
        new ChangeDetector(workspace, Timing.DEFAULT, time, WakeUpSource.NONE);
    detector.start();
    write(A, "new");

    assertSame(detector.rescan().join(), workspace.current());
    assertEquals("new", text(workspace, A));
  }

  @Test
  void newAndDeletedFilesAreNoticed() throws FileOpsException {
    Workspace workspace = start(WakeUpSource.NONE);
    Path added = ROOT.resolve("sub/c.org");
    files.putDirectory(added.getParent());
    write(added, "c");
    files.delete(A);

    time.pass(POLL);

    assertEquals(List.of(B, added), List.copyOf(workspace.current().files().keySet()));
  }

  @Test
  void scanReadsNoFileThatLooksUnchanged() {
    start(WakeUpSource.NONE);
    long reads = count(Kind.READ);

    time.pass(POLL.multipliedBy(100));

    assertEquals(reads, count(Kind.READ));
  }

  @Test
  void changeThatKeptSizeAndTimeIsNoticedByTheCompleteReading() throws FileOpsException {
    Workspace workspace = start(WakeUpSource.NONE);
    FileStat before = files.stat(A);
    files.rewriteFile(A, new byte[] {'z'});
    files.setModified(A, before.modified());
    assertEquals(before, files.stat(A));

    time.pass(VERIFY.minus(MOMENT));
    assertEquals("a", text(workspace, A));
    time.pass(MOMENT);
    assertEquals("z", text(workspace, A));
  }

  @Test
  void fileThatChangesWhileItIsReadEndsOnItsLastContent() {
    int[] writes = {0};
    Map<Instant, String> written = new HashMap<>(Map.of(time.now, "a"));
    FaultyFileOps restless =
        new FaultyFileOps(
            files,
            call -> {
              // Longer than all the attempts of one pass; always the same size.
              if (call.path().equals(A)
                  && call.kind() == Kind.READ
                  && writes[0] < FileLoader.ATTEMPTS + 2) {
                time.now = time.now.plusNanos(1);
                written.put(time.now, Integer.toString(writes[0]));
                write(A, Integer.toString(writes[0]++));
              }
              return Action.PASS;
            });
    Workspace workspace =
        new Workspace(restless, settings(ROOT), SyntaxResolver.DEFAULTS, Runnable::run);
    List<FileSnapshot> published = new ArrayList<>();
    workspace.addListener(snapshot -> published.add(snapshot.files().get(A)));
    new ChangeDetector(workspace, Timing.DEFAULT, time, WakeUpSource.NONE).start();

    time.pass(POLL.multipliedBy(2));

    assertEquals("6", text(workspace, A));
    // First without content, then with the last one: never a content with the description of
    // another.
    assertEquals(2, published.size());
    assertEquals(Optional.empty(), published.getFirst().content().fingerprint());
    FileSnapshot last = published.getLast();
    assertEquals("6", written.get(last.stat().orElseThrow().modified()));
  }

  @Test
  void slowScansDoNotPileUp() {
    StepExecutor executor = new StepExecutor();
    Workspace workspace = workspace(executor);
    new ChangeDetector(workspace, Timing.DEFAULT, time, source).start();

    time.pass(POLL.multipliedBy(10));
    for (int i = 0; i < 10; i++) {
      wakeUps.getFirst().run();
      time.pass(WAKE_UP);
    }
    executor.runAll();

    // The one that waited, and one for everything asked since.
    assertEquals(2, count(Kind.LIST));
  }

  @Test
  void failedScanDoesNotEndThePolling() {
    boolean[] broken = {false};
    Workspace workspace =
        workspace(task -> {
          if (broken[0]) {
            throw new RejectedExecutionException();
          }
          task.run();
        });
    new ChangeDetector(workspace, Timing.DEFAULT, time, WakeUpSource.NONE).start();
    write(A, "new");

    broken[0] = true;
    time.pass(POLL);
    assertEquals("a", text(workspace, A));
    broken[0] = false;
    time.pass(POLL);
    assertEquals("new", text(workspace, A));
  }

  @Test
  void closedDetectorLooksNoMore() {
    Workspace workspace = workspace(Runnable::run);
    ChangeDetector detector = new ChangeDetector(workspace, Timing.DEFAULT, time, source);
    detector.start();
    write(A, "new");
    wakeUps.getFirst().run();

    detector.close();
    detector.close();
    wakeUps.getFirst().run();

    assertEquals(List.of(), time.tasks);
    assertEquals(1, stopped);
    time.pass(VERIFY);
    assertEquals("a", text(workspace, A));
    assertThrows(IllegalStateException.class, detector::start);
  }

  @Test
  void detectorClosedDuringScanSchedulesNothing() {
    StepExecutor executor = new StepExecutor();
    ChangeDetector detector = new ChangeDetector(workspace(executor), Timing.DEFAULT, time, source);
    detector.start();

    detector.close();
    executor.runAll();

    assertEquals(List.of(), time.tasks);
  }

  @Test
  void durationsMustBePositive() {
    assertThrows(IllegalArgumentException.class, () -> new Timing(Duration.ZERO, WAKE_UP, VERIFY));
  }

  @Test
  void realFileIsFollowedOnRealThreads(@TempDir Path temporary) throws Exception {
    Path file = temporary.toRealPath().resolve("a.org");
    Files.writeString(file, "old");
    CompletableFuture<Void> loaded = new CompletableFuture<>();
    CompletableFuture<Void> noticed = new CompletableFuture<>();
    try (ExecutorService loaders = Executors.newFixedThreadPool(2);
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor()) {
      Workspace workspace =
          Workspace.open(settings(file.getParent()), SyntaxResolver.DEFAULTS, loaders);
      workspace.addListener(snapshot -> {
        String text =
            snapshot.file(file).flatMap(FileSnapshot::writable).orElseThrow().source().text();
        (text.equals("old") ? loaded : noticed).complete(null);
      });
      Timing fast = new Timing(Duration.ofMillis(5), Duration.ofMillis(1), Duration.ofHours(1));
      try (ChangeDetector detector =
          new ChangeDetector(workspace, fast, Scheduler.on(timer), WakeUpSource.NONE)) {
        detector.start();
        loaded.get(30, TimeUnit.SECONDS);
        // By a rename, so that the listener never sees a file half written.
        Path other = file.resolveSibling("other");
        Files.writeString(other, "new");
        Files.move(other, file, StandardCopyOption.ATOMIC_MOVE);
        noticed.get(30, TimeUnit.SECONDS);
      }
      timer.shutdown();
      assertTrue(timer.awaitTermination(30, TimeUnit.SECONDS));
    }
    assertFalse(noticed.isCompletedExceptionally());
  }
}
