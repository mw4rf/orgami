package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static orgami.store.Desk.FILE;
import static orgami.store.Desk.OLD;
import static orgami.store.Desk.ORG;
import static orgami.store.Desk.addLine;
import static orgami.store.Desk.await;
import static orgami.store.WriteSequence.bytes;
import static orgami.store.WriteSequence.text;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.store.Assessment.AutoSaved;
import orgami.store.Assessment.Holder;
import orgami.store.Assessment.Locked;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Call;
import orgami.store.WritePolicy.Answer;
import orgami.store.WritePolicy.Reason;
import orgami.store.WriteResult.Refused;
import orgami.store.WriteResult.Written;

/** The preference {@code emacs.lock_files}, from the lock file to the result of the write. */
class EmacsPolicyTest {
  private static final String NEW = "* One\nbody\nadded\n* Two\nmore\n";
  private static final Path LOCK = ORG.resolve(".#notes.org");
  private static final Path AUTO_SAVE = ORG.resolve("#notes.org#");
  private static final Instant SAVED = Instant.parse("2027-01-01T00:00:00Z");
  private static final long RUNNING = 7;

  private static final LockFiles.Machine HERE =
      new LockFiles.Machine() {
        @Override
        public Optional<String> hostName() {
          return Optional.of("here");
        }

        @Override
        public boolean runs(long process) {
          return process == RUNNING;
        }
      };

  private final MemoryFileOps memory = Desk.drive();
  private final FaultyFileOps ops = new FaultyFileOps(memory, call -> Action.PASS);

  private Desk desk(WhenLocked rule) {
    return new Desk(
        ops,
        1,
        SyntaxResolver.DEFAULTS,
        new EmacsPolicy(new ExternalWriters(ops, HERE), rule),
        Runnable::run);
  }

  private void lock(long process) {
    memory.putLink(LOCK, Systems.lockTarget("ann@here." + process + ":1"));
  }

  private void autoSave() throws FileOpsException {
    memory.putFile(AUTO_SAVE, bytes("* Unsaved\n"));
    memory.setModified(AUTO_SAVE, SAVED);
  }

  private Reason locked() throws FileOpsException {
    return new Reason(
        EmacsPolicy.LOCKED,
        LOCK.toString(),
        Optional.of(
            new Locked(
                LOCK,
                Optional.of(new Holder("ann", "here", RUNNING)),
                Optional.of(memory.stat(LOCK).modified()))));
  }

  private static Reason autoSaved() {
    return new Reason(
        EmacsPolicy.AUTO_SAVED, AUTO_SAVE.toString(), Optional.of(new AutoSaved(AUTO_SAVE, SAVED)));
  }

  @Test
  void lockGivesAWarningAndTheFileIsWritten() throws FileOpsException {
    lock(RUNNING);
    Written written =
        assertInstanceOf(Written.class, desk(WhenLocked.WARN).write(addLine("added")));
    assertEquals(List.of(locked()), written.warnings());
    assertEquals(NEW, text(memory, FILE));
    assertFalse(written.toString().contains("ann"), "the holder is not shown");
  }

  @Test
  void lockRefusesAndTheUserMayOverride() throws FileOpsException {
    lock(RUNNING);
    autoSave();
    List<Reason> both = List.of(locked(), autoSaved());
    Desk desk = desk(WhenLocked.REFUSE);
    int before = ops.calls().size();

    WriteResult refused = desk.write(addLine("added"));

    assertEquals(new Refused(List.of(new Refusal.ByPolicy(both))), refused);
    assertEquals(OLD, text(memory, FILE));
    assertEquals(
        List.of(),
        ops.calls().subList(before, ops.calls().size()).stream()
            .filter(call -> call.kind().mutates())
            .toList());
    Preview.Change preview =
        assertInstanceOf(Preview.Change.class, await(desk.coordinator.dryRun(addLine("added"))));
    assertEquals(Optional.of(new Answer.Refuse(both)), preview.policy());

    Written written =
        assertInstanceOf(Written.class, desk.write(addLine("added").overridingPolicy()));
    assertEquals(both, written.warnings());
    assertEquals(NEW, text(memory, FILE));
    assertEquals(3, memory.list(ORG).size() - 1, "nothing of Emacs is touched");
  }

  @Test
  void changesSavedApartOnlyWarn() throws FileOpsException {
    for (WhenLocked rule : List.of(WhenLocked.WARN, WhenLocked.REFUSE)) {
      memory.putFile(FILE, bytes(OLD));
      autoSave();
      Desk desk = desk(rule);
      Written written = assertInstanceOf(Written.class, desk.write(addLine("added")));
      assertEquals(List.of(autoSaved()), written.warnings());
      await(desk.coordinator.shutDown());
    }
  }

  @Test
  void lockOfAnEmacsThatIsGoneIsSilent() throws FileOpsException {
    lock(RUNNING + 1);
    Written written =
        assertInstanceOf(Written.class, desk(WhenLocked.REFUSE).write(addLine("added")));
    assertEquals(List.of(), written.warnings());
  }

  @Test
  void ignoringLooksAtNothing() throws FileOpsException {
    lock(RUNNING);
    autoSave();
    Written written =
        assertInstanceOf(Written.class, desk(WhenLocked.IGNORE).write(addLine("added")));
    assertEquals(List.of(), written.warnings());

    // The workspace sees the same entries in the directory; the policy adds nothing.
    MemoryFileOps other = Desk.drive();
    other.putLink(LOCK, Systems.lockTarget("ann@here.7:1"));
    other.putFile(AUTO_SAVE, bytes("* Unsaved\n"));
    FaultyFileOps without = new FaultyFileOps(other, call -> Action.PASS);
    new Desk(without, 1).write(addLine("added"));
    assertEquals(kinds(without), kinds(ops));
  }

  private static List<FaultyFileOps.Kind> kinds(FaultyFileOps recorded) {
    return recorded.calls().stream().map(Call::kind).toList();
  }

  @Test
  void policyOfThisMachineReadsItsFiles(@org.junit.jupiter.api.io.TempDir Path directory)
      throws Exception {
    Path file = java.nio.file.Files.writeString(directory.toRealPath().resolve("a.org"), "* A\n");
    Path lock = file.resolveSibling(".#a.org");
    Systems.link(lock, Systems.lockTarget("ann@elsewhere.invalid.7:1"));
    assertInstanceOf(Answer.Refuse.class, EmacsPolicy.of(WhenLocked.REFUSE).mayWrite(file, file));
    assertInstanceOf(Answer.Warn.class, EmacsPolicy.of(WhenLocked.WARN).mayWrite(file, file));
    assertEquals(new Answer.Allow(), EmacsPolicy.of(WhenLocked.IGNORE).mayWrite(file, file));
  }
}
