package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.store.WriteSequence.bytes;
import static orgami.store.WriteSequence.text;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Call;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.WriteSequence.Result;

/** The journal, and the vault with it, in the order of the write transaction. */
class JournalTest {
  private static final Path APPLICATION = Path.of("/app").toAbsolutePath();
  private static final Path SEGMENTS = APPLICATION.resolve("journal");
  private static final Path FILE = Path.of("/org/notes.org").toAbsolutePath();
  private static final String OLD = "* Old heading\nold body\n";
  private static final String NEW = "* New heading\nnew and longer body\n";

  private final MemoryFileOps memory = scene();

  private static MemoryFileOps scene() {
    MemoryFileOps memory = new MemoryFileOps(WriteSequence.CLOCK);
    memory.putDirectory(APPLICATION);
    memory.putDirectory(FILE.getParent());
    memory.putFile(FILE, bytes(OLD));
    return memory;
  }

  @BeforeEach
  void sceneIsUntouched() throws FileOpsException {
    assertEquals(OLD, text(memory, FILE));
  }

  // Replay.

  @Test
  void replayRebuildsEveryContent() throws FileOpsException {
    Random random = new Random(20260102);
    List<String> contents = new ArrayList<>(List.of(OLD));
    for (int session = 0; session < 5; session++) {
      WriteSequence sequence = new WriteSequence(memory, APPLICATION, WriteSequence.CLOCK, 600);
      for (int i = 0; i < 8; i++) {
        String content = edited(contents.getLast(), random);
        assertEquals(Result.COMMITTED, sequence.write(FILE, content));
        contents.add(content);
      }
    }

    WriteSequence reader = new WriteSequence(memory, APPLICATION);
    Journal.History history = reader.journal.read();

    assertEquals(40, history.transactions().size());
    assertEquals(List.of(), history.damage());
    assertEquals(List.of(), reader.journal.unfinished());
    assertTrue(memory.list(SEGMENTS).size() > 5, "segments are limited in size too");
    byte[] content = memory.read(FILE);
    for (int i = 39; i >= 0; i--) {
      Journal.Transaction transaction = history.transactions().get(i);
      assertTrue(transaction.committed());
      assertEquals(FILE, transaction.begin().file());
      content = transaction.begin().contentBefore(content).orElseThrow();
      assertArrayEquals(bytes(contents.get(i)), content);
      assertArrayEquals(
          content,
          reader.vault.read(reader.vault.find(FILE, transaction.begin().before()).orElseThrow()));
    }
  }

  private static String edited(String text, Random random) {
    int start = random.nextInt(text.length() + 1);
    int end = start + random.nextInt(Math.min(6, text.length() - start) + 1);
    return text.substring(0, start) + "é" + random.nextInt(100) + text.substring(end);
  }

  @Test
  void contentBeforeIsNeverAGuess() throws FileOpsException {
    new WriteSequence(memory, APPLICATION).write(FILE, NEW);
    JournalRecord.Begin begin =
        new WriteSequence(memory, APPLICATION).journal.read().transactions().getFirst().begin();

    assertEquals(Optional.empty(), begin.contentBefore(bytes(NEW + "x")));
  }

  // Segments.

  @Test
  void openingWritesNoSegmentAndEachSessionStartsOne() throws FileOpsException {
    new WriteSequence(memory, APPLICATION);
    assertEquals(List.of(), memory.list(SEGMENTS));

    new WriteSequence(memory, APPLICATION).write(FILE, NEW);
    byte[] first = memory.read(SEGMENTS.resolve("0000000001.journal"));
    new WriteSequence(memory, APPLICATION).write(FILE, OLD);

    assertEquals(
        List.of(SEGMENTS.resolve("0000000001.journal"), SEGMENTS.resolve("0000000002.journal")),
        memory.list(SEGMENTS));
    assertArrayEquals(first, memory.read(SEGMENTS.resolve("0000000001.journal")));
  }

  @Test
  void recordsAfterATornSegmentAreRead() throws FileOpsException {
    new WriteSequence(memory, APPLICATION).write(FILE, NEW);
    Path torn = SEGMENTS.resolve("0000000001.journal");
    int intact = memory.read(torn).length;
    memory.append(torn, new byte[] {0, 0, 0, 99, 1, 2, 3});
    memory.putFile(SEGMENTS.resolve("notes.txt"), bytes("not a segment"));

    new WriteSequence(memory, APPLICATION).write(FILE, OLD);
    WriteSequence reader = new WriteSequence(memory, APPLICATION);

    assertEquals(2, reader.journal.read().transactions().size());
    assertEquals(List.of(new Journal.Damage(torn, intact, 7)), reader.journal.damage());
    assertEquals(Optional.empty(), reader.directory.readOnly());
  }

