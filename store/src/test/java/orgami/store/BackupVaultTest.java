package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.store.WriteSequence.bytes;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;

class BackupVaultTest {
  private static final Path APPLICATION = Path.of("/app").toAbsolutePath();
  private static final Path FILE = Path.of("/org/notes.org").toAbsolutePath();
  private static final Path OTHER = Path.of("/org/other.org").toAbsolutePath();

  private Instant now = Instant.parse("2026-01-02T03:04:05.678901Z");
  private final MemoryFileOps memory = new MemoryFileOps(() -> now);
  private BackupVault vault;

  @BeforeEach
  void open() {
    memory.putDirectory(APPLICATION);
    vault = BackupVault.open(new SafetyDirectory(memory, APPLICATION), () -> now);
  }

  @Test
  void backupIsKeyedByPathAndNamedAfterRankTimeAndContent() throws FileOpsException {
    Backup backup = store(FILE, "old");

    String hash = Fingerprint.of(bytes("old")).sha256();
    assertEquals(
        Path.of(
                "/app/backups/"
                    + Fingerprint.of(bytes(FILE.toString())).sha256()
                    + "/00000001-20260102T030405678Z-3-"
                    + hash
                    + ".bak")
            .toAbsolutePath(),
        backup.location());
    assertEquals(List.of(backup), vault.list(FILE));
    assertEquals(List.of(backup.location()), memory.list(backup.location().getParent()));
    assertArrayEquals(bytes("old"), vault.read(backup));
    assertTrue(backup.isOf(FILE));
    assertFalse(backup.isOf(OTHER));
    assertEquals(List.of(), vault.list(OTHER));
  }

  @Test
  void backupSurvivesPowerLossAsSoonAsItIsReturned() throws FileOpsException {
    Backup backup = store(FILE, "old");

    for (MemoryFileOps survivor : memory.afterPowerLoss()) {
      assertArrayEquals(bytes("old"), survivor.read(backup.location()));
    }
  }

  @Test
  void orderIsTheOneOfTheWritesWhateverTheClockSays() throws FileOpsException {
    Backup first = store(FILE, "1");
    now = now.minus(Duration.ofDays(400));
    Backup second = store(FILE, "2");
    Backup again = store(FILE, "1");

    assertEquals(List.of(first, second, again), vault.list(FILE));
    assertEquals(Optional.of(again), vault.find(FILE, Fingerprint.of(bytes("1"))));
    assertEquals(Optional.empty(), vault.find(FILE, Fingerprint.of(bytes("3"))));
  }

  @Test
  void damagedBackupIsNotReturned() throws FileOpsException {
    Backup backup = store(FILE, "secret");
    memory.append(backup.location(), bytes("x"));

    FileOpsException error = assertThrows(FileOpsException.class, () -> vault.read(backup));

    assertFalse(error.getMessage().contains("secret"));
  }

  // Retention.

  @Test
  void backupGoesOnlyWhenBothSettingsLetItGo() throws FileOpsException {
    List<Backup> backups = storeOnePerDay(10);

    // Older than 5 days: the first 4. Beyond the 3 newest: the first 7.
    assertEquals(new BackupVault.Pruned(4, List.of()), vault.prune(FILE, new Retention(5, 3)));
    assertEquals(backups.subList(4, 10), vault.list(FILE));
    // Beyond the 8 newest: none is left.
    assertEquals(0, vault.prune(FILE, new Retention(0, 8)).removed());
    assertEquals(0, vault.prune(FILE, new Retention(30, 0)).removed());
  }

  @Test
  void ageLimitItselfIsKept() throws FileOpsException {
    now = Instant.parse("2026-01-01T00:00:00Z");
    store(FILE, "old");
    store(FILE, "new");

    now = now.plus(Duration.ofDays(5));
    assertEquals(0, vault.prune(FILE, new Retention(5, 0)).removed());
    now = now.plusMillis(1);
    assertEquals(1, vault.prune(FILE, new Retention(5, 0)).removed());
  }

  @Test
  void newestBackupOfEachFileStaysWhateverTheSettings() throws FileOpsException {
    List<Backup> backups = storeOnePerDay(3);
    Backup other = store(OTHER, "other");
    now = now.plus(Duration.ofDays(1000));

    assertEquals(new BackupVault.Pruned(2, List.of()), vault.prune(new Retention(0, 0)));

    assertEquals(List.of(backups.getLast()), vault.list(FILE));
    assertEquals(List.of(other), vault.list(OTHER));
  }

  @Test
  void newestIsTheLastWrittenEvenIfTheClockWentBack() throws FileOpsException {
    store(FILE, "first");
    now = now.minus(Duration.ofDays(100));
    Backup last = store(FILE, "last");
    now = now.plus(Duration.ofDays(1000));

    vault.prune(new Retention(0, 0));

    assertEquals(List.of(last), vault.list(FILE));
  }

  @Test
  void retentionLeavesWhatIsNotOurs() throws FileOpsException {
    Path bucket = store(FILE, "1").location().getParent();
    store(FILE, "2");
    Path impossibleDate =
        bucket.resolve("00000001-20269999T999999999Z-0-" + "0".repeat(64) + ".bak");
    memory.putFile(bucket.resolve("notes.txt"), bytes("mine"));
    memory.putFile(impossibleDate, bytes("mine"));
    memory.putFile(APPLICATION.resolve("backups/file"), bytes("mine"));
    now = now.plus(Duration.ofDays(1000));

    assertEquals(new BackupVault.Pruned(1, List.of()), vault.prune(new Retention(0, 0)));

    assertEquals(3, memory.list(bucket).size());
    assertEquals(2, memory.list(APPLICATION.resolve("backups")).size());
  }

  @Test
  void backupThatCannotBeRemovedIsReportedAndHarmsNothing() throws FileOpsException {
    storeOnePerDay(3);
    now = now.plus(Duration.ofDays(1000));
    SafetyDirectory directory =
        new SafetyDirectory(
            new FaultyFileOps(
                memory,
                FaultyFileOps.when(call -> call.kind() == Kind.DELETE, Action.FAIL_WITHOUT_EFFECT)),
            APPLICATION);

    BackupVault.Pruned pruned = BackupVault.open(directory, () -> now).prune(new Retention(0, 0));

    assertEquals(0, pruned.removed());
    assertEquals(1, pruned.failures().size());
    assertEquals(Optional.empty(), directory.readOnly());
    assertEquals(3, vault.list(FILE).size());
  }

  private List<Backup> storeOnePerDay(int count) {
    List<Backup> backups = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      now = now.plus(Duration.ofDays(1));
      backups.add(store(FILE, "content " + i));
    }
    return backups;
  }

  private Backup store(Path file, String content) {
    return assertInstanceOf(Backup.class, vault.store(file, bytes(content)));
  }
}
