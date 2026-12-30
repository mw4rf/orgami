package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.store.Desk.APPLICATION;
import static orgami.store.Desk.FILE;
import static orgami.store.Desk.OLD;
import static orgami.store.Desk.ORG;
import static orgami.store.Desk.OTHER;
import static orgami.store.Desk.OTHER_OLD;
import static orgami.store.Desk.addLine;
import static orgami.store.Desk.await;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.store.ExportFile.Outcome;
import orgami.store.ExportFile.Reason;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.WriteResult.ChangedOnDisk;
import orgami.store.WriteResult.Refused;
import orgami.store.WriteResult.Written;

/** What holds of plan/SAFETY.md without POSIX permissions, on {@link WindowsLikeFileOps}. */
class WindowsLikeTest {
  private static final String NEW = "* One\nbody\nadded\n* Two\nmore\n";
  private static final Instant TIME = Instant.parse("2026-01-01T00:00:00Z");

  private final MemoryFileOps drive = drive();
  private final WindowsLikeFileOps ops = new WindowsLikeFileOps(drive);

  private static MemoryFileOps drive() {
    return Desk.drive();
  }

  private static String text(FileOps ops, Path file) throws FileOpsException {
    return new String(ops.read(file), StandardCharsets.UTF_8);
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private static Refusal only(WriteResult result) {
    List<Refusal> reasons = assertInstanceOf(Refused.class, result, result::toString).reasons();
    assertEquals(1, reasons.size(), reasons::toString);
    return reasons.getFirst();
  }

  private void assertNoTempFile() throws FileOpsException {
    assertTrue(drive.list(ORG).stream().noneMatch(TempFileName::matches), "a temp file is left");
  }

  @Test
  void whatIsMissingDependsOnTheSystemAndOnTheVolume() {
    assertEquals(Set.of(), Guarantee.missing(drive, List.of(ORG)));
    assertEquals(
        Set.of(Guarantee.WRITE_SURVIVES_POWER_CUT, Guarantee.FILE_IDENTITY),
        Guarantee.missing(ops, List.of(ORG)));
    ops.hasAccessLists = false;
    assertEquals(EnumSet.allOf(Guarantee.class), Guarantee.missing(ops, List.of(ORG)));
  }

  @Test
  void aWriteIsConfirmedAndUndoneAndTheNextSessionFindsNothingToSay() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    Written written = assertInstanceOf(Written.class, desk.write(addLine("added")));
    assertEquals(NEW, text(drive, FILE));

    assertInstanceOf(Written.class, await(desk.coordinator.undo(written.undo())));
    assertEquals(OLD, text(drive, FILE));
    await(desk.coordinator.shutDown());

    StartUp next = await(new Desk(ops, 2).coordinator.started());
    assertEquals(Optional.empty(), next.obstacle());
    assertEquals(List.of(), next.problems());
    assertEquals(List.of(), next.interrupted());
    assertNoTempFile();
  }

  /** {@code :store:testIgnoringCase} runs it with paths that are equal, as on Windows. */
  @Test
  void theLetterCaseOfAFileAndOfAFolderIsChangedAndUndone() throws FileOpsException {
    Path folder = ORG.resolve("sub");
    drive.putDirectory(folder);
    drive.putFile(folder.resolve("deep.org"), bytes(OLD));
    Desk desk = new Desk(ops, 1);
    await(desk.workspace.refresh());
    List<String> before = names();

    List<FileUndo> undos = new ArrayList<>();
    for (FileOperation operation :
        List.of(
            new FileOperation.MoveFile(
                FILE, ORG.resolve("NOTES.org"), Fingerprint.of(bytes(OLD)), false),
            FileOperation.moveFolder(desk.workspace.current(), folder, ORG.resolve("SUB")))) {
      FileResult result = await(desk.coordinator.submit(FileCommand.of(operation)));
      undos.add(assertInstanceOf(FileResult.Done.class, result, result::toString).undo());
    }
    assertEquals(List.of("NOTES.org", "SUB", "other.org"), names());
    assertEquals(OLD, text(drive, ORG.resolve("SUB").resolve("deep.org")));

    for (FileUndo undo : undos.reversed()) {
      assertInstanceOf(FileResult.Done.class, await(desk.coordinator.undo(undo)));
    }
    assertEquals(before, names());
  }

  private List<String> names() throws FileOpsException {
    return drive.list(ORG).stream().map(path -> path.getFileName().toString()).sorted().toList();
  }

  // Replacing (S8) and flushing (S9).