  @Test
  void readingBackToAnInstantLeavesOlderSegments() throws FileOpsException {
    Instant start = WriteSequence.CLOCK.instant();
    for (int hour = 0; hour < 4; hour++) {
      Instant now = start.plusSeconds(3600L * hour);
      WriteSequence session =
          new WriteSequence(memory, APPLICATION, () -> now, Journal.SEGMENT_LIMIT);
      assertEquals(Result.COMMITTED, session.write(FILE, hour % 2 == 0 ? NEW : OLD));
    }
    List<Path> read = new ArrayList<>();
    FileOps watched =
        new FaultyFileOps(
            memory,
            call -> {
              if (call.kind() == Kind.READ) {
                read.add(call.path());
              }
              return Action.PASS;
            });
    Journal journal = new WriteSequence(watched, APPLICATION).journal;
    read.clear();

    List<Journal.Transaction> found =
        journal.readBackTo(start.plusSeconds(2 * 3600)).transactions();
    assertEquals(
        List.of(1, 2, 3),
        found.stream().map(one -> (int) start.until(one.begin().time()).toHours()).toList());
    assertTrue(found.stream().allMatch(Journal.Transaction::committed));
    assertFalse(read.contains(SEGMENTS.resolve("0000000001.journal")));
    assertEquals(4, journal.readBackTo(Instant.EPOCH).transactions().size());
  }

  // Order.

  @Test
  void backupThenJournalThenTempFileThenReplace() throws FileOpsException {
    FaultyFileOps ops = new FaultyFileOps(memory, call -> Action.PASS);
    WriteSequence sequence = new WriteSequence(ops, APPLICATION);
    int opened = ops.calls().size();

    sequence.write(FILE, NEW);

    List<String> changes =
        ops.calls().subList(opened, ops.calls().size()).stream()
            .filter(call -> call.kind().mutates() || call.kind().name().startsWith("FORCE"))
            .map(call -> call.kind() + " " + place(call.path()))
            .toList();
    assertEquals(
        List.of(
            "CREATE_DIRECTORY backups",
            "FORCE_DIRECTORY backups",
            "CREATE backups",
            "APPEND backups",
            "FORCE backups",
            "MOVE backups",
            "FORCE_DIRECTORY backups",
            "CREATE journal",
            "APPEND journal",
            "FORCE journal",
            "FORCE_DIRECTORY journal",
            "CREATE org",
            "APPEND org",
            "SET_PERMISSIONS org",
            "FORCE org",
            "MOVE org",
            "FORCE_DIRECTORY org",
            "APPEND journal",
            "FORCE journal"),
        changes);
  }

  private static String place(Path path) {
    return path.startsWith(APPLICATION) ? path.getName(1).toString() : path.getName(0).toString();
  }

  @Test
  void beginRefusesWhatDoesNotFitTheBackup() {
    WriteSequence sequence = new WriteSequence(memory, APPLICATION);
    Backup backup = assertInstanceOf(Backup.class, sequence.vault.store(FILE, bytes(OLD)));
    List<ByteEdit> inverse = List.of(WriteSequence.inverse(bytes(OLD), bytes(NEW)));

    for (IllegalArgumentException error :
        List.of(
            assertThrows(
                IllegalArgumentException.class,
                () -> sequence.journal.begin(FILE, backup, "test", bytes(NEW), List.of())),
            assertThrows(
                IllegalArgumentException.class,
                () ->
                    sequence.journal.begin(
                        Path.of("/org/x.org").toAbsolutePath(),
                        backup,
                        "test",
                        bytes(NEW),
                        inverse)))) {
      assertFalse(error.getMessage().contains("heading"), error::getMessage);
    }
    assertEquals(List.of(), sequence.journal.unfinished());
  }

  @Test
  void onlyATransactionUnderWayIsCompletedAndOnlyOnce() {
    WriteSequence sequence = new WriteSequence(memory, APPLICATION);
    Backup backup = assertInstanceOf(Backup.class, sequence.vault.store(FILE, bytes(OLD)));
    UUID transaction =
        assertInstanceOf(
                Journal.Started.class,
                sequence.journal.begin(
                    FILE,
                    backup,
                    "test",
                    bytes(NEW),
                    List.of(WriteSequence.inverse(bytes(OLD), bytes(NEW)))))
            .transaction();

    assertThrows(IllegalStateException.class, () -> sequence.journal.commit(new UUID(1, 1)));
    assertEquals(Optional.empty(), sequence.journal.abort(transaction));
    assertThrows(IllegalStateException.class, () -> sequence.journal.commit(transaction));
  }

  // No backup, no write.

  @ParameterizedTest
  @EnumSource(ReadOnly.Part.class)
  void fullDirectoryMakesTheWorkspaceReadOnly(ReadOnly.Part part) throws FileOpsException {
    Path full = APPLICATION.resolve(part == ReadOnly.Part.BACKUPS ? "backups" : "journal");
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            FaultyFileOps.when(
                call -> call.kind() == Kind.APPEND && call.path().startsWith(full),
                Action.FAIL_HALFWAY));
    WriteSequence sequence = new WriteSequence(ops, APPLICATION);
    assertEquals(Optional.empty(), sequence.directory.readOnly());

