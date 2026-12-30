package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.store.Desk.APPLICATION;
import static orgami.store.Desk.FILE;
import static orgami.store.Desk.OLD;
import static orgami.store.Desk.ORG;
import static orgami.store.Desk.OTHER;
import static orgami.store.Desk.addLine;
import static orgami.store.Desk.await;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.store.WriteResult.ChangedOnDisk;
import orgami.store.WriteResult.Refused;
import orgami.store.WriteResult.Written;

/**
 * Windows replaces no file that is open. This program must never be what has it open when it
 * writes, and must still say at once that another program has.
 */
// On a thread of its own: a turn does not end for an interruption, so a defect would hang.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class OrderedFileOpsTest {
  private static final Instant NOW = Instant.parse("2026-01-02T03:04:05Z");
  private static final String NEW = "* One\nbody\nadded\n* Two\nmore\n";
  private static final int WRITES = 300;

  private interface Step {
    void at(FileOps ops) throws FileOpsException;
  }

  /** What another thread than that of the coordinator does with the file. */
  private enum Look {
    READ(ops -> ops.read(FILE)),
    TIME(ops -> FileLook.modified(ops, FILE)),
    CREATED(ops -> FileLook.created(ops, FILE)),
    FOLDERS(ops -> FileLook.foldersIn(ops, ORG)),
    SCAN(ops -> new WorkspaceScanner(ops, Desk.settings()).scan());

    private final Step step;

    Look(Step step) {
      this.step = step;
    }
  }

  private final MemoryFileOps drive = Desk.drive();
  private final WindowsLikeFileOps windows = new WindowsLikeFileOps(drive);
  private final FileTurns turns = new FileTurns();
  private final FileOps ops = new OrderedFileOps(windows, turns);
  private final ExecutorService loads = Executors.newFixedThreadPool(4);
  private final ExecutorService writes = Executors.newSingleThreadExecutor();
  private final ExecutorService others = Executors.newCachedThreadPool();
  private final Workspace workspace =
      new Workspace(ops, Desk.settings(), SyntaxResolver.DEFAULTS, loads);
  private final CountDownLatch opened = new CountDownLatch(1);
  private final CountDownLatch mayClose = new CountDownLatch(1);

  @AfterEach
  void stop() {
    mayClose.countDown();
    others.shutdownNow();
    writes.shutdownNow();
    loads.shutdownNow();
  }

  private WriteCoordinator coordinator() {
    WriteCoordinator coordinator =
        new WriteCoordinator(
            workspace,
            APPLICATION,
            Desk.RETENTION,
            WritePolicy.ALWAYS,
            writes,
            () -> NOW,
            new Desk.Session(1));
    assertEquals(Optional.empty(), await(coordinator.started()).obstacle());
    return coordinator;
  }

  private String text() throws FileOpsException {
    return new String(drive.read(FILE), StandardCharsets.UTF_8);
  }

  /** Has another thread look, and stop while it holds the file open. */
  private Future<?> holdOpen(Path file, Step look) throws InterruptedException {
    Future<?> looking =
        others.submit(() -> {
          Thread self = Thread.currentThread();
          windows.whileOpen =
              path -> {
                if (path.equals(file) && Thread.currentThread() == self) {
                  opened.countDown();
                  try {
                    mayClose.await();
                  } catch (InterruptedException e) {
                    self.interrupt();
                  }
                }
              };
          look.at(ops);
          return null;
        });
    assertTrue(opened.await(30, TimeUnit.SECONDS));
    return looking;
  }

  private static void waitUntil(BooleanSupplier condition) {
    while (!condition.getAsBoolean()) {
      LockSupport.parkNanos(1_000_000);
      assertFalse(Thread.currentThread().isInterrupted(), "waited in vain");
    }
  }

  @ParameterizedTest
  @EnumSource
  void aWriteWaitsForAThreadThatLooksAtTheFile(Look look) throws Exception {
    WriteCoordinator coordinator = coordinator();
    Future<?> looking = holdOpen(FILE, look.step);

    CompletableFuture<WriteResult> write = coordinator.submit(addLine("added"));
    waitUntil(() -> turns.waiting() == 1);
    assertFalse(write.isDone());
    assertEquals(OLD, text());

    mayClose.countDown();
    assertInstanceOf(Written.class, await(write));
    assertEquals(NEW, text());
    looking.get();
    assertEquals(0, windows.refusals.get());
  }

  /** The check that the file is still the same comes after the waiting, not before (SAFETY S7). */
  @Test
  void whatAnotherProgramChangesDuringTheWaitingIsSeen() throws Exception {
    WriteCoordinator coordinator = coordinator();
    holdOpen(FILE, Look.READ.step);
    CompletableFuture<WriteResult> write = coordinator.submit(addLine("added"));
    waitUntil(() -> turns.waiting() == 1);

    String theirs = OLD.replace("body", "BODY");
    drive.putFile(FILE, theirs.getBytes(StandardCharsets.UTF_8));
    mayClose.countDown();

    assertInstanceOf(ChangedOnDisk.class, await(write));
    assertEquals(theirs, text());
  }

  @Test
  void whatAnotherProgramChangesBeforeARenameIsSeen() throws Exception {
    WriteCoordinator coordinator = coordinator();
    await(workspace.refresh());
    Path renamed = ORG.resolve("renamed.org");
    FileOperation rename =
        new FileOperation.MoveFile(FILE, renamed, Fingerprint.of(WriteSequence.bytes(OLD)), false);
    holdOpen(FILE, Look.READ.step);
    CompletableFuture<FileResult> renaming = coordinator.submit(FileCommand.of(rename));
    waitUntil(() -> turns.waiting() == 1);

    String theirs = OLD.replace("body", "BODY");
    drive.putFile(FILE, WriteSequence.bytes(theirs));
    mayClose.countDown();

    assertInstanceOf(
        ChangedOnDisk.class, assertInstanceOf(FileResult.NothingDone.class, await(renaming)).why());
    assertEquals(theirs, text());
    assertFalse(drive.list(ORG).contains(renamed));
  }

  @Test
  void whatAnotherProgramChangesBeforeAnExportIsSeen() throws Exception {
    Path export = ORG.resolve("export.ics");
    byte[] mark = WriteSequence.bytes("THE MARK OF AN EXPORT\n");
    byte[] theirs = WriteSequence.bytes("THE MARK OF AN EXPORT\ntheirs\n");
    drive.putFile(export, mark);
    holdOpen(export, look -> look.read(export));
    Future<ExportFile.Outcome> writing =
        others.submit(() -> new ExportFile(ops, export, mark).write(mark, WorkspaceSnapshot.EMPTY));
    waitUntil(() -> turns.waiting() == 1);

    drive.putFile(export, theirs);
    mayClose.countDown();

    assertEquals(
        new ExportFile.Outcome.Refused(ExportFile.Reason.CHANGED_MEANWHILE), writing.get());
    assertArrayEquals(theirs, drive.read(export));
  }

  /** By itself: not every caller has a turn on what it replaces. */
  @Test
  void aMoveWaitsForAThreadThatLooksAtItsTarget() throws Exception {
    Path temp = ORG.resolve("temp");
    drive.putFile(temp, WriteSequence.bytes(NEW));
    assertWaitsForAReader(() -> ops.move(temp, FILE));
    assertEquals(NEW, text());
  }

  @Test
  void aRenameWaitsForAThreadThatLooksIntoTheFolder() throws Exception {
    Path renamed = ORG.resolveSibling("renamed");
    assertWaitsForAReader(() -> ops.rename(ORG, renamed));
    assertTrue(drive.list(renamed).contains(renamed.resolve(FILE.getFileName())));
  }

  private interface Change {
    void run() throws FileOpsException;
  }

  private void assertWaitsForAReader(Change change) throws Exception {
    holdOpen(FILE, Look.READ.step);
    Future<?> changing =
        others.submit(() -> {
          change.run();
          return null;
        });
    waitUntil(() -> turns.waiting() == 1 || changing.isDone());
    mayClose.countDown();
    changing.get();
    assertEquals(0, windows.refusals.get());
  }

  /** One that is slow to read, on a network for example, must not keep the others from a write. */
  @Test
  void theReadingOfAnotherFileHoldsNothingUp() throws Exception {
    WriteCoordinator coordinator = coordinator();
    holdOpen(OTHER, look -> look.read(OTHER));
    assertInstanceOf(Written.class, await(coordinator.submit(addLine("added"))));
    assertEquals(NEW, text());
  }

  @Test
  void anotherProgramThatHasTheFileOpenIsToldOfAtOnce() throws Exception {
    WriteCoordinator coordinator = coordinator();
    windows.open.add(FILE);

    List<Refusal> reasons =
        assertInstanceOf(Refused.class, await(coordinator.submit(addLine("added")))).reasons();

    assertEquals(1, reasons.size());
    assertEquals(
        Refusal.Step.FILE_IN_USE,
        assertInstanceOf(Refusal.WriteFailed.class, reasons.getFirst()).step());
    assertEquals(1, windows.refusals.get(), "tried again by itself");
    assertEquals(OLD, text());
    assertEquals(0, turns.size());

    windows.open.clear();
    assertInstanceOf(Written.class, await(coordinator.submit(addLine("added"))));
  }

  /**
   * Each write follows the one before at once, while the workspace reads everything all the time.
   */
  @Test
  void manyQuickWritesNeverMeetAReadingOfThisProgram() throws Exception {
    WriteCoordinator coordinator = coordinator();
    await(workspace.refresh());
    Thread writer = writes.submit(Thread::currentThread).get();
    // Long enough for a write to come in between.
    windows.whileOpen =
        path -> {
          if (path.equals(FILE) && Thread.currentThread() != writer) {
            LockSupport.parkNanos(200_000);
          }
        };
    CountDownLatch end = new CountDownLatch(1);
    Future<?> passes =
        whileNot(
            end,
            () -> {
              await(workspace.verify());
              return null;
            });
    Future<?> looks =
        whileNot(
            end,
            () -> {
              for (Look look : Look.values()) {
                look.step.at(ops);
              }
              return null;
            });

    Written last = assertInstanceOf(Written.class, await(coordinator.submit(addLine("added"))));
    for (int i = 1; i < WRITES; i++) {
      WriteResult next = await(coordinator.undo(last.undo()));
      last = assertInstanceOf(Written.class, next, "write " + i);
    }

    end.countDown();
    passes.get();
    looks.get();
    assertEquals(0, windows.refusals.get());
    assertEquals(OLD, text());
  }

  private Future<?> whileNot(CountDownLatch end, Callable<?> step) {
    return others.submit(() -> {
      while (end.getCount() > 0) {
        step.call();
      }
      return null;
    });
  }

  @Test
  void withPosixNothingIsOrdered() {
    assertSame(drive, OrderedFileOps.of(drive));
    assertInstanceOf(OrderedFileOps.class, OrderedFileOps.of(windows));
  }

  // The turns.

  private static final Path IN_FOLDER = ORG.resolve("folder/deep.org");

  private boolean isGranted(Callable<FileOps.Turn> turn) throws Exception {
    int before = turns.size();
    CountDownLatch granted = new CountDownLatch(1);
    others.submit(() -> {
      try (FileOps.Turn _ = turn.call()) {
        granted.countDown();
      }
      return null;
    });
    boolean soon = granted.await(200, TimeUnit.MILLISECONDS);
    if (soon) {
      waitUntil(() -> turns.size() == before);
    }
    return soon;
  }

  @Test
  void aReplacementIsAloneWithItsFileAndWithWhatMayBeIt() throws Exception {
    try (FileOps.Turn _ = turns.alone(FILE)) {
      assertTrue(isGranted(() -> turns.look(Optional.of(OTHER))));
      assertTrue(isGranted(() -> turns.look(Optional.of(ORG))), "the list of its folder");
      assertTrue(isGranted(() -> turns.alone(OTHER)));
      assertFalse(isGranted(() -> turns.look(Optional.of(FILE))));
    }
    waitUntil(() -> turns.size() == 0);
    try (FileOps.Turn _ = turns.alone(FILE)) {
      assertFalse(isGranted(() -> turns.look(Optional.empty())));
    }
    waitUntil(() -> turns.size() == 0);
    try (FileOps.Turn _ = turns.alone(FILE)) {
      assertFalse(isGranted(() -> turns.alone(ORG)), "the rename of its folder");
    }
  }

  @Test
  void aFolderIsRenamedOnceNothingInItIsLookedAt() throws Exception {
    try (FileOps.Turn _ = turns.look(Optional.of(IN_FOLDER))) {
      assertTrue(isGranted(() -> turns.alone(ORG.resolve("fold"))));
      assertTrue(isGranted(() -> turns.look(Optional.of(IN_FOLDER))), "two may look");
      assertFalse(isGranted(() -> turns.alone(ORG.resolve("folder"))));
      assertFalse(isGranted(() -> turns.look(Optional.of(IN_FOLDER))), "before the one that waits");
    }
    waitUntil(() -> turns.size() == 0);
  }

  @Test
  void aThreadWithATurnNeverWaits() {
    try (FileOps.Turn _ = turns.alone(FILE)) {
      try (FileOps.Turn _ = turns.look(Optional.empty())) {
        turns.alone(FILE, OTHER).close();
      }
      assertEquals(1, turns.size());
    }
    assertEquals(0, turns.size());
  }

  @Test
  void anInterruptionIsKeptAndDoesNotEndTheWaiting() throws Exception {
    CountDownLatch free = new CountDownLatch(1);
    CompletableFuture<Boolean> interrupted = new CompletableFuture<>();
    Thread waiting =
        new Thread(() -> {
          try (FileOps.Turn _ = turns.alone(FILE)) {
            interrupted.complete(free.getCount() == 0 && Thread.currentThread().isInterrupted());
          }
        });
    try (FileOps.Turn _ = turns.look(Optional.of(FILE))) {
      waiting.start();
      waitUntil(() -> turns.waiting() == 1);
      waiting.interrupt();
      waiting.join(100);
      assertFalse(interrupted.isDone());
      free.countDown();
    }
    assertTrue(interrupted.get(30, TimeUnit.SECONDS));
  }
}