  /** The weaker promise: old or new and whole, but a confirmed write may be gone. */
  @Test
  void anyCrashOfAReplacementLeavesTheOldOrTheNewContentWhole() throws FileOpsException {
    Set<String> foundAfterConfirmation = new HashSet<>();
    CrashMatrix.check(
        WindowsLikeTest::drive,
        ops -> {
          var prepared = new AtomicReplace(new WindowsLikeFileOps(ops)).prepare(FILE, bytes(NEW));
          return prepared instanceof AtomicReplace.Prepared ready
              ? ready.commit()
              : (ReplaceOutcome.NotReplaced) prepared;
        },
        (run, drive, powerLost) -> {
          String found = text(drive, FILE);
          assertTrue(Set.of(OLD, NEW).contains(found), "CORRUPT, neither old nor new");
          if (run.result().orElse(null) instanceof ReplaceOutcome.Replaced) {
            if (powerLost) {
              foundAfterConfirmation.add(found);
            } else {
              assertEquals(NEW, found);
            }
          }
        },
        2);
    assertEquals(Set.of(OLD, NEW), foundAfterConfirmation);
  }

  @Test
  void anyStopOfAWriteIsConcludedByTheNextSession() throws FileOpsException {
    CrashMatrix.check(
        WindowsLikeTest::drive,
        ops -> new Desk(new WindowsLikeFileOps(ops), 1).write(addLine("added")),
        (run, drive, powerLost) -> {
          String found = text(drive, FILE);
          assertTrue(Set.of(OLD, NEW).contains(found), "CORRUPT, neither old nor new");
          assertEquals(OTHER_OLD, text(drive, OTHER));
          Desk next = new Desk(new WindowsLikeFileOps(drive), 2);
          assertEquals(Optional.empty(), await(next.coordinator.started()).obstacle());
          assertEquals(found, text(drive, FILE), "changed by the recovery");
          if (found.equals(OLD)) {
            assertInstanceOf(Written.class, next.write(addLine("added")));
          }
          assertEquals(NEW, text(drive, FILE));
        },
        1);
  }

  @Test
  void aFileThatAnotherProgramHoldsOpenIsRefusedOnceAndStays() throws FileOpsException {
    FaultyFileOps counted = new FaultyFileOps(drive, _ -> FaultyFileOps.Action.PASS);
    WindowsLikeFileOps ops = new WindowsLikeFileOps(counted);
    Desk desk = new Desk(ops, 1);
    ops.open.add(FILE);

    Refusal.WriteFailed failed =
        assertInstanceOf(Refusal.WriteFailed.class, only(desk.write(addLine("added"))));

    assertEquals(Refusal.Step.FILE_IN_USE, failed.step());
    assertEquals(Optional.empty(), failed.leftover());
    assertEquals(OLD, text(drive, FILE));
    assertNoTempFile();
    assertEquals(
        1,
        counted.calls().stream()
            .filter(call -> call.kind() == Kind.APPEND && TempFileName.matches(call.path()))
            .filter(call -> call.path().startsWith(ORG))
            .count(),
        "tried again by itself");

    ops.open.clear();
    assertInstanceOf(Written.class, desk.write(addLine("added")));
    assertEquals(NEW, text(drive, FILE));
  }

  /** The copy is there already when the original turns out to be in use: it goes again. */
  @Test
  void aFolderWithAFileInUseStaysWholeOnOneVolume() throws FileOpsException {
    Path folder = ORG.resolve("box");
    Path picture = folder.resolve("a.png");
    drive.putFile(picture, WriteSequence.bytes("png"));
    drive.putVolume(APPLICATION);
    WindowsLikeFileOps ops = new WindowsLikeFileOps(drive);
    Desk desk = new Desk(ops, 1);
    ops.open.add(picture);
    FileCommand command =
        FileCommand.of(new FileOperation.TrashFolder(folder, java.util.Map.of(), false));

    FileResult.NothingDone nothing =
        assertInstanceOf(FileResult.NothingDone.class, await(desk.coordinator.submit(command)));
    Refusal.WriteFailed failed =
        assertInstanceOf(
            Refusal.WriteFailed.class,
            assertInstanceOf(Refused.class, nothing.why()).reasons().getFirst());
    assertEquals(Refusal.Step.FILE_IN_USE, failed.step());
    assertEquals("png", text(drive, picture));
    assertNoTempFile();
    assertEquals(
        List.of(),
        assertInstanceOf(TrashList.Found.class, await(desk.coordinator.trash())).files());

    ops.open.clear();
    assertInstanceOf(FileResult.Done.class, await(desk.coordinator.submit(command)));
    assertTrue(!drive.list(ORG).contains(folder));
  }

