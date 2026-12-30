package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.store.Assessment.Allowed;
import orgami.store.Assessment.AutoSaved;
import orgami.store.Assessment.Holder;
import orgami.store.Assessment.Locked;
import orgami.store.Assessment.Refused;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;

class ExternalWritersTest {
  private static final Path DIRECTORY = Path.of("/org").toAbsolutePath();
  private static final Path FILE = DIRECTORY.resolve("notes.org");
  private static final Path LOCK = DIRECTORY.resolve(".#notes.org");
  private static final Path AUTO_SAVE = DIRECTORY.resolve("#notes.org#");
  private static final Path LINK = Path.of("/links/alias.org").toAbsolutePath();
  private static final Path LINK_AUTO_SAVE = Path.of("/links/#alias.org#").toAbsolutePath();

  private static final Instant WRITTEN = Instant.parse("2026-01-02T03:04:05Z");
  private static final Instant LATER = WRITTEN.plusSeconds(60);

  private static final Allowed SILENT = new Allowed(List.of());
  private static final Locked LOCKED =
      new Locked(LOCK, Optional.of(new Holder("ann", "elsewhere", 7)), Optional.of(WRITTEN));
  private static final AutoSaved SAVED_APART = new AutoSaved(AUTO_SAVE, LATER);

  private static final LockFiles.Machine HERE =
      new LockFiles.Machine() {
        @Override
        public Optional<String> hostName() {
          return Optional.of("here");
        }

        @Override
        public boolean runs(long process) {
          return false;
        }
      };

  private final MemoryFileOps memory = new MemoryFileOps(() -> WRITTEN);
  private final ExternalWriters writers = new ExternalWriters(memory, HERE);

  ExternalWritersTest() {
    memory.putDirectory(DIRECTORY);
    memory.putDirectory(LINK.getParent());
    memory.putFile(FILE, new byte[] {'x'});
    memory.putLink(LINK, FILE);
  }

  private void lock() {
    memory.putLink(LOCK, Systems.lockTarget("ann@elsewhere.7:1"));
  }

  private void autoSave(Path file, Instant modified) throws FileOpsException {
    memory.putFile(file, new byte[] {'y'});
    memory.setModified(file, modified);
  }

  private void assertAssessed(Assessment warn, Assessment refuse) {
    for (Path name : List.of(FILE, LINK)) {
      assertEquals(warn, writers.assess(name, WhenLocked.WARN));
      assertEquals(refuse, writers.assess(name, WhenLocked.REFUSE));
      assertEquals(SILENT, writers.assess(name, WhenLocked.IGNORE));
    }
  }

  @Test
  void fileThatNobodyEditsIsAllowedSilently() {
    assertAssessed(SILENT, SILENT);
  }

  @Test
  void lockWarnsOrRefusesWithItsReason() {
    lock();

    assertAssessed(new Allowed(List.of(LOCKED)), new Refused(List.of(LOCKED)));
  }

  @Test
  void abandonedLockCountsForNothing() {
    memory.putLink(LOCK, Systems.lockTarget("ann@here.7:1"));

    assertAssessed(SILENT, SILENT);
  }

  @Test
  void lockOfUnknownFormWarnsOrRefuses() {
    memory.putLink(LOCK, Path.of("something"));
    Locked unknown = new Locked(LOCK, Optional.empty(), Optional.of(WRITTEN));

    assertAssessed(new Allowed(List.of(unknown)), new Refused(List.of(unknown)));
  }

  @Test
  void changesSavedApartOnlyWarn() throws FileOpsException {
    autoSave(AUTO_SAVE, LATER);

    assertAssessed(new Allowed(List.of(SAVED_APART)), new Allowed(List.of(SAVED_APART)));
  }

  @Test
  void autoSaveFileAsOldAsTheFileCountsForNothing() throws FileOpsException {
    autoSave(AUTO_SAVE, WRITTEN);
    assertAssessed(SILENT, SILENT);

    autoSave(AUTO_SAVE, WRITTEN.minusNanos(1));
    assertAssessed(SILENT, SILENT);
  }

  @Test
  void onlyRegularFileIsAutoSaveFile() throws FileOpsException {
    memory.putLink(AUTO_SAVE, FILE);
    memory.setModified(FILE, WRITTEN.minusSeconds(1));

    assertAssessed(SILENT, SILENT);
  }

  @Test
  void everyReasonIsGiven() throws FileOpsException {
    lock();
    autoSave(AUTO_SAVE, LATER);
    List<Assessment.Reason> reasons = List.of(LOCKED, SAVED_APART);

    assertAssessed(new Allowed(reasons), new Refused(reasons));
  }

  @Test
  void autoSaveFileIsSoughtBesideTheLinkToo() throws FileOpsException {
    autoSave(LINK_AUTO_SAVE, LATER);

    assertEquals(
        new Allowed(List.of(new AutoSaved(LINK_AUTO_SAVE, LATER))),
        writers.assess(LINK, WhenLocked.WARN));
    assertEquals(SILENT, writers.assess(FILE, WhenLocked.WARN));
  }

  @Test
  void lockCountsWhileTheFileIsAbsent() throws FileOpsException {
    lock();
    memory.delete(FILE);

    assertEquals(new Refused(List.of(LOCKED)), writers.assess(FILE, WhenLocked.REFUSE));
  }

  @Test
  void ignoringLooksAtNothing() {
    lock();
    FaultyFileOps ops = new FaultyFileOps(memory, call -> Action.PASS);

    assertEquals(SILENT, new ExternalWriters(ops, HERE).assess(FILE, WhenLocked.IGNORE));

    assertEquals(List.of(), ops.calls());
  }

  @Test
  void nothingIsChanged() throws FileOpsException {
    lock();
    autoSave(AUTO_SAVE, LATER);
    FaultyFileOps ops = new FaultyFileOps(memory, call -> Action.PASS);

    new ExternalWriters(ops, HERE).assess(FILE, WhenLocked.WARN);

    assertFalse(ops.calls().stream().anyMatch(call -> call.kind().mutates()));
  }

  @Test
  void refusalSurvivesEveryFailureOnceTheLockIsThere() {
    lock();
    for (Kind kind : Kind.values()) {
      FaultyFileOps ops =
          new FaultyFileOps(
              memory, FaultyFileOps.when(call -> call.kind() == kind, Action.FAIL_WITHOUT_EFFECT));

      Assessment assessment = new ExternalWriters(ops, HERE).assess(FILE, WhenLocked.REFUSE);

      assertTrue(assessment instanceof Refused, kind::name);
    }
  }

  @Test
  void holderIsNeverInText() throws FileOpsException {
    lock();
    autoSave(AUTO_SAVE, LATER);

    for (WhenLocked rule : WhenLocked.values()) {
      String text = writers.assess(FILE, rule).toString();
      assertFalse(text.contains("ann") || text.contains("elsewhere"), text);
    }
    assertEquals("Holder[not shown]", new Holder("ann", "elsewhere", 7).toString());
  }
}
