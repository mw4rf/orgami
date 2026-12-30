package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.platform.NativeTrials.Verdict;
import orgami.app.platform.SystemWakeUps.NativeMaker;
import orgami.app.testing.Systems;
import orgami.store.ChangeDetector;
import orgami.store.FileSnapshot;
import orgami.store.Log;
import orgami.store.LogFile;
import orgami.store.Scheduler;
import orgami.store.SyntaxResolver;
import orgami.store.WakeUpSource;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;

class SystemWakeUpsTest {
  /** No look at the files by itself comes within a test: what is noticed was told. */
  private static final Duration NEVER = Duration.ofHours(1);

  private static final String SECRET = "zqx";

  /** A watch that the test makes notice something. */
  private static final class FakeWatch implements FolderWatch {
    private final BlockingQueue<Optional<IOException>> news = new LinkedBlockingQueue<>();
    private final Path root;
    private Optional<IOException> atStart = Optional.empty();
    private final CompletableFuture<Void> waiting = new CompletableFuture<>();
    private volatile boolean closed;

    FakeWatch(Path root) {
      this.root = root;
    }

    @Override
    public void start() throws IOException {
      if (atStart.isPresent()) {
        throw atStart.get();
      }
    }

    @Override
    public boolean await() throws IOException, InterruptedException {
      waiting.complete(null);
      Optional<IOException> next = news.take();
      if (next.isPresent()) {
        throw next.get();
      }
      return !closed;
    }

    @Override
    public void close() {
      closed = true;
      news.add(Optional.empty());
    }
  }

  @TempDir private Path directory;
  private Path root;
  private LogFile log;
  private final List<NativeTrials> allTrials = new ArrayList<>();
  private final CompletableFuture<Void> ready = new CompletableFuture<>();
  private final List<Runnable> stops = Collections.synchronizedList(new ArrayList<>());
  private final BlockingQueue<Boolean> wakeUps = new LinkedBlockingQueue<>();
  private final BlockingQueue<FakeWatch> natives = new LinkedBlockingQueue<>();
  private final BlockingQueue<FakeWatch> javas = new LinkedBlockingQueue<>();
  private Optional<IOException> nativeStart = Optional.empty();
  private Optional<IOException> javaStart = Optional.empty();

  @BeforeEach
  void prepare() throws IOException {
    root = Files.createDirectory(directory.toRealPath().resolve(SECRET));
    log = new LogFile(directory.resolve("logs"));
    Log.sendTo(Optional.of(log));
  }

  @AfterEach
  void close() {
    stops.forEach(Runnable::run);
    allTrials.forEach(NativeTrials::close);
    Log.sendTo(Optional.empty());
    log.close();
    awaitNoThread();
  }

  // --- Support ---------------------------------------------------------------

  private NativeTrials trials() {
    NativeTrials trials = new NativeTrials(directory.resolve("data"), "1.0.0");
    allTrials.add(trials);
    return trials;
  }

  private SystemWakeUps wakeUps(NativeTrials trials) {
    return new SystemWakeUps(
        OperatingSystem.MACOS,
        Optional.of(
            new NativeMaker(
                trials,
                path -> {
                  FakeWatch made = new FakeWatch(path);
                  made.atStart = nativeStart;
                  natives.add(made);
                  return made;
                })),
        this::fakeJava,
        ready);
  }

  private FakeWatch fakeJava(Path path) {
    FakeWatch made = new FakeWatch(path);
    made.atStart = javaStart;
    javas.add(made);
    return made;
  }

  private Runnable watch(SystemWakeUps source, boolean again) {
    Runnable stop = source.source(again).watch(root, () -> wakeUps.add(true)).orElseThrow();
    stops.add(stop);
    return stop;
  }

  private static FakeWatch next(BlockingQueue<FakeWatch> made) throws InterruptedException {
    FakeWatch watch = made.poll(30, TimeUnit.SECONDS);
    assertNotNull(watch, "none was made");
    return watch;
  }

  private void awaitWakeUp() throws InterruptedException {
    assertNotNull(wakeUps.poll(30, TimeUnit.SECONDS), "no wake-up");
  }

  /** Without JavaFX, which nothing here needs. */
  static void waitUntil(String what, BooleanSupplier condition) {
    long end = System.nanoTime() + Duration.ofSeconds(30).toNanos();
    while (!condition.getAsBoolean()) {
      assertTrue(System.nanoTime() < end, () -> "not in time: " + what);
      LockSupport.parkNanos(Duration.ofMillis(5).toNanos());
    }
  }

  private static void awaitNoThread() {
    waitUntil(
        "end",
        () ->
            Thread.getAllStackTraces().keySet().stream()
                .noneMatch(thread -> thread.getName().equals(SystemWakeUps.THREAD)));
  }

  /** What the log says of the folder, which it must not name. */
  private List<String> logged() throws Exception {
    List<String> lines = Log.tail(100).get(30, TimeUnit.SECONDS);
    assertTrue(lines.stream().noneMatch(line -> line.contains(SECRET)));
    return lines.stream().filter(line -> line.contains("of a folder")).toList();
  }