  @Test
  void aReadOnlyFileIsNotReplaced() throws FileOpsException {
    drive.setPermissions(FILE, PosixFilePermissions.fromString("r--r--r--"));

    Refusal refusal = only(new Desk(ops, 1).write(addLine("added")));

    assertEquals(new Refusal.ReadOnlyFile(new ReadOnlyReason.WriteProtected()), refusal);
    assertEquals(OLD, text(drive, FILE));
  }

  // Who may read and write a file.

  private static final List<AclEntry> OWN =
      List.of(
          MemoryAccess.allow(MemoryAccess.USER, AclEntryPermission.values()),
          MemoryAccess.allow(MemoryAccess.TEAM, AclEntryPermission.READ_DATA));

  /** The temp file has the list before it has a byte. */
  @Test
  void theOwnAccessListAndTheOwnerOfAFileSurviveAWriteAndItsUndo() throws Exception {
    WindowsLikeFileOps[] ops = {null};
    int[] appended = {0};
    ops[0] =
        new WindowsLikeFileOps(
            new FaultyFileOps(
                drive,
                call -> {
                  if (call.kind() == Kind.APPEND && isTempFileOfOrg(call.path())) {
                    assertEquals(OWN, ops[0].access(call.path()).getAcl());
                    appended[0]++;
                  }
                  return FaultyFileOps.Action.PASS;
                }));
    ops[0].access(FILE).setAcl(OWN);
    ops[0].access(FILE).setOwner(MemoryAccess.TEAM);
    Desk desk = new Desk(ops[0], 1);

    Written written = assertInstanceOf(Written.class, desk.write(addLine("added")));
    assertEquals(NEW, text(drive, FILE));
    assertEquals(OWN, ops[0].access(FILE).getAcl());
    assertEquals(MemoryAccess.TEAM, ops[0].access(FILE).getOwner());

    assertInstanceOf(Written.class, await(desk.coordinator.undo(written.undo())));
    assertEquals(OLD, text(drive, FILE));
    assertEquals(OWN, ops[0].access(FILE).getAcl());
    assertEquals(MemoryAccess.TEAM, ops[0].access(FILE).getOwner());
    assertEquals(2, appended[0]);
  }

  @Test
  void aFileWithTheListOfItsFolderGoesOnFollowingIt() {
    assertInstanceOf(Written.class, new Desk(ops, 1).write(addLine("added")));
    assertEquals(WindowsLikeFileOps.HANDED_ON, ops.access(FILE).getAcl());
    assertEquals(0, ops.access(FILE).changes);
  }