    assertEquals(Result.READ_ONLY, sequence.write(FILE, NEW));

    ReadOnly readOnly = sequence.directory.readOnly().orElseThrow();
    assertEquals(part, readOnly.part());
    assertTrue(readOnly.reason().contains(full.toString()), readOnly::reason);
    assertFalse(readOnly.reason().contains("heading"), readOnly::reason);
    assertEquals(OLD, text(memory, FILE));

    // It stays read-only and touches nothing more, until the directory is opened again.
    int calls = ops.calls().size();
    assertEquals(Result.READ_ONLY, sequence.write(FILE, NEW));
    assertFalse(
        ops.calls().subList(calls, ops.calls().size()).stream()
            .map(Call::kind)
            .anyMatch(Kind::mutates));
    assertEquals(Result.COMMITTED, new WriteSequence(memory, APPLICATION).write(FILE, NEW));
  }

  @Test
  void writeProtectedDirectoryIsNoticedAtOnce() throws FileOpsException {
    new WriteSequence(memory, APPLICATION);
    for (String name : List.of("backups", "journal")) {
      Path directory = APPLICATION.resolve(name);
      memory.setPermissions(directory, PosixFilePermissions.fromString("r-x------"));

      WriteSequence sequence = new WriteSequence(memory, APPLICATION);

      assertTrue(sequence.directory.readOnly().orElseThrow().reason().contains(name));
      assertEquals(Result.READ_ONLY, sequence.write(FILE, NEW));
      memory.setPermissions(directory, PosixFilePermissions.fromString("rwx------"));
    }
    assertEquals(
        ReadOnly.Part.BACKUPS,
        new WriteSequence(memory, Path.of("/absent").toAbsolutePath())
            .directory
            .readOnly()
            .orElseThrow()
            .part());
  }

  @Test
  void writeProtectedRealDirectoryMakesTheWorkspaceReadOnly(@TempDir Path temporary)
      throws IOException, FileOpsException {
    Systems.needPosix(Systems.NO_PROTECTED_DIRECTORY);
    Path file = Files.writeString(temporary.toRealPath().resolve("notes.org"), OLD);
    Path application = Files.createDirectory(temporary.resolve("app"));
    Files.setPosixFilePermissions(application, PosixFilePermissions.fromString("r-x------"));
    try {
      WriteSequence sequence = new WriteSequence(new RealFileOps(), application);

      assertTrue(sequence.directory.readOnly().isPresent());
      assertEquals(Result.READ_ONLY, sequence.write(file, NEW));
      assertEquals(OLD, Files.readString(file));
    } finally {
      Files.setPosixFilePermissions(application, PosixFilePermissions.fromString("rwx------"));
    }

    assertEquals(
        Result.COMMITTED, new WriteSequence(new RealFileOps(), application).write(file, NEW));
    assertEquals(NEW, Files.readString(file));
    Journal.History history = WriteSequence.checkRecords(new RealFileOps(), application);
    assertTrue(history.transactions().getFirst().committed());
    try (var paths = Files.walk(application)) {
      for (Path path : paths.filter(path -> !path.equals(application)).toList()) {
        assertEquals(
            PosixFilePermissions.fromString(Files.isDirectory(path) ? "rwx------" : "rw-------"),
            Files.getPosixFilePermissions(path),
            "backups are for their owner only");
      }
    }
  }

  // Every stop, failure and power loss; what recovery makes of them is in RecoveryTest.

  @Test
  void crashMatrixKeepsRecordsAheadOfTheFile() throws FileOpsException {
    CrashMatrix.Counts counts =
        CrashMatrix.check(
            JournalTest::scene,
            ops -> new WriteSequence(ops, APPLICATION).write(FILE, NEW),
            JournalTest::checkRecordsAndFile,
            1);

    assertEquals(new CrashMatrix.Counts(246, 181, 841), counts);
  }

  private static void checkRecordsAndFile(
      CrashMatrix.Run<Result> run, MemoryFileOps drive, boolean powerLost) throws FileOpsException {
    String content = text(drive, FILE);
    assertTrue(Set.of(OLD, NEW).contains(content), "CORRUPT, neither old nor new");
    List<Journal.Transaction> transactions =
        WriteSequence.checkRecords(drive, APPLICATION).transactions();
    if (content.equals(NEW)) {
      assertEquals(1, transactions.size(), "a replaced file without a transaction on record");
    }
    if (transactions.stream().anyMatch(Journal.Transaction::committed)) {
      assertEquals(NEW, content, "a commit without the new content");
    }
    Optional<Result> result = run.result();
    if (result.isPresent() && result.get() == Result.COMMITTED) {
      assertTrue(transactions.getFirst().committed());
    }
    if (result.isPresent()
        && Set.of(Result.READ_ONLY, Result.NOT_REPLACED).contains(result.get())) {
      assertEquals(OLD, content);
    }
  }
}
