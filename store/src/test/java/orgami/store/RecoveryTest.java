package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.store.WriteSequence.bytes;
import static orgami.store.WriteSequence.guarded;
import static orgami.store.WriteSequence.text;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Call;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.Recovery.Finding;
import orgami.store.Recovery.Finding.ChangedElsewhere;
import orgami.store.Recovery.Finding.NotWritten;
import orgami.store.Recovery.Finding.Undetermined;
import orgami.store.Recovery.Finding.Written;
import orgami.store.WriteSequence.Result;

class RecoveryTest {
  private static final Path APPLICATION = Path.of("/app").toAbsolutePath();
  private static final Path ORG = Path.of("/org").toAbsolutePath();
  private static final Path FILE = ORG.resolve("notes.org");
  private static final Path NEIGHBOUR = ORG.resolve("neighbour.org");
  private static final String OLD = "* Old heading\nold body\n";
  private static final String NEW = "* New heading\nnew and longer body\n";
  private static final String NEWER = "* Newer heading\n";

  private static MemoryFileOps scene() {
    MemoryFileOps memory = new MemoryFileOps(WriteSequence.CLOCK);
    memory.putDirectory(APPLICATION);
    memory.putDirectory(ORG);
    memory.putFile(FILE, bytes(OLD));
    memory.putFile(NEIGHBOUR, bytes("neighbour"));
    return memory;
  }

  // The three outcomes of the plan.

  @Test
  void fileWithTheContentBeforeWasNotWritten() throws FileOpsException {
    MemoryFileOps memory = stoppedAt(call -> call.kind() == Kind.MOVE && inOrg(call));
    assertEquals(3, memory.list(ORG).size(), "the temp file is there");

    Recovery.Report report = recover(memory);

    assertInstanceOf(NotWritten.class, onlyFinding(report));
    assertEquals(1, report.removedTempFiles().size());
    assertEquals(List.of(), report.failures());
    assertEquals(List.of(NEIGHBOUR, FILE), memory.list(ORG));
    assertEquals(OLD, text(memory, FILE));
    Journal.Transaction transaction = onlyTransaction(memory);
    assertInstanceOf(JournalRecord.Abort.class, transaction.completion().orElseThrow());
    assertSettled(memory);
  }

  @Test
  void fileWithTheIntendedContentWasWritten() throws FileOpsException {
    MemoryFileOps memory = stoppedAt(call -> call.kind() == Kind.FORCE_DIRECTORY && inOrg(call));

    assertInstanceOf(Written.class, onlyFinding(recover(memory)));

    assertEquals(NEW, text(memory, FILE));
    assertTrue(onlyTransaction(memory).committed());
    assertSettled(memory);
    for (MemoryFileOps survivor : memory.afterPowerLoss()) {
      assertEquals(NEW, text(survivor, FILE), "what is on record does not go back");
    }
  }

  @Test
  void anythingElseIsReportedWithTheBackupUntilSettled() throws FileOpsException {
    MemoryFileOps memory = stoppedAt(call -> call.kind() == Kind.MOVE && inOrg(call));
    memory.putFile(FILE, bytes("* Written by Emacs\n"));

    ChangedElsewhere finding =
        assertInstanceOf(ChangedElsewhere.class, onlyFinding(recover(memory)));

    assertEquals(Optional.of(Fingerprint.of(bytes("* Written by Emacs\n"))), finding.found());
    WriteSequence sequence = new WriteSequence(memory, APPLICATION);
    assertArrayEquals(bytes(OLD), sequence.vault.read(finding.backup().orElseThrow()));
    assertEquals("* Written by Emacs\n", text(memory, FILE));
    assertEquals(List.of(NEIGHBOUR, FILE), memory.list(ORG));
    assertEquals(Optional.empty(), onlyTransaction(memory).completion());

    // Again, without any change.
    Map<Path, String> before = snapshot(memory);
    assertEquals(finding, onlyFinding(recover(memory)));
    assertEquals(before, snapshot(memory));

    // The user has decided.
    assertEquals(Optional.empty(), sequence.journal.abort(finding.transaction().transaction()));
    assertSettled(memory);
  }

  @Test
  void changeMadeElsewhereStaysOneWhenTheFileIsWrittenAgain() throws FileOpsException {
    MemoryFileOps memory = stoppedAt(call -> call.kind() == Kind.MOVE && inOrg(call));
    memory.putFile(FILE, bytes("* Written by Emacs\n"));
    recover(memory);

    // The user restores the backup: the file holds again the content before.
    assertEquals(Result.COMMITTED, new WriteSequence(memory, APPLICATION).write(FILE, OLD));

    ChangedElsewhere finding =
        assertInstanceOf(ChangedElsewhere.class, onlyFinding(recover(memory)));
    assertEquals(Optional.of(Fingerprint.of(bytes("* Written by Emacs\n"))), finding.found());
  }