  @ParameterizedTest
  @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "OBEYS")
  void aFileWhoseAccessCannotBeKeptIsNotWritten(MemoryAccess.Habit habit) throws Exception {
    MemoryAccess before = ops.access(FILE);
    before.setAcl(OWN);
    if (habit == MemoryAccess.Habit.REFUSES_OWNERS) {
      before.setOwner(MemoryAccess.TEAM);
    }
    ops.habitOf = path -> isTempFileOfOrg(path) ? habit : MemoryAccess.Habit.OBEYS;

    Refusal.WriteFailed failed =
        assertInstanceOf(Refusal.WriteFailed.class, only(new Desk(ops, 1).write(addLine("added"))));

    assertEquals(Refusal.Step.WRITE_TEMP, failed.step());
    assertEquals(Optional.empty(), failed.leftover());
    assertEquals(OLD, text(drive, FILE));
    assertSame(before, ops.access(FILE));
    assertEquals(OWN, before.getAcl());
    assertNoTempFile();
  }

  @Test
  void whatOrgamiKeepsIsForItsOwnerOnly() throws FileOpsException {
    assertInstanceOf(Written.class, new Desk(ops, 1).write(addLine("added")));

    Deque<Path> open = new ArrayDeque<>(drive.list(APPLICATION));
    int files = 0;
    while (!open.isEmpty()) {
      Path path = open.pop();
      List<AclEntry> list = ops.access(path).getAcl();
      assertEquals(1, list.size(), path::toString);
      assertEquals(MemoryAccess.USER, list.getFirst().principal());
      boolean directory = drive.stat(path).type() == FileStat.Type.DIRECTORY;
      assertEquals(directory, !list.getFirst().flags().isEmpty());
      if (directory) {
        open.addAll(drive.list(path));
      } else {
        files++;
      }
    }
    assertTrue(files >= 3, "no lock, journal and backup");
  }

  @Test
  void aVolumeWithoutAccessListsIsWrittenAllTheSame() throws FileOpsException {
    ops.hasAccessLists = false;
    assertInstanceOf(Written.class, new Desk(ops, 1).write(addLine("added")));
    assertEquals(NEW, text(drive, FILE));
  }

  // The identity of a file.

  /** Size, time and path are as they were: nothing but the content tells. */
  @Test
  void aFileThatTookTheNameOfAnotherIsToldByItsContent() throws FileOpsException {
    drive.setModified(FILE, TIME);
    String other = OLD.replace("body", "BODY");
    boolean[] done = {false};
    FaultyFileOps script =
        new FaultyFileOps(
            drive,
            call -> {
              if (!done[0] && call.kind() == Kind.APPEND && isTempFileOfOrg(call.path())) {
                done[0] = true;
                put(other);
              }
              return FaultyFileOps.Action.PASS;
            });

    assertInstanceOf(
        ChangedOnDisk.class, new Desk(new WindowsLikeFileOps(script), 1).write(addLine("added")));

    assertTrue(done[0]);
    assertEquals(other, text(drive, FILE));
    assertNoTempFile();
  }

  private void put(String content) {
    drive.putFile(FILE, bytes(content));
    try {
      drive.setModified(FILE, TIME);
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
  }

  private static boolean isTempFileOfOrg(Path path) {
    return path.startsWith(ORG) && TempFileName.matches(path);
  }

  @Test
  void anExportIsNotTakenForAFileOfTheWorkspaceBecauseNeitherHasAnIdentity()
      throws FileOpsException {
    byte[] mark = bytes("the mark of an export");
    Path export = ORG.resolve("export.ics");
    Path loadedByAnotherName = ORG.resolve("export.txt");
    drive.putFile(export, mark);
    drive.putFile(loadedByAnotherName, mark);

    assertEquals(
        new Outcome.Written(), new ExportFile(ops, export, mark).write(mark, loaded(FILE, FILE)));
    assertEquals(
        new Outcome.Refused(Reason.WORKSPACE_FILE),
        new ExportFile(ops, loadedByAnotherName, mark)
            .write(mark, loaded(FILE, loadedByAnotherName)));
  }

  private WorkspaceSnapshot loaded(Path path, Path real) throws FileOpsException {
    TreeMap<Path, FileSnapshot> files = new TreeMap<>();
    files.put(
        path,
        new FileSnapshot(
            path,
            Optional.of(real),
            Optional.of(ops.stat(real)),
            new UnreadContent(new ReadOnlyReason.WriteProtected()),
            List.of()));
    return new WorkspaceSnapshot(files, List.of());
  }

  // Names.

  @ParameterizedTest
  @ValueSource(strings = {"con.org", "Aux.org", "lpt1.org"})
  void aNoteWithTheNameOfADeviceIsNotCreated(String name) throws FileOpsException {
    Path file = ORG.resolve(name);
    List<Path> before = drive.list(ORG);

    assertEquals(
        Refusal.Plain.FILE_NAME,
        only(await(new Desk(ops, 1).coordinator.create("n", file, "x\n"))));

    assertEquals(before, drive.list(ORG));
    assertInstanceOf(
        Written.class, await(new Desk(drive(), 1).coordinator.create("n", file, "x\n")));
  }

  /**
   * Under the name of a device there is something to open: Windows refuses it before the disk or
   * the operation is asked. Elsewhere the operation has its say.
   */
  @Test
  void aNameIsRefusedBeforeAnythingElseOnWindowsOnly() {
    Operation refusing = _ -> new Operation.Outcome.Refused("operation.of-the-name");
    WriteRequest there = WriteRequest.newFile("n", ORG.resolve("con.org"), refusing);
    WriteRequest nowhere = WriteRequest.newFile("n", ORG.resolve("none/con.org"), refusing);

    Desk windows = new Desk(ops, 1);
    assertEquals(Refusal.Plain.FILE_NAME, only(await(windows.coordinator.submit(there))));
    assertEquals(Refusal.Plain.FILE_NAME, only(await(windows.coordinator.submit(nowhere))));

    Desk other = new Desk(drive(), 1);
    assertEquals(
        new Refusal.ByOperation("operation.of-the-name"),
        only(await(other.coordinator.submit(there))));
    assertEquals(Refusal.Plain.DIRECTORY_NOT_FOUND, only(await(other.coordinator.submit(nowhere))));
  }

  /** The reason is the same, and only a system that has such files looks for one first. */
  @Test
  void theNameOfAnExportIsRefusedBeforeAnythingElseOnWindowsOnly() {
    byte[] mark = bytes("the mark of an export");
    WorkspaceSnapshot nothing = new WorkspaceSnapshot(new TreeMap<>(), List.of());
    Path there = ORG.resolve("nul.csv");
    Path nowhere = ORG.resolve("none/nul.csv");
    Outcome refused = new Outcome.Refused(Reason.FILE_NAME);

    assertEquals(refused, new ExportFile(ops, there, mark).write(mark, nothing));
    assertEquals(refused, new ExportFile(ops, nowhere, mark).write(mark, nothing));
    assertEquals(refused, new ExportFile(drive(), there, mark).write(mark, nothing));
    assertEquals(
        new Outcome.Refused(Reason.DIRECTORY_NOT_FOUND),
        new ExportFile(drive(), nowhere, mark).write(mark, nothing));
  }

  @ParameterizedTest
  @ValueSource(strings = {"nul.csv", "report.csv."})
  void anExportWithANameThatWindowsDoesNotHaveIsRefused(String name) throws FileOpsException {
    byte[] mark = bytes("the mark of an export");
    List<Path> before = drive.list(ORG);

    assertEquals(
        new Outcome.Refused(Reason.FILE_NAME),
        new ExportFile(ops, ORG.resolve(name), mark)
            .write(mark, new WorkspaceSnapshot(new TreeMap<>(), List.of())));

    assertEquals(before, drive.list(ORG));
  }

  @Test
  void aNewFileWhosePathIsTooLongIsNotMade() throws FileOpsException {
    byte[] mark = bytes("the mark of an export");
    Path deep = ORG.resolve("d".repeat(200));
    drive.putDirectory(deep);
    Path note = deep.resolve("x".repeat(100) + ".org");
    Path export = deep.resolve("x".repeat(100) + ".csv");

    assertEquals(
        Refusal.Plain.PATH_TOO_LONG,
        only(await(new Desk(ops, 1).coordinator.create("n", note, "x\n"))));
    assertEquals(
        new Outcome.Refused(Reason.PATH_TOO_LONG),
        new ExportFile(ops, export, mark)
            .write(mark, new WorkspaceSnapshot(new TreeMap<>(), List.of())));
    assertEquals(List.of(), drive.list(deep));
  }

  // Locks.

  /** Emacs writes a regular file there, as it makes no link on Windows. */
  @Test
  void theLockOfEmacsIsReadAsAFile() throws FileOpsException {
    LockFiles.Machine here =
        new LockFiles.Machine() {
          @Override
          public Optional<String> hostName() {
            return Optional.of("HERE");
          }

          @Override
          public boolean runs(long process) {
            return process == 1;
          }
        };
    Path lock = ORG.resolve(".#notes.org");

    drive.putFile(lock, bytes("ann@HERE.1:1767225600"));
    assertEquals(
        Optional.of(new Assessment.Holder("ann", "HERE", 1)),
        new LockFiles(ops, here).find(FILE).orElseThrow().holder());

    drive.putFile(lock, bytes("ann@HERE.7:1767225600"));
    assertEquals(Optional.empty(), new LockFiles(ops, here).find(FILE));
  }

  /** The lock is a name, not a system lock: nothing holds it open. One that cannot go is stale. */
  @Test
  void aLockOfAnInstanceThatCannotBeRemovedStopsNobodyOnceItsProcessIsGone()
      throws FileOpsException {
    Desk first = new Desk(ops, 1);
    await(first.coordinator.started());
    drive.list(APPLICATION).stream()
        .filter(path -> path.toString().endsWith(".lock"))
        .forEach(ops.open::add);
    assertEquals(1, ops.open.size());
    await(first.coordinator.shutDown());

    assertInstanceOf(Written.class, new Desk(ops, 2).write(addLine("added")));
  }

  // Line endings.

  @ParameterizedTest
  @CsvSource({"false,LF", "false,CRLF", "true,LF", "true,CRLF"})
  void theLineEndingsOfAFileStayToTheByte(boolean windows, String ending) throws FileOpsException {
    String end = ending.equals("LF") ? "\n" : "\r\n";
    String old = OLD.replace("\n", end);
    drive.putFile(FILE, bytes(old));
    Desk desk = new Desk(windows ? ops : drive, 1);

    Written written =
        assertInstanceOf(
            Written.class,
            desk.write(addLine(FILE, old, 0, end.equals("\n") ? "added" : "added\r")));
    assertArrayEquals(bytes(NEW.replace("\n", end)), drive.read(FILE));

    assertInstanceOf(Written.class, await(desk.coordinator.undo(written.undo())));
    assertArrayEquals(bytes(old), drive.read(FILE));
  }
}
