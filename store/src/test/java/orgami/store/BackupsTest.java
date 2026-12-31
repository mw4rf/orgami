package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;
import orgami.store.CrashMatrix.Counts;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Call;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.WriteCoordinator.RestoreRefusals;
import orgami.store.WritePolicy.Answer;
import orgami.store.WriteResult.ChangedOnDisk;
import orgami.store.WriteResult.Holds;
import orgami.store.WriteResult.Refused;
import orgami.store.WriteResult.ReplacedNotConfirmed;
import orgami.store.WriteResult.Written;

/** The list of the backups, their comparison with the file, the restoration and the details. */
class BackupsTest {
  private static final String FIRST = "* One\nbody\nfirst\n* Two\nmore\n";
  private static final String SECOND = "* One\nbody\nfirst\nsecond\n* Two\nmore\n";

  private final MemoryFileOps memory = Desk.drive();
  private final FaultyFileOps ops = new FaultyFileOps(memory, _ -> Action.PASS);

  private static Written written(WriteResult result) {
    return assertInstanceOf(Written.class, result, result::toString);
  }

  /** Two writes: the vault holds {@link Desk#OLD} and {@link #FIRST}, the file {@link #SECOND}. */
  private static Written twoWrites(Desk desk) {
    written(desk.write(addLine("first")));
    return written(desk.write(addLine(FILE, FIRST, 0, "second")));
  }

  private static List<StoredBackup> backups(Desk desk, Path file) {
    return assertInstanceOf(BackupList.Found.class, await(desk.coordinator.backups(file)))
        .backups();
  }

  private static BackupComparison compare(Desk desk, StoredBackup backup) {
    return await(desk.coordinator.compare(FILE, backup));
  }

  /** The request to give the file back what it held at first. */
  private static WriteRequest restoringOldest(Desk desk) {
    return compare(desk, backups(desk, FILE).getLast()).restore().orElseThrow();
  }

  private static Refusal only(WriteResult result) {
    List<Refusal> reasons = assertInstanceOf(Refused.class, result, result::toString).reasons();
    assertEquals(1, reasons.size(), reasons::toString);
    return reasons.getFirst();
  }

  private static List<String> changed(LineDiff diff) {
    return diff.lines().stream()
        .filter(line -> line.kind() != LineDiff.Kind.KEPT)
        .map(line -> (line.kind() == LineDiff.Kind.ADDED ? "+" : "-") + line.text())
        .toList();
  }

  private void assertNoMutationSince(int calls) {
    assertEquals(
        List.of(),
        ops.calls().subList(calls, ops.calls().size()).stream()
            .filter(call -> call.kind().mutates())
            .toList());
  }

  // --- The list --------------------------------------------------------------

  @Test
  void backupsAreListedWithTheWriteThatMadeThem() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    Written second = twoWrites(desk);
    written(await(desk.coordinator.undo(second.undo())));
    // The same content twice, for two writes.
    written(
        desk.write(
            WriteRequest.entry(
                "other-line", FILE, Desk.ref(FIRST, 0), GateTarget.Extent.ENTRY, Desk.line("x"))));
    int calls = ops.calls().size();

