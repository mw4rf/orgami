package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.store.Desk.APPLICATION;
import static orgami.store.Desk.FILE;
import static orgami.store.Desk.OLD;
import static orgami.store.Desk.ORG;
import static orgami.store.Desk.OTHER;
import static orgami.store.Desk.OTHER_OLD;
import static orgami.store.Desk.addLine;
import static orgami.store.Desk.await;
import static orgami.store.WriteSequence.bytes;
import static orgami.store.WriteSequence.text;

import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.store.CrashMatrix.Counts;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Call;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.GateTarget.Extent;
import orgami.store.Operation.Outcome;
import orgami.store.PairResult.Done;
import orgami.store.PairResult.HalfDone;
import orgami.store.PairResult.Member;
import orgami.store.PairResult.NothingDone;
import orgami.store.StartUp.Conclusion;
import orgami.store.WriteCoordinator.UndoRefusals;
import orgami.store.WriteResult.ChangedOnDisk;
import orgami.store.WriteResult.Refused;
import orgami.store.WriteResult.ReplacedNotConfirmed;
import orgami.store.WriteResult.Written;

/** What a coordinator does over several files, several writes and several sessions. */
@Timeout(value = 300, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class SessionTest {
  private static final String NEW = "* One\nbody\nadded\n* Two\nmore\n";
  private static final Path CREATED = ORG.resolve("new.org");
  private static final String CREATED_TEXT = "#+title: New\n* First\nbody\n";
  private static final String MOVED = "* Two\nmore\n";

  private final MemoryFileOps memory = Desk.drive();

  private static StartUp start(Desk desk) {
    return await(desk.coordinator.started());
  }

  private static Refusal only(WriteResult result) {
    List<Refusal> reasons = assertInstanceOf(Refused.class, result).reasons();
    assertEquals(1, reasons.size(), reasons::toString);
    return reasons.getFirst();
  }

  private static Written written(WriteResult result) {
    return assertInstanceOf(Written.class, result, result::toString);
  }

  private static List<Conclusion> conclusions(StartUp report) {
    return report.interrupted().stream().map(StartUp.Interrupted::conclusion).toList();
  }

  // Every stop, failure and power loss.

  @Test
  void anyCrashOfAWriteLeavesTheOldOrTheNewContentAndTheJournalSaysWhich() throws FileOpsException {
    Counts counts =
        CrashMatrix.check(
            Desk::drive,
            ops -> new Desk(ops, 1).write(addLine("added")),
            (run, drive, powerLost) -> {
              String content = text(drive, FILE);
              assertTrue(Set.of(OLD, NEW).contains(content), "CORRUPT, neither old nor new");
              if (run.result().isPresent()) {
                switch (run.result().get()) {
                  case Written written -> assertEquals(NEW, content);
                  case Refused refused -> assertEquals(OLD, content);
                  case ReplacedNotConfirmed open -> {}
                  default -> throw new AssertionError("nobody else wrote: " + run.result());
                }
              }
              checkNextSession(drive, FILE, content.equals(NEW));
              assertEquals(content, text(drive, FILE), "changed by the recovery");
              assertEquals(OTHER_OLD, text(drive, OTHER));
              if (content.equals(OLD)) {
                written(new Desk(drive, 3).write(addLine("added")));
                assertEquals(NEW, text(drive, FILE));
              }
            },
            1);
    assertTrue(counts.states() > 500, counts::toString);
  }

  /** The journal agrees with the file, and nothing is left beside it. */
  private static void checkNextSession(MemoryFileOps drive, Path file, boolean isWritten)
      throws FileOpsException {
    StartUp report = start(new Desk(drive, 2));
    assertEquals(Optional.empty(), report.obstacle());
    assertEquals(List.of(), report.problems());
    for (StartUp.Interrupted one : report.interrupted()) {
      assertEquals(isWritten ? Conclusion.WRITTEN : Conclusion.NOT_WRITTEN, one.conclusion());
    }
    assertTrue(drive.list(ORG).stream().noneMatch(TempFileName::matches), "a temp file is left");
    List<Journal.Transaction> history =
        new WriteSequence(drive.copy(), APPLICATION).journal.read().transactions();
    assertEquals(
        isWritten,
        history.stream().anyMatch(one -> one.begin().file().equals(file) && one.committed()));
    assertTrue(history.stream().allMatch(one -> one.completion().isPresent()));
  }

  @Test
  void anyCrashOfACreationLeavesNoFileAnEmptyOneOrTheWholeOne() throws FileOpsException {
    Counts counts =
        CrashMatrix.check(
            Desk::drive,
            ops -> await(new Desk(ops, 1).coordinator.create("new", CREATED, CREATED_TEXT)),
            (run, drive, powerLost) -> {
              boolean exists = drive.list(ORG).contains(CREATED);
              String content = exists ? text(drive, CREATED) : "";
              assertTrue(Set.of("", CREATED_TEXT).contains(content), "cut short");
              if (run.result().isPresent()) {
                switch (run.result().get()) {
                  case Written written -> assertEquals(CREATED_TEXT, content);
                  case Refused refused -> assertEquals("", content);
                  case ReplacedNotConfirmed open -> {}
                  default -> throw new AssertionError("nobody else wrote: " + run.result());
                }
              }
              checkNextSession(drive, CREATED, content.equals(CREATED_TEXT));
              assertEquals(exists, drive.list(ORG).contains(CREATED));
            },
            1);
    assertTrue(counts.states() > 500, counts::toString);
  }

  @Test
  void anyCrashOfAPairLeavesTheTextOnceOrTwiceAndTwiceIsReported() throws FileOpsException {
    Counts counts =
        CrashMatrix.check(
            Desk::drive,
            ops -> await(new Desk(ops, 1).coordinator.submitPair(adding(), removing())),
            (run, drive, powerLost) -> {
              String source = text(drive, FILE);
              String destination = text(drive, OTHER);
              boolean removed = source.equals("* One\nbody\n");
              boolean added = destination.equals(OTHER_OLD + MOVED);
              assertTrue(removed || source.equals(OLD), "the source is neither");
              assertTrue(added || destination.equals(OTHER_OLD), "the destination is neither");
              assertTrue(added || !removed, "LOST");
              if (run.result().isPresent()) {
                switch (run.result().get()) {
                  case Done done -> assertTrue(added && removed);
                  case NothingDone nothing -> assertTrue(!added && !removed);
                  case HalfDone half -> {}
                }
              }
              StartUp report = start(new Desk(drive, 2));
              assertEquals(added && !removed ? 1 : 0, report.halfPairs().size());
              assertEquals(source, text(drive, FILE));
              assertEquals(destination, text(drive, OTHER));
            },
            1);
    assertTrue(counts.states() > 1_000, counts::toString);
  }

  // Start.

  @Test
  void onlyOneInstanceWrites() throws FileOpsException {
    InstanceLock.Processes everybody =
        new InstanceLock.Processes() {
          @Override
          public InstanceLock.Owner self() {
            return new InstanceLock.Owner(8, Optional.empty());
          }

          @Override
          public Optional<InstanceLock.Owner> find(long pid) {
            return Optional.of(new InstanceLock.Owner(pid, Optional.empty()));
          }
        };
    Desk first = new Desk(memory, 1);
    assertEquals(Optional.empty(), start(first).obstacle());
    Desk second = new Desk(memory, 2);
    WriteCoordinator refused =
        new WriteCoordinator(
            second.workspace,
            APPLICATION,
            Desk.RETENTION,
            WritePolicy.ALWAYS,
            Runnable::run,
            WriteSequence.CLOCK,
            everybody);
    // The one of the desk has taken over, for in its world the first has ended.
    Refusal.OtherInstance other = new Refusal.OtherInstance(OptionalLong.of(2));
    assertEquals(Optional.of(other), refused.started().join().obstacle());
    assertEquals(other, only(await(refused.submit(addLine("x")))));
    assertEquals(
        other,
        only(
            assertInstanceOf(NothingDone.class, await(refused.submitPair(adding(), removing())))
                .result()));
    assertEquals(Settled.NOT_RECORDED, refused.settle(UUID.randomUUID()).join());
    assertInstanceOf(Preview.Change.class, refused.dryRun(addLine("x")).join());
    await(refused.shutDown());
    assertEquals(OLD, text(memory, FILE));

    written(second.write(addLine("added")));
    await(second.coordinator.shutDown());
    assertEquals(
        List.of(APPLICATION.resolve("backups"), APPLICATION.resolve("journal")),
        memory.list(APPLICATION));
  }

  @Test
  void applicationDirectoryIsCreatedOrTheWorkspaceIsReadOnly() throws FileOpsException {
    MemoryFileOps drive = new MemoryFileOps(WriteSequence.CLOCK);
    drive.putDirectory(ORG);
    drive.putFile(FILE, bytes(OLD));
    written(new Desk(drive, 1).write(addLine("added")));

    memory.setPermissions(APPLICATION, PosixFilePermissions.fromString("r-x------"));
    Desk desk = new Desk(memory, 1);
    Refusal.WorkspaceReadOnly reason =
        assertInstanceOf(Refusal.WorkspaceReadOnly.class, start(desk).obstacle().orElseThrow());
    assertEquals(Refusal.Part.INSTANCE_LOCK, reason.part());
    assertEquals(reason, only(desk.write(addLine("added"))));
    assertEquals(OLD, text(memory, FILE));
  }

  @Test
  void defectOfTheStartBlocksEveryWrite() throws FileOpsException {
    boolean[] recovering = {false};
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call -> {
              // The first look at the files is that of the recovery.
              if (call.kind() == Kind.LIST && call.path().equals(ORG) && !recovering[0]) {
                recovering[0] = true;
                throw new IllegalStateException("defect");
              }
              return Action.PASS;
            });
    Desk desk = new Desk(ops, 1);
    Refusal defect = new Refusal.Defect("java.lang.IllegalStateException");
    assertEquals(Optional.of(defect), start(desk).obstacle());
    assertEquals(defect, only(desk.write(addLine("added"))));
    assertEquals(OLD, text(memory, FILE));
  }

  @Test
  void defectDuringAWriteIsLeftToTheRecovery() throws FileOpsException {
    for (Kind kind : List.of(Kind.FORCE, Kind.FORCE_DIRECTORY)) {
      MemoryFileOps drive = Desk.drive();
      FaultyFileOps ops =
          new FaultyFileOps(
              drive,
              call -> {
                if (call.kind() == kind && call.path().startsWith(ORG)) {
                  throw new IllegalStateException("defect");
                }
                return Action.PASS;
              });
      WriteResult result = new Desk(ops, 1).write(addLine("added"));
      boolean replaced = kind == Kind.FORCE_DIRECTORY;
      if (replaced) {
        assertInstanceOf(ReplacedNotConfirmed.class, result);
      } else {
        assertInstanceOf(Refusal.Defect.class, only(result));
      }
      checkNextSession(drive, FILE, replaced);
      assertEquals(replaced ? NEW : OLD, text(drive, FILE));
    }
  }

  @Test
  void oldBackupsAreRemovedAfterAWriteOnceADay() throws FileOpsException {
    java.time.Instant[] now = {WriteSequence.CLOCK.instant()};
    Workspace workspace =
        new Workspace(memory, Desk.settings(), SyntaxResolver.DEFAULTS, Runnable::run);
    WriteCoordinator coordinator =
        new WriteCoordinator(
            workspace,
            APPLICATION,
            new Retention(1, 1),
            WritePolicy.ALWAYS,
            Runnable::run,
            () -> now[0],
            new Desk.Session(1));
    BackupVault vault =
        BackupVault.open(new SafetyDirectory(memory, APPLICATION), WriteSequence.CLOCK);
    List<Integer> counts = new ArrayList<>();
    for (int hours : new int[] {0, 1, 1, 100, 1}) {
      now[0] = now[0].plus(java.time.Duration.ofHours(hours));
      written(await(coordinator.submit(addLine(OTHER, text(memory, OTHER), 0, "x"))));
      counts.add(vault.list(OTHER).size());
    }
    assertEquals(List.of(1, 2, 3), counts.subList(0, 3), "none on the same day");
    assertTrue(counts.get(3) < 4, counts::toString);
    assertEquals(counts.get(3) + 1, counts.get(4));
  }

  /** Whatever is submitted passes before the next part of the maintenance. */
  @Test
  void maintenanceLetsWritesPass() throws FileOpsException {
    java.time.Instant[] now = {WriteSequence.CLOCK.instant()};
    StepExecutor executor = new StepExecutor();
    WriteCoordinator coordinator =
        new WriteCoordinator(
            new Workspace(memory, Desk.settings(), SyntaxResolver.DEFAULTS, Runnable::run),
            APPLICATION,
            new Retention(1, 1),
            WritePolicy.ALWAYS,
            executor,
            () -> now[0],
            new Desk.Session(1));
    BackupVault vault =
        BackupVault.open(new SafetyDirectory(memory, APPLICATION), WriteSequence.CLOCK);
    List<Path> files = List.of(FILE, OTHER);
    for (int i = 0; i < 2; i++) {
      for (Path file : files) {
        coordinator.submit(addLine(file, text(memory, file), 0, "x"));
        executor.runAll();
      }
    }
    now[0] = now[0].plus(java.time.Duration.ofDays(3));
    coordinator.submit(addLine(FILE, text(memory, FILE), 0, "x"));
    executor.step();
    // The maintenance is due: its list, one part for each file, and the journal.
    for (int waiting = 4; waiting > 0; waiting--) {
      var write = coordinator.submit(addLine(OTHER, text(memory, OTHER), 0, "x"));
      executor.step();
      written(write.join());
      int before = vault.list(FILE).size() + vault.list(OTHER).size();
      executor.step();
      int after = vault.list(FILE).size() + vault.list(OTHER).size();
      assertEquals(waiting == 3 || waiting == 2, after < before, "part " + waiting);
    }
    assertFalse(executor.step(), "nothing more to do");

    // What is left of it at the end is not done: another instance may write.
    now[0] = now[0].plus(java.time.Duration.ofDays(3));
    coordinator.submit(addLine(FILE, text(memory, FILE), 0, "x"));
    executor.step();
    coordinator.shutDown();
    executor.step();
    assertFalse(executor.step());
  }

  @Test
  void defectOfTheMaintenanceStopsNothing() throws FileOpsException {
    java.time.Instant[] now = {WriteSequence.CLOCK.instant()};
    boolean[] unwell = {false};
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call -> {
              if (unwell[0] && call.kind() == Kind.DELETE && call.path().startsWith(APPLICATION)) {
                throw new IllegalStateException("defect");
              }
              return Action.PASS;
            });
    WriteCoordinator coordinator =
        new WriteCoordinator(
            new Workspace(ops, Desk.settings(), SyntaxResolver.DEFAULTS, Runnable::run),
            APPLICATION,
            new Retention(1, 1),
            WritePolicy.ALWAYS,
            Runnable::run,
            () -> now[0],
            new Desk.Session(1));
    for (int i = 0; i < 2; i++) {
      written(await(coordinator.submit(addLine(OTHER, text(memory, OTHER), 0, "x"))));
    }
    now[0] = now[0].plus(java.time.Duration.ofDays(3));
    unwell[0] = true;
    written(await(coordinator.submit(addLine(OTHER, text(memory, OTHER), 0, "x"))));
    written(await(coordinator.submit(addLine(OTHER, text(memory, OTHER), 0, "x"))));
  }

  /** Neither pruned nor settled: what is on record stays as it is. */
  @Test
  void readOnlyWorkspaceKeepsItsBackups() throws FileOpsException {
    for (int i = 0; i < 2; i++) {
      Desk desk = new Desk(memory, i);
      written(desk.write(addLine(OTHER, text(memory, OTHER), 0, "x")));
      await(desk.coordinator.shutDown());
    }
    Path journal = APPLICATION.resolve("journal");
    memory.setPermissions(journal, PosixFilePermissions.fromString("r-x------"));
    BackupVault vault =
        BackupVault.open(new SafetyDirectory(memory, APPLICATION), WriteSequence.CLOCK);
    List<Backup> before = vault.list(OTHER);
    WriteCoordinator later =
        new WriteCoordinator(
            new Workspace(memory, Desk.settings(), SyntaxResolver.DEFAULTS, Runnable::run),
            APPLICATION,
            new Retention(1, 1),
            WritePolicy.ALWAYS,
            Runnable::run,
            () -> WriteSequence.CLOCK.instant().plus(java.time.Duration.ofDays(9)),
            new Desk.Session(2));
    assertInstanceOf(
        Refusal.WorkspaceReadOnly.class, later.started().join().obstacle().orElseThrow());
    assertEquals(before, vault.list(OTHER));
  }

  @Test
  void foreignChangeIsReportedAtEachStartUntilSettled() throws FileOpsException {
    interrupted(call -> call.kind() == Kind.MOVE && call.path().startsWith(ORG));
    memory.putFile(FILE, bytes("* Foreign\n"));

    for (int session = 2; session < 4; session++) {
      StartUp report = start(new Desk(memory, session));
      assertEquals(List.of(Conclusion.CHANGED_ELSEWHERE), conclusions(report));
      assertEquals(OLD, text(memory, report.interrupted().getFirst().backup().orElseThrow()));
      assertFalse(report.toString().contains("Foreign"));
    }
    Desk desk = new Desk(memory, 4);
    UUID transaction = start(desk).interrupted().getFirst().transaction();
    written(desk.write(addLine(FILE, "* Foreign\n", 0, "x")));
    assertEquals(Settled.RECORDED, desk.coordinator.settle(transaction).join());
    assertEquals(Settled.NOT_OPEN, desk.coordinator.settle(transaction).join());
    assertEquals(List.of(), start(new Desk(memory, 5)).interrupted());
  }

  @Test
  void decisionThatCannotBeRecordedIsNotTaken() throws FileOpsException {
    interrupted(call -> call.kind() == Kind.MOVE && call.path().startsWith(ORG));
    memory.putFile(FILE, bytes("* Foreign\n"));
    Path journal = APPLICATION.resolve("journal");
    memory.setPermissions(journal, PosixFilePermissions.fromString("r-x------"));
    Desk desk = new Desk(memory, 2);
    StartUp report = start(desk);
    assertInstanceOf(Refusal.WorkspaceReadOnly.class, report.obstacle().orElseThrow());
    UUID transaction = report.interrupted().getFirst().transaction();
    List<Path> segments = memory.list(journal);
    assertEquals(Settled.NOT_RECORDED, desk.coordinator.settle(transaction).join());
    assertEquals(segments, memory.list(journal));
  }

  private void interrupted(java.util.function.Predicate<Call> when) {
    FaultyFileOps dying = new FaultyFileOps(memory, FaultyFileOps.when(when, Action.STOP_BEFORE));
    try {
      new Desk(dying, 1).write(addLine("added"));
      throw new AssertionError("not stopped");
    } catch (FaultyFileOps.Stopped e) {
      // As planned.
    }
  }

  @Test
  void whatWasUnderWayIsConcludedBeforeTheFirstWrite() throws FileOpsException {
    interrupted(call -> call.kind() == Kind.FORCE_DIRECTORY && call.path().equals(ORG));
    Desk desk = new Desk(memory, 2);
    written(desk.write(addLine(FILE, NEW, 0, "second")));
    assertEquals(List.of(Conclusion.WRITTEN), conclusions(start(desk)));
  }

  // Creation.

  @Test
  void fileIsCreatedWholeAndPublished() throws FileOpsException {
    Desk desk = new Desk(memory, 1);
    desk.workspace.refresh().join();

    Written written = written(await(desk.coordinator.create("new", CREATED, CREATED_TEXT)));

    assertEquals(CREATED_TEXT, text(memory, CREATED));
    assertEquals(CREATED_TEXT, written.snapshot().writable().orElseThrow().source().text());
    assertTrue(desk.workspace.current().file(CREATED).isPresent());
    assertEquals(
        new Refusal.ByOperation(UndoRefusals.CREATED_FILE),
        only(await(desk.coordinator.undo(written.undo()))));
    written(desk.write(addLine(CREATED, CREATED_TEXT, 0, "more")));
  }

  @Test
  void creationIsRefusedWhereAFileIsOrCannotBe() throws FileOpsException {
    memory.putDirectory(ORG.resolve("closed"));
    memory.setPermissions(ORG.resolve("closed"), PosixFilePermissions.fromString("r-x------"));
    memory.putLink(ORG.resolve("dangling.org"), Path.of("/nowhere").toAbsolutePath());
    Desk desk = new Desk(memory, 1);
    Map<Path, Refusal> cases =
        Map.of(
            FILE,
            Refusal.Plain.FILE_EXISTS,
            ORG.resolve("dangling.org"),
            Refusal.Plain.FILE_EXISTS,
            ORG.resolve("none/a.org"),
            Refusal.Plain.DIRECTORY_NOT_FOUND,
            ORG.resolve("a.txt"),
            Refusal.Plain.NOT_IN_WORKSPACE,
            ORG.resolve("a.org_archive"),
            new Refusal.ReadOnlyFile(new ReadOnlyReason.Archive()),
            ORG.resolve("closed/a.org"),
            new Refusal.ReadOnlyFile(new ReadOnlyReason.WriteProtected()));
    cases.forEach((file, reason) ->
        assertEquals(reason, only(await(desk.coordinator.create("new", file, CREATED_TEXT)))));
    assertEquals(
        new Refusal.ByOperation(WriteCoordinator.NO_FINAL_NEWLINE),
        only(await(desk.coordinator.create("new", CREATED, "no end"))));
    assertEquals(OLD, text(memory, FILE));
    assertEquals(4, memory.list(ORG).size());
  }

  @Test
  void fileThatAnotherProgramCreatesMeanwhileIsKept() throws FileOpsException {
    for (Kind kind : List.of(Kind.CREATE, Kind.FORCE)) {
      MemoryFileOps drive = Desk.drive();
      FaultyFileOps ops =
          new FaultyFileOps(
              drive,
              call -> {
                if (call.kind() == kind && call.path().startsWith(ORG)) {
                  drive.putFile(CREATED, bytes("* Foreign\n"));
                }
                return Action.PASS;
              });
      WriteResult result = await(new Desk(ops, 1).coordinator.create("n", CREATED, CREATED_TEXT));
      if (kind == Kind.CREATE) {
        assertEquals(Refusal.Plain.FILE_EXISTS, only(result));
      } else {
        assertInstanceOf(ChangedOnDisk.class, result);
      }
      assertEquals("* Foreign\n", text(drive, CREATED));
    }
  }

  /** Between the creation of the empty file and the first look at it. */
  @Test
  void fileThatTakesThePlaceOfTheEmptyOneIsKept() throws FileOpsException {
    boolean[] created = {false};
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call -> {
              if (created[0]) {
                created[0] = false;
                memory.putFile(CREATED, bytes("* Foreign\n"));
              }
              created[0] = call.kind() == Kind.CREATE && call.path().equals(CREATED);
              return Action.PASS;
            });
    assertEquals(
        Refusal.Plain.FILE_EXISTS,
        only(await(new Desk(ops, 1).coordinator.create("n", CREATED, CREATED_TEXT))));
    assertEquals("* Foreign\n", text(memory, CREATED));
  }

  @Test
  void creationThatCannotBeginLeavesNoTrace() throws FileOpsException {
    boolean[] unwell = {false};
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call ->
                unwell[0] && call.kind() == Kind.STAT && call.path().equals(CREATED)
                    ? Action.FAIL_WITHOUT_EFFECT
                    : Action.PASS);
    Desk desk = new Desk(ops, 1);
    int before = ops.calls().size();
    assertEquals(
        Refusal.Plain.FILE_EXISTS, only(await(desk.coordinator.create("new", FILE, "* a\n"))));
    unwell[0] = true;
    assertEquals(
        Refusal.Step.LOCATE,
        assertInstanceOf(
                Refusal.WriteFailed.class,
                only(await(desk.coordinator.create("new", CREATED, "* a\n"))))
            .step());
    assertTrue(
        ops.calls().subList(before, ops.calls().size()).stream()
            .noneMatch(call -> call.kind().mutates()));
  }

  @Test
  void emptyFileOfAFailedCreationIsNamedIfItMayBeThere() throws FileOpsException {
    for (Action action : List.of(Action.FAIL_WITHOUT_EFFECT, Action.FAIL_AFTER_EFFECT)) {
      MemoryFileOps drive = Desk.drive();
      FaultyFileOps ops =
          new FaultyFileOps(
              drive,
              FaultyFileOps.when(
                  call -> call.kind() == Kind.CREATE && call.path().equals(CREATED), action));
      Refusal.WriteFailed failed =
          assertInstanceOf(
              Refusal.WriteFailed.class,
              only(await(new Desk(ops, 1).coordinator.create("n", CREATED, "* a\n"))));
      assertEquals(Refusal.Step.CREATE, failed.step());
      assertEquals(
          action == Action.FAIL_AFTER_EFFECT ? Optional.of(CREATED) : Optional.empty(),
          failed.leftover());
    }
  }

  @Test
  void createdFileThatCannotBeLookedAtIsNamed() throws FileOpsException {
    boolean[] created = {false};
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call -> {
              boolean create = call.kind() == Kind.CREATE && call.path().equals(CREATED);
              created[0] |= create;
              return create || created[0] && call.kind() == Kind.STAT
                  ? Action.FAIL_WITHOUT_EFFECT
                  : Action.PASS;
            });
    Refusal.WriteFailed failed =
        assertInstanceOf(
            Refusal.WriteFailed.class,
            only(await(new Desk(ops, 1).coordinator.create("n", CREATED, "* a\n"))));
    assertEquals(Optional.of(CREATED), failed.leftover());
  }

  @Test
  void creationThatFailsLeavesNoFile() throws FileOpsException {
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            FaultyFileOps.when(
                call -> call.kind() == Kind.APPEND && call.path().startsWith(ORG),
                Action.FAIL_WITHOUT_EFFECT));
    Desk desk = new Desk(ops, 1);
    assertInstanceOf(
        Refusal.WriteFailed.class, only(await(desk.coordinator.create("n", CREATED, "* a\n"))));
    assertEquals(List.of(FILE, OTHER), memory.list(ORG));
  }

  // Pairs.

  private static WriteRequest adding() {
    return WriteRequest.wholeFile("refile-add", OTHER, Desk.entry(MOVED));
  }

  private static WriteRequest removing() {
    return WriteRequest.entry(
        "refile-remove", FILE, Desk.ref(OLD, 1), Extent.SUBTREE, Desk.removal());
  }

  @Test
  void pairMovesATextAndCanBeUndone() throws FileOpsException {
    Desk desk = new Desk(memory, 1);
    Done done =
        assertInstanceOf(Done.class, await(desk.coordinator.submitPair(adding(), removing())));
    assertEquals("* One\nbody\n", text(memory, FILE));
    assertEquals(OTHER_OLD + MOVED, text(memory, OTHER));

    Done undone =
        assertInstanceOf(
            Done.class,
            await(desk.coordinator.undoPair(done.first().undo(), done.second().undo())));
    assertEquals(OLD, text(memory, FILE));
    assertEquals(OTHER_OLD, text(memory, OTHER));
    assertEquals(FILE, undone.first().undo().file(), "put back before it is removed");
    assertEquals(List.of(), start(new Desk(memory, 2)).halfPairs());
  }

  /** Hence the rule that an operation is pure ({@link Operation}). */
  @Test
  void secondChangeOfAPairIsPlannedTwiceAndTheFirstOnce() throws FileOpsException {
    List<String> planned = new ArrayList<>();
    WriteRequest first =
        WriteRequest.wholeFile(
            "refile-add",
            OTHER,
            base -> {
              planned.add("first");
              return Desk.entry(MOVED).plan(base);
            });
    WriteRequest second =
        WriteRequest.entry(
            "refile-remove",
            FILE,
            Desk.ref(OLD, 1),
            Extent.SUBTREE,
            base -> {
              planned.add("second");
              return Desk.removal().plan(base);
            });
    Desk desk = new Desk(memory, 1);
    assertInstanceOf(Done.class, await(desk.coordinator.submitPair(first, second)));
    assertEquals(List.of("second", "first", "second"), planned);
  }

  @Test
  void obstacleToEitherChangeStopsBoth() throws FileOpsException {
    Desk desk = new Desk(memory, 1);
    WriteRequest nothing = WriteRequest.wholeFile("nothing", OTHER, base -> new Outcome.NoChange());
    WriteRequest refused = WriteRequest.wholeFile("no", FILE, base -> new Outcome.Refused("no"));

    assertEquals(
        Member.SECOND,
        assertInstanceOf(NothingDone.class, await(desk.coordinator.submitPair(adding(), refused)))
            .cause());
    WriteRequest defect =
        WriteRequest.wholeFile(
            "defect",
            FILE,
            base -> {
              throw new IllegalStateException();
            });
    NothingDone broken =
        assertInstanceOf(NothingDone.class, await(desk.coordinator.submitPair(adding(), defect)));
    assertEquals(Member.SECOND, broken.cause());
    // Otherwise the text would be removed without having been added.
    assertEquals(
        Member.FIRST,
        assertInstanceOf(NothingDone.class, await(desk.coordinator.submitPair(nothing, removing())))
            .cause());
    assertEquals(
        Refusal.Plain.PAIR_ON_ONE_FILE,
        only(
            assertInstanceOf(
                    NothingDone.class, await(desk.coordinator.submitPair(removing(), removing())))
                .result()));
    assertEquals(OLD, text(memory, FILE));
    assertEquals(OTHER_OLD, text(memory, OTHER));
  }

  @Test
  void failureBetweenTheTwoIsReportedUntilSettled() throws FileOpsException {
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            FaultyFileOps.when(
                call -> call.kind() == Kind.MOVE && call.paths().contains(FILE),
                Action.FAIL_WITHOUT_EFFECT));
    HalfDone half =
        assertInstanceOf(
            HalfDone.class, await(new Desk(ops, 1).coordinator.submitPair(adding(), removing())));
    assertInstanceOf(Written.class, half.first());
    assertInstanceOf(Refused.class, half.second().orElseThrow());
    assertEquals(OLD, text(memory, FILE));
    assertEquals(OTHER_OLD + MOVED, text(memory, OTHER));

    Desk desk = new Desk(memory, 2);
    StartUp.HalfPair reported = start(desk).halfPairs().getFirst();
    assertEquals(half.pair(), reported.pair());
    assertEquals(OTHER, reported.first());
    assertEquals(FILE, reported.second());
    assertEquals(Settled.NOT_OPEN, desk.coordinator.settle(UUID.randomUUID()).join());
    assertEquals(Settled.RECORDED, desk.coordinator.settle(half.pair()).join());
    assertEquals(List.of(), start(new Desk(memory, 3)).halfPairs());
  }

  /** Without a restart: it is told before the result, and ended by the user or by the undo. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aHalfDonePairIsToldAtOnceUntilItEnds(boolean undone) throws FileOpsException {
    AtomicReference<Path> refused = new AtomicReference<>();
    Desk desk = new Desk(new FaultyFileOps(memory, refusing(refused)), 1);
    start(desk);
    List<OpenCases> told = new ArrayList<>();
    desk.coordinator.setOnOpenCases(told::add);
    Written other = written(desk.write(addLine("x")));
    written(await(desk.coordinator.undo(other.undo())));
    assertEquals(List.of(), told, "nothing is open");
    refused.set(FILE);
    HalfDone half =
        assertInstanceOf(HalfDone.class, await(desk.coordinator.submitPair(adding(), removing())));
    assertEquals(1, told.size());
    assertEquals(half.pair(), told.getFirst().halfPairs().getFirst().pair());

    if (undone) {
      UndoToken first = assertInstanceOf(Written.class, half.first()).undo();
      written(await(desk.coordinator.undo(first)));
    } else {
      assertEquals(Settled.RECORDED, await(desk.coordinator.settle(half.pair())));
    }
    assertEquals(2, told.size());
    assertEquals(OpenCases.NONE, told.getLast());
    assertEquals(List.of(), start(new Desk(memory, 2)).halfPairs());
  }

  private static FaultyFileOps.Script refusing(AtomicReference<Path> file) {
    return call ->
        call.kind() == Kind.MOVE && file.get() != null && call.paths().contains(file.get())
            ? Action.FAIL_WITHOUT_EFFECT
            : Action.PASS;
  }

  /** The text is back where it was, and not removed yet from where it went. */
  @Test
  void aPairThatIsHalfUndoneEndsWithTheRestOfIt() throws FileOpsException {
    AtomicReference<Path> refused = new AtomicReference<>();
    Desk desk = new Desk(new FaultyFileOps(memory, refusing(refused)), 1);
    start(desk);
    List<OpenCases> told = new ArrayList<>();
    desk.coordinator.setOnOpenCases(told::add);
    Done done =
        assertInstanceOf(Done.class, await(desk.coordinator.submitPair(adding(), removing())));
    refused.set(OTHER);
    assertInstanceOf(
        HalfDone.class,
        await(desk.coordinator.undoPair(done.first().undo(), done.second().undo())));
    assertEquals(1, told.getLast().halfPairs().size());

    refused.set(null);
    written(await(desk.coordinator.undo(done.first().undo())));
    assertEquals(OpenCases.NONE, told.getLast());
    assertEquals(OLD, text(memory, FILE));
    assertEquals(OTHER_OLD, text(memory, OTHER));
    assertEquals(List.of(), start(new Desk(memory, 2)).halfPairs());
  }

  @Test
  void archiveIsWrittenByTheArchiveOperationOnly() throws FileOpsException {
    Path archive = ORG.resolve("notes.org_archive");
    Desk desk = new Desk(memory, 1);
    WriteRequest into =
        new WriteRequest(
            "archive-add", archive, new WriteTarget.NewFile(true), Desk.entry(MOVED), false);
    Done done = assertInstanceOf(Done.class, await(desk.coordinator.submitPair(into, removing())));
    assertEquals(MOVED, text(memory, archive));
    assertEquals(List.of(new ReadOnlyReason.Archive()), done.first().snapshot().readOnlyReasons());

    WriteRequest more =
        new WriteRequest(
            "archive-add",
            archive,
            new WriteTarget.WholeFile(true),
            Desk.entry("* Three\n"),
            false);
    Written written = written(desk.write(more));
    assertEquals(MOVED + "* Three\n", text(memory, archive));
    written(await(desk.coordinator.undo(written.undo())));
    assertEquals(MOVED, text(memory, archive));

    memory.setPermissions(archive, PosixFilePermissions.fromString("r--------"));
    assertEquals(
        new Refusal.ReadOnlyFile(new ReadOnlyReason.WriteProtected()),
        only(desk.write(more)),
        "every other reason holds");
  }

  // Undo.

  @Test
  void undoGivesBackTheBytesAndCanBeUndone() throws FileOpsException {
    for (String before :
        List.of(
            OLD,
            "\uFEFFintro é\n* One\n** Sub\n* Two\n",
            "* One\r\n* Two\r\n",
            "* One\n#+begin_src\n* no\n#+end_src\n* One\n")) {
      memory.putFile(FILE, bytes(before));
      Desk desk = new Desk(memory, 1);
      String line = before.contains("\r") ? "added 😀\r" : "added 😀";
      Written written = written(desk.write(addLine(FILE, before, 0, line)));
      String after = text(memory, FILE);

      Written undone = written(await(desk.coordinator.undo(written.undo())));
      assertEquals(before, text(memory, FILE));
      Written redone = written(await(desk.coordinator.undo(undone.undo())));
      assertEquals(after, text(memory, FILE));
      written(await(desk.coordinator.undo(redone.undo())));
      assertEquals(before, text(memory, FILE));
      await(desk.coordinator.shutDown());
    }
  }

  @Test
  void undoTakesAwayTheFinalNewlineThatTheWriteAdded() throws FileOpsException {
    memory.putFile(FILE, bytes("* One\nbody"));
    Desk desk = new Desk(memory, 1);
    Written written =
        written(
            await(
                desk.coordinator.submit(
                    WriteRequest.wholeFile(
                        "complete",
                        FILE,
                        base -> {
                          int end = base.text().source().length();
                          return new Outcome.Change(
                              new orgami.orgcore.edit.EditPlan(
                                  List.of(orgami.orgcore.edit.TextEdit.insert(end, "\n")),
                                  List.of(orgami.orgcore.edit.Region.endOfFile(end)),
                                  orgami.orgcore.edit.StructuralDelta.of(
                                      orgami.orgcore.edit.FinalNewline.ADDED)));
                        }))));
    assertEquals("* One\nbody\n", text(memory, FILE));
    written(await(desk.coordinator.undo(written.undo())));
    assertEquals("* One\nbody", text(memory, FILE));
  }

  /**
   * A known limit: the only line that ended otherwise was removed, and the gate (G5) lets no write
   * make a file of one line ending a file of two. The file stays as it is, with its backup.
   */
  @Test
  void undoThatWouldMixLineEndingsAgainIsRefusedByTheGate() throws FileOpsException {
    String mixed = "* One\n* Two\r\n";
    memory.putFile(FILE, bytes(mixed));
    Desk desk = new Desk(memory, 1);
    Written written =
        written(
            desk.write(
                WriteRequest.entry(
                    "remove", FILE, Desk.ref(mixed, 1), Extent.SUBTREE, Desk.removal())));
    assertEquals("* One\n", text(memory, FILE));

    Refusal.ByGate refused =
        assertInstanceOf(Refusal.ByGate.class, only(await(desk.coordinator.undo(written.undo()))));
    assertEquals(GateFailure.Reason.LINE_ENDING_STYLE, refused.failure().reason());
    assertEquals("* One\n", text(memory, FILE));
  }

  @Test
  void undoWorksInTheNextSessionInReverseOrder() throws FileOpsException {
    Desk desk = new Desk(memory, 1);
    Written first = written(desk.write(addLine("first")));
    Written second = written(desk.write(addLine(FILE, "* One\nbody\nfirst\n", 0, "second")));
    await(desk.coordinator.shutDown());

    Desk next = new Desk(memory, 2);
    assertEquals(
        new Refusal.ByOperation(UndoRefusals.CHANGED_SINCE),
        only(await(next.coordinator.undo(first.undo()))));
    written(await(next.coordinator.undo(second.undo())));
    written(await(next.coordinator.undo(first.undo())));
    assertEquals(OLD, text(memory, FILE));
  }

  @Test
  void undoIsRefusedWhenItCannotBeExact() throws FileOpsException {
    Desk desk = new Desk(memory, 1);
    Written written = written(desk.write(addLine("added")));
    memory.putFile(FILE, bytes(NEW + "* Foreign\n"));
    assertEquals(
        new Refusal.ByOperation(UndoRefusals.CHANGED_SINCE),
        only(await(desk.coordinator.undo(written.undo()))));
    assertEquals(NEW + "* Foreign\n", text(memory, FILE));

    UUID transaction = written.undo().transaction();
    for (UndoToken wrong :
        List.of(new UndoToken(UUID.randomUUID(), FILE), new UndoToken(transaction, OTHER))) {
      assertEquals(
          new Refusal.ByOperation(UndoRefusals.UNKNOWN), only(await(desk.coordinator.undo(wrong))));
    }
  }

  // Retention.

  @Test
  void journalKeepsWhatIsRecentOrUnfinished() throws FileOpsException {
    List<Path> segments = new ArrayList<>();
    Path root = APPLICATION.resolve("journal");
    int day = 24 * 60;
    // The number of the session is its time in minutes.
    for (int session : new int[] {1, 20 * day, 40 * day}) {
      Desk desk = new Desk(memory, session);
      written(desk.write(addLine(OTHER, text(memory, OTHER), 0, "x")));
      await(desk.coordinator.shutDown());
      segments = memory.list(root);
    }
    assertEquals(
        List.of(root.resolve("0000000002.journal"), root.resolve("0000000003.journal")), segments);

    // An unfinished transaction keeps its segment and all after it.
    MemoryFileOps drive = Desk.drive();
    FaultyFileOps dying =
        new FaultyFileOps(
            drive,
            FaultyFileOps.when(
                call -> call.kind() == Kind.MOVE && call.path().startsWith(ORG),
                Action.STOP_BEFORE));
    try {
      new Desk(dying, 1).write(addLine("added"));
    } catch (FaultyFileOps.Stopped e) {
      drive.putFile(FILE, bytes("* Foreign\n"));
    }
    for (int session : new int[] {100 * day, 200 * day}) {
      Desk desk = new Desk(drive, session);
      assertEquals(List.of(Conclusion.CHANGED_ELSEWHERE), conclusions(start(desk)));
      written(desk.write(addLine(OTHER, text(drive, OTHER), 0, "x")));
    }
    assertEquals(3, drive.list(root).size());
  }

  @Test
  void journalGivesWayBeyondItsSize() throws FileOpsException {
    SafetyDirectory directory = new SafetyDirectory(memory, APPLICATION);
    BackupVault vault = BackupVault.open(directory, WriteSequence.CLOCK);
    Journal journal = Journal.open(directory, WriteSequence.CLOCK, 1);
    for (int i = 0; i < 6; i++) {
      Backup backup = assertInstanceOf(Backup.class, vault.store(FILE, bytes("a")));
      Journal.Started started =
          assertInstanceOf(
              Journal.Started.class,
              journal.begin(
                  FILE, backup, "test", bytes("b"), List.of(new ByteEdit(0, 1, bytes("a")))));
      journal.commit(started.transaction());
    }
    Path root = APPLICATION.resolve("journal");
    int size = 0;
    for (Path segment : memory.list(root)) {
      size += (int) memory.stat(segment).size();
    }
    assertEquals(12, memory.list(root).size());
    java.time.Instant never = java.time.Instant.EPOCH;
    assertEquals(new Journal.Pruned(0, List.of()), journal.prune(never, size));
    assertEquals(new Journal.Pruned(1, List.of()), journal.prune(never, size - 1));
    // A completion alone says nothing, and nothing looks unfinished.
    assertEquals(5, journal.read().transactions().size());
    assertTrue(journal.read().transactions().stream().allMatch(Journal.Transaction::committed));
    assertEquals(new Journal.Pruned(10, List.of()), journal.prune(never, 0));
    assertEquals(1, memory.list(root).size());
  }

  /** What the user is still told of keeps its record, and all that is after it. */
  @Test
  void whatIsLeftOpenKeepsTheJournalUntilItIsSettled() throws FileOpsException {
    SafetyDirectory directory = new SafetyDirectory(memory, APPLICATION);
    BackupVault vault = BackupVault.open(directory, WriteSequence.CLOCK);
    Journal journal = Journal.open(directory, WriteSequence.CLOCK, 1);
    List<UUID> transactions = new ArrayList<>();
    for (Path file : List.of(OTHER, FILE, OTHER, OTHER)) {
      Backup backup = assertInstanceOf(Backup.class, vault.store(file, bytes("a")));
      UUID transaction =
          assertInstanceOf(
                  Journal.Started.class,
                  journal.begin(
                      file, backup, "test", bytes("b"), List.of(new ByteEdit(0, 1, bytes("a")))))
              .transaction();
      transactions.add(transaction);
      if (file.equals(FILE)) {
        journal.leaveOpen(transaction);
      } else {
        journal.commit(transaction);
      }
    }
    java.time.Instant later = WriteSequence.CLOCK.instant().plusSeconds(1);
    assertEquals(new Journal.Pruned(2, List.of()), journal.prune(later, Long.MAX_VALUE));
    assertEquals(new Journal.Pruned(0, List.of()), journal.prune(later, 0));
    assertEquals(Optional.empty(), journal.abort(transactions.get(1)));
    assertEquals(new Journal.Pruned(5, List.of()), journal.prune(later, Long.MAX_VALUE));
  }

  @Test
  void oldBackupsAreRemovedAtTheStart() throws FileOpsException {
    MemoryFileOps drive = Desk.drive();
    Retention short1 = new Retention(1, 1);
    int day = 24 * 60;
    for (int session : new int[] {1, 2, 10 * day}) {
      Workspace workspace =
          new Workspace(drive, Desk.settings(), SyntaxResolver.DEFAULTS, Runnable::run);
      java.time.Instant now =
          WriteSequence.CLOCK.instant().plus(java.time.Duration.ofMinutes(session));
      WriteCoordinator coordinator =
          new WriteCoordinator(
              workspace,
              APPLICATION,
              short1,
              WritePolicy.ALWAYS,
              Runnable::run,
              () -> now,
              new Desk.Session(session));
      written(await(coordinator.submit(addLine(OTHER, text(drive, OTHER), 0, "x"))));
      await(coordinator.shutDown());
    }
    BackupVault vault =
        BackupVault.open(new SafetyDirectory(drive, APPLICATION), WriteSequence.CLOCK);
    assertEquals(2, vault.list(OTHER).size(), "the newest of the old ones, and the last");
  }
}