  private static Verdict verdict(NativeTrials trials) throws Exception {
    CompletableFuture<Verdict> verdict = new CompletableFuture<>();
    trials.begin(NativePart.FILE_EVENTS, false, verdict::complete);
    return verdict.get(30, TimeUnit.SECONDS);
  }

  // --- The choice ------------------------------------------------------------

  @Test
  void nativeOneIsTakenWhereThereIsOne() throws Exception {
    ready.complete(null);
    watch(wakeUps(trials()), false);

    FakeWatch made = next(natives);
    awaitWakeUp();
    assertEquals(root, made.root);
    made.news.add(Optional.empty());

    awaitWakeUp();
    assertTrue(javas.isEmpty());
    assertEquals(1, logged().size());
    assertTrue(logged().getFirst().contains("FSEVENTS"));
  }

  @Test
  void javaIsTakenWithoutANativeOne() throws Exception {
    ready.complete(null);
    watch(new SystemWakeUps(OperatingSystem.LINUX, Optional.empty(), this::fakeJava, ready), false);

    FakeWatch made = next(javas);
    awaitWakeUp();
    made.news.add(Optional.empty());

    awaitWakeUp();
    assertTrue(logged().getFirst().contains("WATCH_SERVICE"));
  }

  @Test
  void nothingIsWatchedOnWindows() throws Exception {
    ready.complete(null);
    SystemWakeUps source =
        new SystemWakeUps(OperatingSystem.WINDOWS, Optional.empty(), this::fakeJava, ready);

    assertEquals(Optional.empty(), source.source(true).watch(root, () -> wakeUps.add(true)));

    assertTrue(
        Thread.getAllStackTraces().keySet().stream()
            .noneMatch(thread -> thread.getName().equals(SystemWakeUps.THREAD)));
    assertTrue(javas.isEmpty() && wakeUps.isEmpty());
    assertEquals(1, logged().size());
    assertTrue(logged().getFirst().contains("NOT_ON_THIS_SYSTEM"));
  }

  @Test
  void javaIsTakenAfterANativeOneThatEndedTheApplication() throws Exception {
    // Another process, which did not come to the end.
    assertEquals(Verdict.TRY, verdict(trials()));
    ready.complete(null);
    SystemWakeUps source = wakeUps(trials());

    watch(source, false);
    next(javas);
    assertTrue(natives.isEmpty());

    watch(source, true);
    next(natives);
  }