  @Test
  void unconfirmedWriteIsSettledBeforeTheNextOne() throws FileOpsException {
    MemoryFileOps memory = scene();
    List<Call> flushes = new ArrayList<>();
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call -> {
              if (call.kind() == Kind.FORCE_DIRECTORY && inOrg(call)) {
                flushes.add(call);
              }
              return flushes.contains(call) && flushes.size() <= 2
                  ? Action.FAIL_WITHOUT_EFFECT
                  : Action.PASS;
            });
    WriteSequence sequence = new WriteSequence(ops, APPLICATION);

    assertEquals(Result.UNCONFIRMED, sequence.write(FILE, NEW));
    assertEquals(Result.NOT_REPLACED, sequence.write(FILE, NEWER), "still not flushed");
    assertEquals(Result.COMMITTED, sequence.write(FILE, NEWER));

    assertEquals(List.of(), sequence.journal.unfinished());
    checkHistoryLeadsTo(NEWER, memory);
  }

  /** T07 must not be able to forget the recovery: the journal refuses. */
  @Test
  void unsettledTransactionKeepsItsFileFromBeingWritten() throws FileOpsException {
    MemoryFileOps memory = stoppedAt(call -> call.kind() == Kind.FORCE_DIRECTORY && inOrg(call));
    WriteSequence sequence = new WriteSequence(memory, APPLICATION);

    assertThrows(IllegalStateException.class, () -> begin(sequence, FILE, NEW, NEWER));
    assertInstanceOf(
        Journal.Started.class, begin(sequence, NEIGHBOUR, "neighbour", NEWER), "another file");

    sequence.recover(List.of(ORG));
    assertInstanceOf(Journal.Started.class, begin(sequence, FILE, NEW, NEWER));
  }

  private static Journal.Begun begin(
      WriteSequence sequence, Path file, String before, String after) {
    Backup backup = assertInstanceOf(Backup.class, sequence.vault.store(file, bytes(before)));
    return sequence.journal.begin(
        file,
        backup,
        "test",
        bytes(after),
        List.of(WriteSequence.inverse(bytes(before), bytes(after))));
  }

  @Test
  void missingFileIsAChangeMadeElsewhere() throws FileOpsException {
    MemoryFileOps memory = stoppedAt(call -> call.kind() == Kind.MOVE && inOrg(call));
    memory.delete(FILE);

    ChangedElsewhere finding =
        assertInstanceOf(ChangedElsewhere.class, onlyFinding(recover(memory)));

    assertEquals(Optional.empty(), finding.found());
    assertTrue(finding.backup().isPresent());
    assertEquals(List.of(NEIGHBOUR), memory.list(ORG), "not created again");
  }

  // No conclusion without the facts.

  @Test
  void unreadableFileGivesNoConclusion() throws FileOpsException {
    MemoryFileOps memory = stoppedAt(call -> call.kind() == Kind.FORCE_DIRECTORY && inOrg(call));
    memory.setPermissions(FILE, PosixFilePermissions.fromString("---------"));

    Undetermined finding = assertInstanceOf(Undetermined.class, onlyFinding(recover(memory)));

    assertTrue(finding.reason().contains(FILE.toString()), finding::reason);
    assertEquals(Optional.empty(), onlyTransaction(memory).completion());
    memory.setPermissions(FILE, PosixFilePermissions.fromString("rw-r--r--"));
    assertInstanceOf(Written.class, onlyFinding(recover(memory)));
  }

  @Test
  void readOnlyDirectoryLeavesTheConclusionForLater() throws FileOpsException {
    MemoryFileOps memory = stoppedAt(call -> call.kind() == Kind.FORCE_DIRECTORY && inOrg(call));
    Path journal = APPLICATION.resolve("journal");
    memory.setPermissions(journal, PosixFilePermissions.fromString("r-x------"));

    WriteSequence sequence = new WriteSequence(memory, APPLICATION);
    Recovery.Report report = sequence.recover(List.of(ORG));

    assertInstanceOf(Written.class, onlyFinding(report));
    assertEquals(ReadOnly.Part.JOURNAL, sequence.directory.readOnly().orElseThrow().part());
    memory.setPermissions(journal, PosixFilePermissions.fromString("rwx------"));
    assertInstanceOf(Written.class, onlyFinding(recover(memory)));
    assertSettled(memory);
  }

  // Temp files.

  @Test
  void onlyOurTempFilesAreRemoved() throws FileOpsException {
    MemoryFileOps memory = scene();
    Path ours = TempFileName.nextTo(FILE);
    Path link = TempFileName.nextTo(FILE);
    Path directory = TempFileName.nextTo(FILE);
    memory.putFile(ours, bytes("half"));
    memory.putLink(link, FILE);
    memory.putDirectory(directory);
    List<Path> theirs =
        List.of(
            ORG.resolve("notes.org~"),
            ORG.resolve("#notes.org#"),
            ORG.resolve(".orgami-notes.tmp"),
            ORG.resolve("other.tmp"));
    theirs.forEach(path -> memory.putFile(path, bytes("theirs")));
    Path elsewhere =
        Path.of("/elsewhere/.orgami-0123456789abcdef0123456789abcdef.tmp").toAbsolutePath();
    memory.putDirectory(elsewhere.getParent());
    memory.putFile(elsewhere, bytes("outside the workspace"));

    Recovery.Report report = recover(memory);

    assertEquals(List.of(ours), report.removedTempFiles());
    Set<Path> left = Set.copyOf(memory.list(ORG));
    assertTrue(left.containsAll(theirs) && left.containsAll(List.of(link, directory, FILE)));
    assertEquals(FileStat.Type.FILE, memory.stat(elsewhere).type());
  }

  @Test
  void tempFileThatStaysIsReported() throws FileOpsException {
    MemoryFileOps memory = scene();
    Path temp = TempFileName.nextTo(FILE);
    memory.putFile(temp, bytes("secret"));
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            FaultyFileOps.when(call -> call.kind() == Kind.DELETE, Action.FAIL_WITHOUT_EFFECT));
    WriteSequence sequence = new WriteSequence(ops, APPLICATION);

    Recovery.Report report = sequence.recover(List.of(ORG));

    assertEquals(List.of(), report.removedTempFiles());
    assertEquals(1, report.failures().size());
    assertTrue(report.failures().getFirst().contains(temp.toString()));
    assertFalse(report.toString().contains("secret"));
  }

  // On the real file system.

  @Test
  void recoversRealFiles(@TempDir Path temporary) throws Exception {
    Path org = Files.createDirectory(temporary.toRealPath().resolve("org"));
    Path application = Files.createDirectory(temporary.toRealPath().resolve("app"));
    Path file = Files.writeString(org.resolve("notes.org"), OLD);
    FaultyFileOps dying =
        new FaultyFileOps(
            new RealFileOps(),
            FaultyFileOps.when(
                call -> call.kind() == Kind.MOVE && call.path().startsWith(org),
                Action.STOP_BEFORE));
    assertThrows(
        FaultyFileOps.Stopped.class, () -> new WriteSequence(dying, application).write(file, NEW));
    Files.write(
        application.resolve("journal/0000000001.journal"),
        new byte[] {0, 0, 1},
        java.nio.file.StandardOpenOption.APPEND);

    FileOps ops = guarded(new RealFileOps(), application);
    WriteSequence sequence = new WriteSequence(ops, application);
    Recovery.Report report = sequence.recover(List.of(org));

    assertInstanceOf(NotWritten.class, onlyFinding(report));
    assertEquals(1, report.damage().size());
    assertEquals(OLD, Files.readString(file));
    assertEquals(List.of(file), new RealFileOps().list(org));
    assertEquals(List.of(), new WriteSequence(ops, application).journal.unfinished());
  }

  // Every stop, failure and power loss.

  @Test
  void recoveryTellsTheTruthAfterAnyCrashOfAWrite() throws FileOpsException {
    CrashMatrix.Counts counts =
        CrashMatrix.check(
            RecoveryTest::scene,
            ops -> new WriteSequence(ops, APPLICATION).write(FILE, NEW),
            (run, drive, powerLost) -> recoverAndCheck(drive, run.result(), NEW),
            1);

    assertEquals(new CrashMatrix.Counts(246, 181, 841), counts);
  }

  /** The first may be left without completion, and the second starts from what it left. */
  @Test
  void recoveryTellsTheTruthAfterAnyCrashOfTwoWritesInARow() throws FileOpsException {
    CrashMatrix.Counts counts =
        CrashMatrix.check(
            RecoveryTest::scene,
            ops -> {
              WriteSequence sequence = new WriteSequence(ops, APPLICATION);
              sequence.write(FILE, NEW);
              return sequence.write(FILE, NEWER);
            },
            (run, drive, powerLost) -> recoverAndCheck(drive, run.result(), NEWER),
            1);

    assertEquals(new CrashMatrix.Counts(1079, 971, 4264), counts);
  }

  /**
   * A second session, on every drive the first can leave: it recovers, then writes, and goes wrong
   * in every way in turn. Shows that a recovery can itself be stopped, that a session relies on
   * nothing the previous one did not flush, and that records follow torn ones.
   */
  @Test
  void recoveryTellsTheTruthAfterAnyCrashOfTheNextSession() throws FileOpsException {
    List<MemoryFileOps> drives = new ArrayList<>();
    Set<List<String>> shapes = new HashSet<>();
    CrashMatrix.check(
        RecoveryTest::scene,
        ops -> new WriteSequence(ops, APPLICATION).write(FILE, NEW),
        (run, drive, powerLost) -> {
          // Power losses at different points often leave the same drive.
          if (!powerLost || shapes.add(shape(drive))) {
            drives.add(drive.copy());
          }
        },
        0);
    List<CrashMatrix.Counts> counts =
        drives.parallelStream().map(RecoveryTest::checkNextSession).toList();

    assertEquals(64, drives.size());
    assertEquals(
        new CrashMatrix.Counts(39784, 35159, 136938),
        new CrashMatrix.Counts(
            counts.stream().mapToInt(CrashMatrix.Counts::runs).sum(),
            counts.stream().mapToInt(CrashMatrix.Counts::stopped).sum(),
            counts.stream().mapToInt(CrashMatrix.Counts::states).sum()));
  }

  private static CrashMatrix.Counts checkNextSession(MemoryFileOps drive) {
    try {
      return CrashMatrix.check(
          drive::copy,
          ops -> {
            WriteSequence sequence = new WriteSequence(ops, APPLICATION);
            sequence.recover(List.of(ORG));
            return sequence.write(FILE, NEWER);
          },
          (run, left, powerLost) -> recoverAndCheck(left, run.result(), NEWER),
          1);
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
  }

  /** The drive without what differs from run to run: names of temp files, transaction ids. */
  private static List<String> shape(FileOps ops) throws FileOpsException {
    List<String> shape = new ArrayList<>();
    for (Path path : snapshot(ops).keySet()) {
      FileStat stat = ops.stat(path);
      String name = TempFileName.matches(path) ? path.getParent() + " temp" : path.toString();
      shape.add(name + " " + stat.size() + " " + stat.permissions());
    }
    Collections.sort(shape);
    return shape;
  }

  private static void recoverAndCheck(MemoryFileOps drive, Optional<Result> result, String intended)
      throws FileOpsException {
    String content = text(drive, FILE);
    assertTrue(Set.of(OLD, NEW, NEWER).contains(content), "CORRUPT, neither old nor new");
    if (result.isPresent()) {
      switch (result.get()) {
        case COMMITTED -> assertEquals(intended, content);
        case NOT_REPLACED, READ_ONLY -> assertFalse(content.equals(intended));
        case REPLACED_NOT_RECORDED, UNCONFIRMED -> {}
      }
    }

    Recovery.Report report = recover(drive);

    assertEquals(content, text(drive, FILE));
    assertEquals("neighbour", text(drive, NEIGHBOUR));
    assertEquals(List.of(NEIGHBOUR, FILE), drive.list(ORG));
    assertTrue(
        snapshot(drive).keySet().stream().noneMatch(TempFileName::matches), "a temp file is left");
    assertEquals(List.of(), report.failures());
    List<Journal.Transaction> history =
        new WriteSequence(drive, APPLICATION).journal.read().transactions();
    for (Finding finding : report.findings()) {
      // The file tells about the last transaction; checkHistoryLeadsTo follows the others.
      boolean last = finding.transaction().equals(history.getLast().begin());
      Fingerprint found = Fingerprint.of(bytes(content));
      switch (finding) {
        case NotWritten(var transaction) ->
            assertEquals(transaction.before(), last ? found : transaction.before());
        case Written(var transaction) ->
            assertEquals(transaction.after(), last ? found : transaction.after());
        case ChangedElsewhere wrong -> throw new AssertionError("nobody else wrote");
        case Finding.InBothPlaces wrong -> throw new AssertionError("nothing was moved");
        case Undetermined wrong -> throw new AssertionError("everything can be read");
      }
    }
    checkHistoryLeadsTo(content, drive);
    List<MemoryFileOps> survivors = drive.afterPowerLoss();
    assertSettled(drive);
    // Whatever is on record now is as durable as the file.
    for (MemoryFileOps survivor : survivors) {
      assertEquals(content, text(survivor, FILE));
      checkHistoryLeadsTo(content, survivor);
      assertEquals(List.of(), recover(survivor).findings());
      assertEquals(List.of(NEIGHBOUR, FILE), survivor.list(ORG));
    }
  }

  /** Follows the journal from the first content: every transaction is settled, and none lies. */
  private static void checkHistoryLeadsTo(String content, MemoryFileOps drive)
      throws FileOpsException {
    Fingerprint current = Fingerprint.of(bytes(OLD));
    for (Journal.Transaction transaction :
        WriteSequence.checkRecords(drive, APPLICATION).transactions()) {
      assertTrue(transaction.completion().isPresent(), "a transaction without completion");
      assertEquals(current, transaction.begin().before(), "the journal has a gap");
      if (transaction.committed()) {
        current = transaction.begin().after();
      }
    }
    assertEquals(Fingerprint.of(bytes(content)), current, "the journal and the file disagree");
  }

  /** A recovery with nothing to do finds nothing and makes no change at all, anywhere. */
  private static void assertSettled(MemoryFileOps memory) throws FileOpsException {
    Map<Path, String> before = snapshot(memory);
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call -> {
              assertFalse(call.kind().mutates(), () -> "a second recovery changes " + call);
              return Action.PASS;
            });
    WriteSequence sequence = new WriteSequence(ops, APPLICATION);
    Recovery.Report report = sequence.recover(List.of(ORG));

    assertEquals(List.of(), report.findings());
    assertEquals(List.of(), report.removedTempFiles());
    assertEquals(before, snapshot(memory));
  }

  /** Every name, with the identity, time, permissions and content of what it designates. */
  private static Map<Path, String> snapshot(FileOps ops) throws FileOpsException {
    Map<Path, String> result = new TreeMap<>();
    List<Path> directories = new ArrayList<>(List.of(Path.of("/").toAbsolutePath()));
    while (!directories.isEmpty()) {
      for (Path path : ops.list(directories.removeLast())) {
        FileStat stat = ops.stat(path);
        boolean file = stat.type() == FileStat.Type.FILE;
        result.put(path, stat + (file ? Fingerprint.of(ops.read(path)).sha256() : ""));
        if (stat.type() == FileStat.Type.DIRECTORY) {
          directories.add(path);
        }
      }
    }
    return result;
  }

  // Recovery never modifies an Org file.

  @Test
  void guardStopsAnyChangeOfAnOrgFile() throws FileOpsException {
    MemoryFileOps memory = scene();
    Path temp = TempFileName.nextTo(FILE);
    memory.putFile(temp, bytes("x"));
    FileOps ops = guarded(memory, APPLICATION);

    assertThrows(AssertionError.class, () -> ops.append(FILE, bytes("x")));
    assertThrows(AssertionError.class, () -> ops.move(temp, FILE));
    assertThrows(AssertionError.class, () -> ops.delete(FILE));
    assertThrows(AssertionError.class, () -> ops.create(ORG.resolve("new.org")));
    ops.delete(temp);
    ops.create(APPLICATION.resolve("file"));

    assertEquals(OLD, text(memory, FILE));
  }

  private static Recovery.Report recover(MemoryFileOps memory) {
    FileOps ops = guarded(memory, APPLICATION);
    WriteSequence sequence = new WriteSequence(ops, APPLICATION);
    return sequence.recover(List.of(ORG));
  }

  private static MemoryFileOps stoppedAt(Predicate<Call> chosen) {
    MemoryFileOps memory = scene();
    FaultyFileOps ops = new FaultyFileOps(memory, FaultyFileOps.when(chosen, Action.STOP_BEFORE));
    assertThrows(
        FaultyFileOps.Stopped.class, () -> new WriteSequence(ops, APPLICATION).write(FILE, NEW));
    return memory;
  }

  private static boolean inOrg(Call call) {
    return call.path().startsWith(ORG);
  }

  private static Finding onlyFinding(Recovery.Report report) {
    assertEquals(1, report.findings().size());
    return report.findings().getFirst();
  }

  private static Journal.Transaction onlyTransaction(FileOps ops) throws FileOpsException {
    List<Journal.Transaction> transactions =
        new WriteSequence(ops, APPLICATION).journal.read().transactions();
    assertEquals(1, transactions.size());
    return transactions.getFirst();
  }
}
