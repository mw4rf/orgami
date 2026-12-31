package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.store.Desk.FILE;
import static orgami.store.Desk.OLD;
import static orgami.store.Desk.ORG;
import static orgami.store.Desk.OTHER;
import static orgami.store.Desk.OTHER_OLD;
import static orgami.store.Desk.await;
import static orgami.store.WriteSequence.bytes;
import static orgami.store.WriteSequence.text;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.store.FaultyFileOps.Action;
import orgami.store.WriteCoordinator.RestoreRefusals;
import orgami.store.WriteCoordinator.UndoRefusals;
import orgami.store.WriteResult.Refused;
import orgami.store.WriteResult.Written;

/** A version put back, or made again. Every fault at every step is in {@link EveryStepTest}. */
class VersionRequestsTest {
  private static final String VERSION = "#+title: v\n* One\nbefore\n** Gone\n* Two\nmore\n";
  private static final Path GONE = ORG.resolve("gone.org");

  private final MemoryFileOps memory = Desk.drive();
  private final FaultyFileOps ops = new FaultyFileOps(memory, _ -> Action.PASS);

  private static WriteRequest version(String now, String version) {
    return VersionRequests.wholeFile(FILE, bytes(version), Fingerprint.of(bytes(now)));
  }

  private static WriteRequest deleted(Path file, String version) {
    return VersionRequests.deletedFile(file, bytes(version));
  }

  private static Written written(WriteResult result) {
    return assertInstanceOf(Written.class, result, result::toString);
  }

  private static void assertRefused(Refusal reason, WriteResult result) {
    assertEquals(new Refused(List.of(reason)), result);
  }

  private static void assertRefused(String key, WriteResult result) {
    assertRefused(new Refusal.ByOperation(key), result);
  }

  /** Nothing in memory of the organisation or of the application is touched. */
  private void assertNoMutationSince(int calls) {
    assertTrue(
        ops.calls().subList(calls, ops.calls().size()).stream()
            .noneMatch(call -> call.kind().mutates()));
  }

  // --- The whole file --------------------------------------------------------

  @Test
  void theFileTakesTheVersionAndTheWriteIsUndoneAndRedone() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    Written restored = written(desk.write(version(OLD, VERSION)));
    assertEquals(VERSION, text(memory, FILE));
    StoredBackup backup =
        assertInstanceOf(BackupList.Found.class, await(desk.coordinator.backups(FILE)))
            .backups()
            .getFirst();
    assertEquals(Optional.of("restore-version"), backup.operation());
    assertEquals(Fingerprint.of(bytes(OLD)), backup.fingerprint());