    List<StoredBackup> found = backups(desk, FILE);
    assertEquals(
        List.of(
            Optional.of("other-line"),
            Optional.of("undo"),
            Optional.of("add-line"),
            Optional.of("add-line")),
        found.stream().map(StoredBackup::operation).toList());
    assertEquals(
        List.of(FIRST, SECOND, FIRST, OLD).stream()
            .map(content -> Fingerprint.of(bytes(content)))
            .toList(),
        found.stream().map(StoredBackup::fingerprint).toList());
    for (StoredBackup backup : found) {
      assertEquals(backup.fingerprint(), Fingerprint.of(memory.read(backup.location())));
    }
    assertEquals(List.of(), backups(desk, OTHER));
    assertNoMutationSince(calls);
  }

  /** What the reader lists: for each content the write that gave it. */
  private static List<Optional<String>> makers(Desk desk, Path file) {
    return new BackupReader(desk.workspace, Optional.of(APPLICATION))
        .backups(file).orElseThrow().stream()
            .map(kept -> kept.madeBy().map(JournaledWrite::operation))
            .toList();
  }

  @Test
  void theReaderTellsWhichWriteGaveEachContentAndChangesNothing() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    Path made = ORG.resolve("made.org");
    written(await(desk.coordinator.create("make", made, FIRST)));
    written(desk.write(addLine(made, FIRST, 0, "second")));
    twoWrites(desk);
    memory.putFile(FILE, bytes(OLD));
    written(desk.write(addLine("again")));
    int calls = ops.calls().size();

    // The last content replaced came from another program, and so did the first one.
    assertEquals(
        List.of(Optional.empty(), Optional.of("add-line"), Optional.empty()), makers(desk, FILE));
    // The empty content before the creation is none that the file had.
    assertEquals(List.of(Optional.of("make")), makers(desk, made));
    assertEquals(2, backups(desk, made).size());
    BackupReader reader = new BackupReader(desk.workspace, Optional.of(APPLICATION));
    StoredBackup oldest = reader.backups(FILE).orElseThrow().getLast().backup();
    assertArrayEquals(bytes(OLD), reader.read(oldest).orElseThrow());
    memory.putFile(oldest.location(), bytes(FIRST));
    assertEquals(Optional.empty(), reader.read(oldest), "damaged");
    assertNoMutationSince(calls);
  }

  @Test
  void aRenamedFileHasItsContentFromTheWriteBefore() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    Path made = ORG.resolve("made.org");
    Path moved = ORG.resolve("moved.org");
    written(await(desk.coordinator.create("make", made, FIRST)));
    await(desk.workspace.refresh());
    FileOperation move =
        FileOperation.move(desk.workspace.current().files().get(made), moved).orElseThrow();
    assertInstanceOf(
        FileResult.Done.class, await(desk.coordinator.submit(new FileCommand(move, List.of()))));
    written(desk.write(addLine(moved, FIRST, 0, "second")));
    // The creation is on record under the name of then.
    assertEquals(Optional.of(move.name()), makers(desk, moved).getFirst());
  }

  @Test
  void aBackupWithoutItsRecordHasNoOperation() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    twoWrites(desk);
    await(desk.coordinator.shutDown());
    for (Path segment : memory.list(APPLICATION.resolve("journal"))) {
      memory.delete(segment);
    }
    assertEquals(
        List.of(Optional.empty(), Optional.empty()),
        backups(new Desk(ops, 2), FILE).stream().map(StoredBackup::operation).toList());
  }

  private static List<Optional<String>> operations(Desk desk) {
    return backups(desk, FILE).stream().map(StoredBackup::operation).toList();
  }

  /** Several backups hold the content of the first write, one of them for a write never made. */
  @Test
  void aBackupNeverHasTheNameOfAnotherWriteWithTheSameContent() throws FileOpsException {
    Written first = written(new Desk(memory, 1).write(addLine("first")));
    written(await(new Desk(memory, 2).coordinator.undo(first.undo())));
    assertEquals(OLD, text(memory, FILE));

    // The program stops once the backup is there, before the journal has the write.
    Path journal = APPLICATION.resolve("journal");
    Desk stopped =
        new Desk(
            new FaultyFileOps(
                memory,
                FaultyFileOps.when(
                    call -> call.kind().mutates() && call.path().startsWith(journal),
                    Action.STOP_BEFORE)),
            3);
    assertThrows(FaultyFileOps.Stopped.class, () -> stopped.write(addLine("never")));
    assertEquals(OLD, text(memory, FILE));
    assertEquals(
        List.of(Optional.empty(), Optional.of("undo"), Optional.of("add-line")),
        operations(new Desk(memory, 4)));

    written(
        new Desk(memory, 5)
            .write(
                WriteRequest.entry(
                    "other-line",
                    FILE,
                    Desk.ref(OLD, 0),
                    GateTarget.Extent.ENTRY,
                    Desk.line("x"))));
    Desk desk = new Desk(memory, 6);
    assertEquals(
        List.of(OLD, OLD, FIRST, OLD).stream()
            .map(content -> Fingerprint.of(bytes(content)))
            .toList(),
        backups(desk, FILE).stream().map(StoredBackup::fingerprint).toList());
    assertEquals(
        List.of(
            Optional.of("other-line"),
            Optional.empty(),
            Optional.of("undo"),
            Optional.of("add-line")),
        operations(desk));

    // The oldest records go first. The later write of the same content is not that of the backup.
    memory.delete(memory.list(journal).stream().sorted().findFirst().orElseThrow());
    assertEquals(
        List.of(Optional.of("other-line"), Optional.empty(), Optional.of("undo"), Optional.empty()),
        operations(new Desk(memory, 7)));
  }

  @Test
  void nothingIsListedWhileAnotherInstanceIsOpen() {
    Desk desk = new Desk(ops, 1);
    twoWrites(desk);
    StoredBackup backup = backups(desk, FILE).getFirst();
    Desk other = new Desk(ops, 1, SyntaxResolver.DEFAULTS, WritePolicy.ALWAYS, Runnable::run);
    assertInstanceOf(
        Refusal.OtherInstance.class,
        assertInstanceOf(BackupList.Unavailable.class, await(other.coordinator.backups(FILE)))
            .reason());
    BackupComparison comparison = compare(other, backup);
    assertInstanceOf(Preview.Refused.class, comparison.preview());
    assertEquals(Optional.empty(), comparison.restore());
  }

  // --- The comparison --------------------------------------------------------

  @Test
  void theComparisonSaysWhatTheRestorationWouldDoAndWritesNothing() {
    Desk desk = new Desk(ops, 1);
    twoWrites(desk);
    List<StoredBackup> found = backups(desk, FILE);
    int calls = ops.calls().size();

    BackupComparison comparison = compare(desk, found.getLast());
    Preview.Change change = assertInstanceOf(Preview.Change.class, comparison.preview());
    assertEquals(List.of("-first\n", "-second\n"), changed(change.diff()));
    assertInstanceOf(GateVerdict.Passed.class, change.verdict());
    assertEquals(Optional.of(new Answer.Allow()), change.policy());
    assertEquals("restore-backup", comparison.restore().orElseThrow().name());
    assertFalse((comparison + "" + found).contains("body"));
    assertNoMutationSince(calls);
  }

  @Test
  void aBackupThatIsTheFileHasNothingToRestore() {
    Desk desk = new Desk(ops, 1);
    twoWrites(desk);
    memory.putFile(FILE, bytes(OLD));
    BackupComparison comparison = compare(desk, backups(desk, FILE).getLast());
    assertInstanceOf(Preview.NoChange.class, comparison.preview());
    assertEquals(Optional.empty(), comparison.restore());
  }

  @Test
  void aBackupThatIsGoneOrDamagedOrOfAnotherFileIsRefused() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    twoWrites(desk);
    written(desk.write(addLine(OTHER, OTHER_OLD, 0, "x")));
    List<StoredBackup> found = backups(desk, FILE);
    WriteRequest restore = restoringOldest(desk);

    assertEquals(
        new Preview.Refused(List.of(new Refusal.ByOperation(RestoreRefusals.BACKUP_GONE))),
        compare(desk, backups(desk, OTHER).getFirst()).preview());

    memory.rewriteFile(found.getLast().location(), bytes("* damaged\n"));
    assertEquals(
        new Refusal.ByOperation(RestoreRefusals.BACKUP_UNREADABLE), only(desk.write(restore)));
    memory.delete(found.getLast().location());
    assertEquals(new Refusal.ByOperation(RestoreRefusals.BACKUP_GONE), only(desk.write(restore)));
    assertEquals(SECOND, text(memory, FILE));
  }

  /** What is restored is what was compared: the name of a backup says what it must hold. */
  @Test
  void aBackupWithAnotherContentThanTheOneComparedIsNotRestored() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    twoWrites(desk);
    StoredBackup compared = backups(desk, FILE).getLast();
    WriteRequest restore = compare(desk, compared).restore().orElseThrow();
    // Another program writes a text in its place that is as long, and good Org.
    String other = OLD.replace("body", "BODY");
    assertEquals(bytes(OLD).length, bytes(other).length);
    assertFalse(other.equals(OLD));
    memory.rewriteFile(compared.location(), bytes(other));
    int calls = ops.calls().size();

    Refusal unreadable = new Refusal.ByOperation(RestoreRefusals.BACKUP_UNREADABLE);
    assertEquals(compared, backups(desk, FILE).getLast());
    assertEquals(unreadable, only(desk.write(restore)));
    BackupComparison again = compare(desk, compared);
    assertEquals(new Preview.Refused(List.of(unreadable)), again.preview());
    assertEquals(Optional.empty(), again.restore());
    assertEquals(SECOND, text(memory, FILE));
    assertNoMutationSince(calls);
  }

  /** A known limit: the gate lets no write mix the line endings of a file that has one kind. */
  @Test
  void whatTheGateRefusesIsComparedAndCannotBeRestored() {
    memory.putFile(FILE, bytes("* One\n* Two\r\n"));
    Desk desk = new Desk(ops, 1);
    written(
        desk.write(
            WriteRequest.entry(
                "remove",
                FILE,
                Desk.ref("* One\n* Two\r\n", 1),
                GateTarget.Extent.SUBTREE,
                Desk.removal())));
    BackupComparison comparison = compare(desk, backups(desk, FILE).getFirst());
    Preview.Change change = assertInstanceOf(Preview.Change.class, comparison.preview());
    assertInstanceOf(GateVerdict.Refused.class, change.verdict());
    assertEquals(List.of("+* Two\r\n"), changed(change.diff()));
    assertEquals(Optional.empty(), comparison.restore());
  }

  // --- The restoration -------------------------------------------------------

  @Test
  void aBackupIsRestoredWithABackupOfItsOwnAndCanBeUndone() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    twoWrites(desk);

    Written restored = written(desk.write(restoringOldest(desk)));
    assertEquals(OLD, text(memory, FILE));
    StoredBackup own = backups(desk, FILE).getFirst();
    assertEquals(Optional.of("restore-backup"), own.operation());
    assertEquals(Fingerprint.of(bytes(SECOND)), own.fingerprint());
    assertEquals(3, backups(desk, FILE).size());

    Written undone = written(await(desk.coordinator.undo(restored.undo())));
    assertEquals(SECOND, text(memory, FILE));
    written(await(desk.coordinator.undo(undone.undo())));
    assertEquals(OLD, text(memory, FILE));
    assertEquals(OTHER_OLD, text(memory, OTHER));
  }

  @Test
  void anyTextComesBack() throws FileOpsException {
    for (String before :
        List.of(
            "\uFEFFintro é\n* One\n** Sub\n* Two\n",
            "* One\r\n* Two\r\n",
            "* One 😀\n* One 😁\n",
            "* One\nbody",
            "intro\n",
            "* One\n#+begin_src\n* no\n#+end_src\n* One\n")) {
      memory.putFile(FILE, bytes(before));
      Desk desk = new Desk(memory, 1);
      String end = before.contains("\r") ? "\r\n" : "\n";
      String now = (before.startsWith("\uFEFF") ? "\uFEFF" : "") + "* New 😂" + end + "x" + end;
      written(
          desk.write(
              WriteRequest.wholeFile(
                  "replace",
                  FILE,
                  base -> {
                    SourceText then = SourceText.of(now);
                    return new Operation.Outcome.Change(
                        Restoration.plan(
                            base.text().document(),
                            Change.parse(now),
                            List.of(Backups.changedLines(base.text().source(), then))));
                  })));
      assertEquals(now, text(memory, FILE));
      written(desk.write(compare(desk, backups(desk, FILE).getFirst()).restore().orElseThrow()));
      assertEquals(before, text(memory, FILE));
      await(desk.coordinator.shutDown());
    }
  }

  /** Whole lines, so that no pair of characters and no line ending is cut in two. */
  @Test
  void theEditIsOfWholeLinesAndGivesTheText() {
    String[] parts = {"* a\n", "* b\r\n", "é\n", "😀\n", "😁\n", "\n", "\r\n", "end"};
    for (int seed = 0; seed < 2_000; seed++) {
      Random random = new Random(seed);
      String now = "";
      String then = "";
      for (int i = 0; i < 6; i++) {
        String part = parts[random.nextInt(parts.length)];
        now += random.nextInt(3) == 0 ? "" : part;
        then += random.nextInt(3) == 0 ? "" : part;
      }
      if (now.equals(then)) {
        continue;
      }
      TextEdit edit = Backups.changedLines(SourceText.of(now), SourceText.of(then));
      assertEquals(
          then,
          now.substring(0, edit.start()) + edit.replacement() + now.substring(edit.end()),
          "seed " + seed);
      assertTrue(edit.start() == 0 || now.charAt(edit.start() - 1) == '\n', "seed " + seed);
      assertTrue(
          edit.end() == now.length() || edit.end() == 0 || now.charAt(edit.end() - 1) == '\n',
          "seed " + seed);
    }
  }

  @Test
  void aFileThatChangedSinceTheComparisonIsLeftAlone() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    twoWrites(desk);
    WriteRequest restore = restoringOldest(desk);
    memory.putFile(FILE, bytes(SECOND + "* Foreign\n"));
    int calls = ops.calls().size();

    assertEquals(new Refusal.ByOperation(RestoreRefusals.CHANGED_SINCE), only(desk.write(restore)));
    assertEquals(SECOND + "* Foreign\n", text(memory, FILE));
    assertNoMutationSince(calls);
    // Compared again, it can be restored; the foreign text is in the backup.
    written(desk.write(restoringOldest(desk)));
    assertEquals(
        Fingerprint.of(bytes(SECOND + "* Foreign\n")),
        backups(desk, FILE).getFirst().fingerprint());
  }

  @Test
  void aFileThatCannotBeWrittenIsNotRestored() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    twoWrites(desk);
    WriteRequest restore = restoringOldest(desk);
    memory.setPermissions(FILE, PosixFilePermissions.fromString("r--------"));
    assertEquals(
        new Refusal.ReadOnlyFile(new ReadOnlyReason.WriteProtected()), only(desk.write(restore)));
    memory.delete(FILE);
    assertEquals(Refusal.Plain.FILE_NOT_FOUND, only(desk.write(restore)));
    assertEquals(List.of(OTHER), memory.list(ORG));
  }

  @Test
  void aLockOfEmacsIsHeededAsForAnyWrite() throws FileOpsException {
    Desk before = new Desk(ops, 1);
    twoWrites(before);
    await(before.coordinator.shutDown());
    memory.putLink(ORG.resolve(".#notes.org"), Systems.lockTarget("ann@here.7:1"));
    LockFiles.Machine machine =
        new LockFiles.Machine() {
          @Override
          public Optional<String> hostName() {
            return Optional.of("here");
          }

          @Override
          public boolean runs(long process) {
            return true;
          }
        };
    WritePolicy refusing = new EmacsPolicy(new ExternalWriters(ops, machine), WhenLocked.REFUSE);
    Desk desk = new Desk(ops, 2, SyntaxResolver.DEFAULTS, refusing, Runnable::run);

    BackupComparison comparison = compare(desk, backups(desk, FILE).getLast());
    assertInstanceOf(
        Answer.Refuse.class,
        assertInstanceOf(Preview.Change.class, comparison.preview()).policy().orElseThrow());
    WriteRequest restore = comparison.restore().orElseThrow();
    assertInstanceOf(Refusal.ByPolicy.class, only(desk.write(restore)));
    assertEquals(SECOND, text(memory, FILE));
    assertEquals(1, written(desk.write(restore.overridingPolicy())).warnings().size());
    assertEquals(OLD, text(memory, FILE));
  }

  // --- Under faults ----------------------------------------------------------

  /** Every stop, failure and power loss of a restoration, before and after the replace. */
  @Test
  void anyCrashOfARestorationLeavesOneOfTheTwoContentsAndABackupOfTheOther()
      throws FileOpsException {
    Counts counts =
        CrashMatrix.check(
            () -> {
              MemoryFileOps drive = Desk.drive();
              Desk desk = new Desk(drive, 1);
              twoWrites(desk);
              await(desk.coordinator.shutDown());
              return drive;
            },
            ops -> {
              Desk desk = new Desk(ops, 2);
              if (!(await(desk.coordinator.backups(FILE)) instanceof BackupList.Found(var found))) {
                return Refused.because(Refusal.Plain.CLOSED);
              }
              Optional<WriteRequest> restore = compare(desk, found.getLast()).restore();
              return restore.isEmpty()
                  ? Refused.because(Refusal.Plain.CLOSED)
                  : desk.write(restore.get());
            },
            (run, drive, powerLost) -> {
              String content = text(drive, FILE);
              assertTrue(Set.of(OLD, SECOND).contains(content), "neither the one nor the other");
              if (run.result().isPresent()) {
                switch (run.result().get()) {
                  case Written written -> assertEquals(OLD, content);
                  case Refused refused -> assertEquals(SECOND, content);
                  case ReplacedNotConfirmed open -> {}
                  default -> throw new AssertionError("nobody else wrote: " + run.result());
                }
              }
              Desk next = new Desk(drive, 3);
              StartUp report = await(next.coordinator.started());
              assertEquals(Optional.empty(), report.obstacle());
              for (StartUp.Interrupted one : report.interrupted()) {
                assertEquals(
                    content.equals(OLD)
                        ? StartUp.Conclusion.WRITTEN
                        : StartUp.Conclusion.NOT_WRITTEN,
                    one.conclusion());
              }
              assertEquals(content, text(drive, FILE), "changed by the recovery");
              assertTrue(drive.list(ORG).stream().noneMatch(TempFileName::matches));
              List<Fingerprint> kept =
                  backups(next, FILE).stream().map(StoredBackup::fingerprint).toList();
              assertTrue(kept.contains(Fingerprint.of(bytes(OLD))), "the backup is lost");
              if (content.equals(OLD)) {
                assertTrue(kept.contains(Fingerprint.of(bytes(SECOND))), "no backup of its own");
              } else {
                written(next.write(restoringOldest(next)));
                assertEquals(OLD, text(drive, FILE));
              }
            },
            1);
    assertTrue(counts.states() > 500, counts::toString);
  }

  /** Before every call of a restoration in turn, another program changes the file. */
  @Test
  void noInterleavingLosesTheChangeOfAnotherProgram() throws FileOpsException {
    Desk measured = new Desk(ops, 1);
    twoWrites(measured);
    WriteRequest request = restoringOldest(measured);
    int from = ops.calls().size();
    written(measured.write(request));
    List<Call> calls = ops.calls().subList(from, ops.calls().size());
    int move =
        (int)
            calls.stream()
                .takeWhile(call -> !(call.kind() == Kind.MOVE && call.path().startsWith(ORG)))
                .count();
    String foreign = SECOND + "* Foreign\n";
    int leftAlone = 0;
    for (int at = 0; at < calls.size(); at++) {
      MemoryFileOps drive = Desk.drive();
      int[] target = {-1};
      FaultyFileOps faulty =
          new FaultyFileOps(
              drive,
              call -> {
                if (call.index() == target[0]) {
                  drive.putFile(FILE, bytes(foreign));
                }
                return Action.PASS;
              });
      Desk desk = new Desk(faulty, 1);
      twoWrites(desk);
      WriteRequest restore = restoringOldest(desk);
      target[0] = faulty.calls().size() + at;

      WriteResult result = desk.write(restore);

      String story = "before call " + at + ": " + result;
      String content = text(drive, FILE);
      // Between the last look and the replace, the window of plan/SAFETY.md §3 stays open.
      if (at != move) {
        assertEquals(foreign, content, story);
      }
      switch (result) {
        case Written written -> assertTrue(at >= move, story);
        case Refused refused -> {
          leftAlone++;
          assertEquals(
              new Refusal.ByOperation(RestoreRefusals.CHANGED_SINCE), only(refused), story);
        }
        case ChangedOnDisk changed -> leftAlone++;
        case ReplacedNotConfirmed open -> assertEquals(Holds.OTHER_CONTENT, open.holds(), story);
        default -> throw new AssertionError(story);
      }
    }
    assertTrue(leftAlone > 15, "left alone: " + leftAlone);
  }

  // --- The details of a write ------------------------------------------------

  @Test
  void theDetailsOfAWriteSayWhatItChangedAsLongAsSomethingHoldsIt() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    Written first = written(desk.write(addLine("first")));
    int calls = ops.calls().size();
    WriteDetails details = await(desk.coordinator.details(first.undo())).orElseThrow();
    assertEquals("add-line", details.operation());
    assertEquals(FILE, details.file());
    assertEquals(Instant.parse("2026-01-02T03:05:05.678Z"), details.time());
    assertEquals(Fingerprint.of(bytes(OLD)), details.before());
    assertEquals(Fingerprint.of(bytes(FIRST)), details.after());
    assertFalse(details.creation());
    assertEquals(List.of("+first\n"), changed(details.diff().orElseThrow()));
    assertFalse(details.toString().contains("body"));
    assertNoMutationSince(calls);

    // The backup of the next write has it too.
    written(desk.write(addLine(FILE, FIRST, 0, "second")));
    assertEquals(
        List.of("+first\n"),
        changed(await(desk.coordinator.details(first.undo())).orElseThrow().diff().orElseThrow()));

    memory.putFile(FILE, bytes("* Foreign\n"));
    for (StoredBackup backup : backups(desk, FILE)) {
      memory.delete(backup.location());
    }
    details = await(desk.coordinator.details(first.undo())).orElseThrow();
    assertEquals("add-line", details.operation());
    assertEquals(Optional.empty(), details.diff());
    assertEquals(
        Optional.empty(),
        await(desk.coordinator.details(new UndoToken(java.util.UUID.randomUUID(), FILE))));
  }

  @Test
  void theDetailsOfANewFileAreItsWholeText() {
    Desk desk = new Desk(ops, 1);
    Written written = written(await(desk.coordinator.create("new", ORG.resolve("n.org"), "* N\n")));
    WriteDetails details = await(desk.coordinator.details(written.undo())).orElseThrow();
    assertTrue(details.creation());
    assertEquals(List.of("+* N\n"), changed(details.diff().orElseThrow()));
  }

  // --- The writes since an instant -------------------------------------------

  @Test
  void theWritesSinceAnInstantAreListedWithoutWhatTheyWrote() {
    Desk desk = new Desk(ops, 1);
    written(desk.write(addLine("marker")));
    int calls = ops.calls().size();
    Instant time = Instant.parse("2026-01-02T03:05:05.678Z");

    List<JournaledWrite> writes = await(desk.coordinator.writesSince(time)).orElseThrow();
    assertEquals(
        List.of(new JournaledWrite("add-line", FILE, Optional.empty(), time, Optional.empty())),
        writes);
    assertFalse(writes.toString().contains("marker"));
    assertEquals(Optional.of(List.of()), await(desk.coordinator.writesSince(time.plusMillis(1))));
    assertNoMutationSince(calls);
  }

  @Test
  void theWritesOfAPairAreKnownToBelongTogether() {
    Desk desk = new Desk(ops, 1);
    await(desk.coordinator.submitPair(addLine("one"), addLine(OTHER, OTHER_OLD, 0, "two")));
    List<JournaledWrite> writes = await(desk.coordinator.writesSince(Instant.EPOCH)).orElseThrow();
    assertEquals(List.of(FILE, OTHER), writes.stream().map(JournaledWrite::file).toList());
    assertTrue(writes.getFirst().pair().isPresent());
    assertEquals(writes.getFirst().pair(), writes.getLast().pair());
  }

  @Test
  void aMoveIsListedWithBothPlacesAndARefusedWriteIsNot() {
    Desk desk = new Desk(ops, 1);
    Path to = ORG.resolve("moved.org");
    FileOperation move = new FileOperation.MoveFile(FILE, to, Fingerprint.of(bytes(OLD)), false);
    assertInstanceOf(FileResult.Done.class, await(desk.coordinator.submit(FileCommand.of(move))));
    assertInstanceOf(Refused.class, desk.write(addLine("lost")));
    assertEquals(
        List.of(Optional.of(to)),
        await(desk.coordinator.writesSince(Instant.EPOCH)).orElseThrow().stream()
            .map(JournaledWrite::movedTo)
            .toList());
  }

  @Test
  void aWriteThatFailedIsNotListedAndOneThatIsNotConfirmedIs() {
    Set<Kind> failing = EnumSet.noneOf(Kind.class);
    Desk desk =
        new Desk(
            new FaultyFileOps(
                memory,
                call ->
                    failing.contains(call.kind())
                            && call.paths().stream().anyMatch(path -> path.startsWith(ORG))
                        ? Action.FAIL_WITHOUT_EFFECT
                        : Action.PASS),
            1);
    failing.add(Kind.MOVE);
    assertInstanceOf(Refused.class, desk.write(addLine("lost")));
    failing.clear();
    assertEquals(Optional.of(List.of()), await(desk.coordinator.writesSince(Instant.EPOCH)));

    failing.add(Kind.FORCE_DIRECTORY);
    assertInstanceOf(ReplacedNotConfirmed.class, desk.write(addLine("first")));
    failing.clear();
    assertEquals(1, await(desk.coordinator.writesSince(Instant.EPOCH)).orElseThrow().size());
  }
}