  /** Until something was noticed, nobody knows whether the call-back works. */
  @Test
  void trialEndsWithTheFirstChangeThatIsNoticed() throws Exception {
    ready.complete(null);
    NativeTrials trials = trials();
    watch(wakeUps(trials), false);
    FakeWatch made = next(natives);
    awaitWakeUp();
    // All that the start had to do is done, on both threads.
    made.waiting.get(30, TimeUnit.SECONDS);
    CompletableFuture<Verdict> after = new CompletableFuture<>();
    trials.begin(NativePart.TRAY, false, after::complete);
    after.get(30, TimeUnit.SECONDS);
    assertEquals(Verdict.ENDED_THE_APPLICATION, verdict(trials()));

    made.news.add(Optional.empty());

    awaitWakeUp();
    Path record = directory.resolve("data").resolve("trial-file-events.toml");
    waitUntil("the record goes", () -> !read(record).contains("version"));
    assertEquals(Verdict.TRY, verdict(trials()));
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      return "version";
    }
  }

  @Test
  void javaIsTakenIfTheNativeOneDoesNotStart() throws Exception {
    nativeStart = Optional.of(new IOException(SECRET));
    ready.complete(null);
    watch(wakeUps(trials()), false);

    FakeWatch failed = next(natives);
    next(javas);
    awaitWakeUp();

    assertTrue(failed.closed);
    assertEquals(2, logged().size());
    assertTrue(logged().getFirst().contains("NOT_STARTED"));
  }

  @Test
  void nativeCodeThatCannotBeLoadedIsAFailureLikeAnother() throws Exception {
    ready.complete(null);
    SystemWakeUps source =
        new SystemWakeUps(
            OperatingSystem.MACOS,
            Optional.of(
                new NativeMaker(
                    trials(),
                    _ -> {
                      throw new UnsatisfiedLinkError();
                    })),
            this::fakeJava,
            ready);

    watch(source, false);

    next(javas);
  }

  @Test
  void nothingIsLeftIfNoneStartsAndTheLogSaysItOnce() throws Exception {
    nativeStart = Optional.of(new IOException());
    javaStart = Optional.of(new IOException());
    ready.complete(null);
    watch(wakeUps(trials()), false);

    FakeWatch failed = next(javas);
    awaitNoThread();

    assertTrue(failed.closed);
    assertTrue(wakeUps.isEmpty());
    assertEquals(2, logged().size());
  }

  @Test
  void oneThatBreaksLeavesTheFieldToTheNext() throws Exception {
    ready.complete(null);
    watch(wakeUps(trials()), false);

    next(natives).news.add(Optional.of(new IOException()));

    next(javas);
    assertTrue(logged().stream().anyMatch(line -> line.contains("BROKEN")));
  }

  @Test
  void folderThatDoesNotExistIsLeftToTheRegularLook() throws Exception {
    Files.delete(root);
    ready.complete(null);
    watch(wakeUps(trials()), false);
    awaitNoThread();

    assertTrue(natives.isEmpty() && javas.isEmpty());
    assertEquals(1, logged().size());
    assertTrue(logged().getFirst().contains("NO_FOLDER"));
  }

  @Test
  void nothingIsMadeBeforeTheWindowIsThere() throws Exception {
    Runnable stop = watch(wakeUps(trials()), false);
    assertFalse(Files.exists(directory.resolve("data")));

    stop.run();

    awaitNoThread();
    assertTrue(natives.isEmpty() && javas.isEmpty());
  }

  @Test
  void stoppingLetsGoOfTheFolderAndTellsNothing() throws Exception {
    ready.complete(null);
    Runnable stop = watch(wakeUps(trials()), false);
    FakeWatch made = next(natives);
    awaitWakeUp();

    stop.run();

    assertTrue(made.closed);
    awaitNoThread();
    assertTrue(wakeUps.isEmpty());
    assertEquals(1, logged().size());
  }

  // --- With the detector, on the real file system ----------------------------

  private static WorkspaceSettings settings(Path root) {
    return new WorkspaceSettings(
        List.of(root), List.of("**/*.org"), List.of("**/.*"), List.of(), 1_000_000);
  }

  private SystemWakeUps ofJava() {
    Systems.needPosix("no watch of folders");
    ready.complete(null);
    return new SystemWakeUps(OperatingSystem.LINUX, Optional.empty(), JavaFolderWatch::new, ready);
  }

  @Test
  void changeIsShownBeforeTheNextRegularLook() throws Exception {
    Files.writeString(root.resolve("a.org"), "* A\n");
    Path added = root.resolve("new").resolve("b.org");
    CompletableFuture<Void> loaded = new CompletableFuture<>();
    CompletableFuture<Void> noticed = new CompletableFuture<>();
    try (ExecutorService loaders = Executors.newFixedThreadPool(2);
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor()) {
      Workspace workspace = Workspace.open(settings(root), SyntaxResolver.DEFAULTS, loaders);
      workspace.addListener(snapshot -> {
        Optional<FileSnapshot> file = snapshot.file(added);
        (file.isPresent() ? noticed : loaded).complete(null);
      });
      ChangeDetector.Timing timing =
          new ChangeDetector.Timing(NEVER, ChangeDetector.Timing.DEFAULT.wakeUp(), NEVER);
      SystemWakeUps source = ofJava();
      // The first one says that the watch has begun. The scan that it asks for would be enough.
      AtomicBoolean begun = new AtomicBoolean();
      WakeUpSource withoutTheFirst =
          (path, wakeUp) ->
              source
                  .source(false)
                  .watch(
                      path,
                      () -> {
                        if (begun.getAndSet(true)) {
                          wakeUp.run();
                        } else {
                          wakeUps.add(true);
                        }
                      });
      try (ChangeDetector detector =
          new ChangeDetector(workspace, timing, Scheduler.on(timer), withoutTheFirst)) {
        detector.start();
        loaded.get(30, TimeUnit.SECONDS);
        awaitWakeUp();
        Files.createDirectory(added.getParent());
        Files.writeString(added, "* B\n");
        noticed.get(60, TimeUnit.SECONDS);
      }
      timer.shutdownNow();
    }
    awaitNoThread();
  }

  /** The scan that a wake-up asks for waits here until the test runs it. */
  @Test
  void floodOfChangesIsOneScan() throws Exception {
    Path file = Files.writeString(root.resolve("a.org"), "* A\n");
    BlockingQueue<Runnable> scans = new LinkedBlockingQueue<>();
    Scheduler scheduler =
        (task, delay) -> {
          if (!delay.equals(NEVER)) {
            scans.add(task);
          }
          return () -> {};
        };
    ChangeDetector.Timing timing = new ChangeDetector.Timing(NEVER, Duration.ofMillis(100), NEVER);
    Workspace workspace = Workspace.open(settings(root), SyntaxResolver.DEFAULTS, Runnable::run);
    // Its own wake-ups go to the detector, which also gets a copy of each here.
    SystemWakeUps source = ofJava();
    try (ChangeDetector detector =
        new ChangeDetector(
            workspace,
            timing,
            scheduler,
            (path, wakeUp) ->
                source
                    .source(false)
                    .watch(
                        path,
                        () -> {
                          wakeUp.run();
                          wakeUps.add(true);
                        }))) {
      detector.start();
      awaitWakeUp();
      for (int number = 0; number < 300; number++) {
        Files.writeString(root.resolve("note-" + number + ".org"), "* N\n");
        Files.writeString(file, "* A " + number + "\n");
      }
      awaitWakeUp();

      assertEquals(1, scans.size());
      scans.remove().run();
      assertEquals(301, workspace.current().files().size());
    }
    awaitNoThread();
  }
}