    Written undone = written(await(desk.coordinator.undo(restored.undo())));
    assertEquals(OLD, text(memory, FILE));
    written(await(desk.coordinator.undo(undone.undo())));
    assertEquals(VERSION, text(memory, FILE));
    assertEquals(OTHER_OLD, text(memory, OTHER));
  }

  @Test
  void anyTextIsGivenByteForByte() throws FileOpsException {
    for (String version :
        List.of(
            "",
            "intro\n",
            "* One\nbody",
            "* One 😀\n* One 😁\n",
            "* One\n#+begin_src\n* no\n#+end_src\n:END:\n* One\n",
            "#+TODO: OPEN | SHUT\n* SHUT a\n\n\n")) {
      memory.putFile(FILE, bytes(OLD));
      Desk desk = new Desk(memory, 1);
      written(desk.write(version(OLD, version)));
      assertArrayEquals(bytes(version), memory.read(FILE));
      await(desk.coordinator.shutDown());
    }
  }

  @Test
  void theVersionIsTheOneOfTheRequest() throws FileOpsException {
    byte[] content = bytes(VERSION);
    WriteRequest request = VersionRequests.wholeFile(FILE, content, Fingerprint.of(bytes(OLD)));
    content[0] = '*';
    written(new Desk(ops, 1).write(request));
    assertEquals(VERSION, text(memory, FILE));
  }

  @Test
  void aFileThatChangedSinceItWasComparedIsLeftAlone() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    WriteRequest request = version(OLD, VERSION);
    String foreign = OLD + "* Foreign\n";
    memory.putFile(FILE, bytes(foreign));
    int calls = ops.calls().size();
    assertRefused(RestoreRefusals.CHANGED_SINCE, desk.write(request));
    assertEquals(foreign, text(memory, FILE));
    assertNoMutationSince(calls);
    written(desk.write(version(foreign, VERSION)));
    // Nor is a version put back twice with one comparison.
    assertRefused(RestoreRefusals.CHANGED_SINCE, desk.write(version(foreign, VERSION)));
  }

  @Test
  void whatCannotBeRestoredIsRefused() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    assertInstanceOf(WriteResult.NoChange.class, desk.write(version(OLD, OLD)));
    WriteRequest binary =
        VersionRequests.wholeFile(
            FILE, new byte[] {'*', ' ', (byte) 0xFF, '\n'}, Fingerprint.of(bytes(OLD)));
    assertRefused(RestoreRefusals.VERSION_UNREADABLE, desk.write(binary));

    // Shown with the verdict, and not written.
    WriteRequest mixed = version(OLD, "* One\r\n* Two\n");
    Preview.Change preview =
        assertInstanceOf(Preview.Change.class, await(desk.coordinator.dryRun(mixed)));
    assertInstanceOf(GateVerdict.Refused.class, preview.verdict());
    Refused refused = assertInstanceOf(Refused.class, desk.write(mixed));
    assertInstanceOf(Refusal.ByGate.class, refused.reasons().getFirst());
    assertEquals(OLD, text(memory, FILE));

    memory.delete(FILE);
    assertRefused(Refusal.Plain.FILE_NOT_FOUND, desk.write(version(OLD, VERSION)));
    assertEquals(List.of(OTHER), memory.list(ORG));
  }

  @Test
  void anArchiveIsLeftToTheArchiveOperation() throws FileOpsException {
    Path archive = ORG.resolve("notes.org_archive");
    memory.putFile(archive, bytes(OLD));
    Desk desk = new Desk(ops, 1);
    Refusal reason = new Refusal.ReadOnlyFile(new ReadOnlyReason.Archive());
    assertRefused(
        reason,
        desk.write(VersionRequests.wholeFile(archive, bytes(VERSION), Fingerprint.of(bytes(OLD)))));
    assertRefused(reason, desk.write(deleted(ORG.resolve("gone.org_archive"), VERSION)));
    assertEquals(OLD, text(memory, archive));
  }

  @Test
  void aDryRunShowsTheDifferenceAndWritesNothing() {
    Desk desk = new Desk(ops, 1);
    int calls = ops.calls().size();
    for (WriteRequest request : List.of(version(OLD, VERSION), deleted(GONE, VERSION))) {
      Preview.Change change =
          assertInstanceOf(Preview.Change.class, await(desk.coordinator.dryRun(request)));
      assertInstanceOf(GateVerdict.Passed.class, change.verdict());
      assertTrue(change.diff().lines().stream().anyMatch(line -> line.text().equals("before\n")));
    }
    assertNoMutationSince(calls);
  }

  // --- A deleted file --------------------------------------------------------

  @Test
  void aDeletedFileIsMadeAgainByteForByte() throws FileOpsException {
    for (String version : List.of(VERSION, "* One\r\n* Two\r\n", "\n", "* a\n#+begin_src x\n")) {
      MemoryFileOps drive = Desk.drive();
      Desk desk = new Desk(drive, 1);
      Written made = written(desk.write(deleted(GONE, version)));
      assertArrayEquals(bytes(version), drive.read(GONE));
      assertEquals(OLD, text(drive, FILE));
      // As for every new file: the application deletes none.
      assertRefused(UndoRefusals.CREATED_FILE, await(desk.coordinator.undo(made.undo())));
      assertRefused(Refusal.Plain.FILE_EXISTS, desk.write(deleted(GONE, version)));
    }
  }

  @Test
  void aNameThatIsTakenOrThatTheWorkspaceWouldNotLoadIsRefused() throws FileOpsException {
    memory.putFile(ORG.resolve("caf\u00E9.org"), bytes(OLD));
    Desk desk = new Desk(ops, 1);
    int calls = ops.calls().size();
    for (String taken : List.of("notes.org", "Notes.org", "CAFE\u0301.org")) {
      assertRefused(Refusal.Plain.FILE_EXISTS, desk.write(deleted(ORG.resolve(taken), VERSION)));
    }
    for (Path outside :
        List.of(
            ORG.resolve("gone.txt"),
            ORG.resolve(".gone.org"),
            ORG.resolveSibling("gone.org"),
            ORG.resolve("../gone.org"))) {
      assertRefused(Refusal.Plain.NOT_IN_WORKSPACE, desk.write(deleted(outside, VERSION)));
    }
    assertRefused(
        Refusal.Plain.DIRECTORY_NOT_FOUND,
        desk.write(deleted(ORG.resolve("sub").resolve("gone.org"), VERSION)));
    assertNoMutationSince(calls);
  }

  @Test
  void aVersionThatNoNewFileCanHoldIsRefused() throws FileOpsException {
    Desk desk = new Desk(ops, 1);
    assertRefused(RestoreRefusals.VERSION_EMPTY, desk.write(deleted(GONE, "")));
    assertRefused(WriteCoordinator.NO_FINAL_NEWLINE, desk.write(deleted(GONE, "* One\nbody")));
    assertRefused(
        RestoreRefusals.VERSION_UNREADABLE,
        desk.write(VersionRequests.deletedFile(GONE, new byte[] {(byte) 0xFF, '\n'})));
    assertEquals(2, memory.list(ORG).size());
  }
}
