package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.store.Assessment.Holder;
import orgami.store.Assessment.Locked;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;

/** The contents of locks are those of the oracle's test orgami-oracle-beside-lock-of-another. */
class LockFilesTest {
  private static final Path DIRECTORY = Path.of("/org").toAbsolutePath();
  private static final Path FILE = DIRECTORY.resolve("notes.org");
  private static final Path LOCK = DIRECTORY.resolve(".#notes.org");
  private static final Instant SINCE = Instant.parse("2026-01-02T03:04:05Z");

  /** A machine called here.lan where process 1 runs. */
  private static final LockFiles.Machine HERE = machine(Optional.of("here.lan"));

  private final MemoryFileOps memory = new MemoryFileOps(() -> SINCE);

  LockFilesTest() {
    memory.putDirectory(DIRECTORY);
    memory.putFile(FILE, new byte[0]);
  }

  private static LockFiles.Machine machine(Optional<String> name) {
    return new LockFiles.Machine() {
      @Override
      public Optional<String> hostName() {
        return name;
      }

      @Override
      public boolean runs(long process) {
        return process == 1;
      }
    };
  }

  private Optional<Locked> find() {
    return new LockFiles(memory, HERE).find(FILE);
  }

  private static Optional<Locked> lockOf(String user, String host, long process) {
    return Optional.of(
        new Locked(LOCK, Optional.of(new Holder(user, host, process)), Optional.of(SINCE)));
  }

  private static final Optional<Locked> LOCK_OF_UNKNOWN =
      Optional.of(new Locked(LOCK, Optional.empty(), Optional.of(SINCE)));

  /** Finds the lock with this content, first as a link then as a regular file. */
  private void assertLock(Optional<Locked> expected, String content) {
    memory.putLink(LOCK, Systems.lockTarget(content));
    assertEquals(expected, find(), "link");
    memory.putFile(LOCK, content.getBytes(StandardCharsets.UTF_8));
    assertEquals(expected, find(), "file");
  }

  @Test
  void noLockIsFoundWithOneCall() {
    FaultyFileOps ops = new FaultyFileOps(memory, call -> Action.PASS);

    assertEquals(Optional.empty(), new LockFiles(ops, HERE).find(FILE));

    assertEquals(List.of(Kind.STAT), ops.calls().stream().map(FaultyFileOps.Call::kind).toList());
  }

  @Test
  void lockOfRunningProcessIsFound() {
    assertLock(lockOf("ann", "here.lan", 1), "ann@here.lan.1:1700000000");
    assertLock(lockOf("ann", "here.lan", 1), "ann@here.lan.1");
    assertLock(lockOf("ann", "here.lan", 1), "ann@here.lan.1\uF0221700000000");
  }

  @Test
  void lockOfAnotherMachineIsFoundWhateverItsProcess() {
    assertLock(lockOf("ann", "elsewhere", 99_999_999), "ann@elsewhere.99999999:1");
    assertLock(lockOf("ann", "my-host.example.org", 7), "ann@my-host.example.org.7:1");
    assertLock(lockOf("ann@example.org", "elsewhere", 7), "ann@example.org@elsewhere.7");
    assertLock(lockOf("", "", 12), "@.12:1");
    // Emacs compares the names letter by letter.
    assertLock(lockOf("ann", "Here.lan", 7), "ann@Here.lan.7");
    assertLock(lockOf("ann", "here", 7), "ann@here.7");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "ann@here.lan.99999999:1",
        "ann@here.lan.99999999",
        "ann@here.lan.-5",
        "ann@here.lan.99999999999999999999999:1",
      })
  void lockOfProcessThatIsGoneCountsForNothing(String content) {
    assertLock(Optional.empty(), content);
  }

  @Test
  void hostNameIsComparedAsEmacsWritesIt() {
    memory.putLink(LOCK, Systems.lockTarget("ann@h-e-r-e.7:1"));

    assertEquals(
        Optional.empty(), new LockFiles(memory, machine(Optional.of("h@e r\te"))).find(FILE));
  }

  @Test
  void lockIsFoundWhenTheNameOfTheMachineIsUnknown() {
    memory.putLink(LOCK, Systems.lockTarget("ann@here.lan.7:1"));

    assertEquals(
        lockOf("ann", "here.lan", 7), new LockFiles(memory, machine(Optional.empty())).find(FILE));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "ann",
        "ann@here",
        "ann@here.lan",
        "ann@here.lan.",
        "ann@here.lan.12x",
        "ann@here.lan.12:",
        "ann@here.lan.12:x",
        "ann@here.lan.12:1 ",
        "ann@here.lan.12:1\n",
        "here.lan.12:1",
        "é@\u0000",
      })
  void lockOfUnknownFormIsStillLock(String content) {
    assertEquals(Optional.empty(), LockFiles.parse(content));
    memory.putFile(LOCK, content.getBytes(StandardCharsets.UTF_8));
    assertEquals(LOCK_OF_UNKNOWN, find());
  }

  @Test
  void whateverHasTheNameOfLockIsLock() {
    memory.putFile(LOCK, new byte[] {(byte) 0xFF, (byte) 0xFE});
    assertEquals(LOCK_OF_UNKNOWN, find());

    memory.putDirectory(DIRECTORY.resolve(".#other.org"));
    assertTrue(new LockFiles(memory, HERE).find(DIRECTORY.resolve("other.org")).isPresent());
  }

  @Test
  void onlyContentsThatEmacsCouldWriteAreRead() {
    // At the limit, the name of the user is what remains.
    String end = "@here.lan.1:1";
    String longest = "a".repeat(8 * 1024 - end.length()) + end;
    memory.putFile(LOCK, longest.getBytes(StandardCharsets.UTF_8));
    assertTrue(find().orElseThrow().holder().isPresent());

    memory.putFile(LOCK, ("a" + longest).getBytes(StandardCharsets.UTF_8));
    FaultyFileOps ops = new FaultyFileOps(memory, call -> Action.PASS);
    assertEquals(LOCK_OF_UNKNOWN, new LockFiles(ops, HERE).find(FILE));
    assertFalse(ops.calls().stream().anyMatch(call -> call.kind() == Kind.READ));
  }

  @Test
  void emptyLockCountsForNothing() {
    memory.putFile(LOCK, new byte[0]);

    assertEquals(Optional.empty(), find());
  }

  // Failures, and locks that change while they are read.

  @Test
  void lockThatCannotBeReadIsLock() {
    memory.putLink(LOCK, Systems.lockTarget("ann@elsewhere.7"));
    for (Action action : List.of(Action.FAIL_WITHOUT_EFFECT, Action.FAIL_AFTER_EFFECT)) {
      assertEquals(
          LOCK_OF_UNKNOWN, findWhen(FaultyFileOps.when(c -> c.kind() == Kind.READ_LINK, action)));
      assertEquals(
          Optional.of(new Locked(LOCK, Optional.empty(), Optional.empty())),
          findWhen(FaultyFileOps.when(c -> c.kind() == Kind.STAT, action)));
    }
  }

  @Test
  void nameTooLongForLockIsNoLock() throws Exception {
    // The system refuses the name with the two characters more, with an error of its own.
    Path directory = Files.createDirectory(temporary.toRealPath().resolve("long"));
    Path file = Files.createFile(directory.resolve("a".repeat(250) + ".org"));

    assertEquals(Optional.empty(), new LockFiles(new RealFileOps(), HERE).find(file));
  }

  @Test
  void lockRemovedWhileItIsReadIsNoLock() {
    assertEquals(Optional.empty(), findWhenLinkChanges(ops -> delete(ops, LOCK)));
  }

  @Test
  void lockReplacedWhileItIsReadIsReadAgain() {
    assertEquals(
        lockOf("bob", "elsewhere", 8),
        findWhenLinkChanges(
            ops -> ops.putFile(LOCK, "bob@elsewhere.8".getBytes(StandardCharsets.UTF_8))));
  }

  private Optional<Locked> findWhenLinkChanges(Consumer<MemoryFileOps> change) {
    memory.putLink(LOCK, Systems.lockTarget("ann@elsewhere.7"));
    boolean[] done = {false};
    return findWhen(call -> {
      if (call.kind() == Kind.READ_LINK && !done[0]) {
        done[0] = true;
        change.accept(memory);
      }
      return Action.PASS;
    });
  }

  private Optional<Locked> findWhen(FaultyFileOps.Script script) {
    return new LockFiles(new FaultyFileOps(memory, script), HERE).find(FILE);
  }

  private static void delete(FileOps ops, Path file) {
    try {
      ops.delete(file);
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
  }

  // The machine of the tests, and real files.

  @TempDir Path temporary;

  @Test
  void thisMachineKnowsItsProcesses() throws Exception {
    ThisMachine machine = new ThisMachine();
    // Windows gives no process the number 1.
    assertTrue(
        machine.runs(Systems.POSIX ? 1 : ProcessHandle.current().parent().orElseThrow().pid()));
    for (long none : new long[] {0, -1, 99_999_999, 1L << 40, Long.MAX_VALUE, Long.MIN_VALUE}) {
      assertFalse(machine.runs(none));
    }
    // A lock with our number was made by an Emacs that had it before us.
    assertFalse(machine.runs(ProcessHandle.current().pid()));
  }

  /** As Emacs writes it on Windows, where it makes no link, and on a volume without links. */
  @Test
  void realRegularFileIsReadAsALockAndLeftAlone() throws Exception {
    Path directory = temporary.toRealPath();
    Path file = Files.createFile(directory.resolve("notes.org"));
    Path lock = directory.resolve(".#notes.org");
    LockFiles locks = new LockFiles(new RealFileOps(), HERE);

    Files.writeString(lock, "ann@elsewhere.7:1700000000");
    Locked found = locks.find(file).orElseThrow();
    assertEquals(lock, found.lock());
    assertEquals(Optional.of(new Holder("ann", "elsewhere", 7)), found.holder());
    assertTrue(found.since().isPresent());

    Files.writeString(lock, "ann@here.lan.1:1700000000");
    assertTrue(locks.find(file).isPresent());
    Files.writeString(lock, "ann@here.lan.7:1700000000");
    assertEquals(Optional.empty(), locks.find(file));
    assertEquals("ann@here.lan.7:1700000000", Files.readString(lock));
  }

  @Test
  void realLinkIsReadAndLeftAlone() throws Exception {
    Path directory = temporary.toRealPath();
    Path file = Files.createFile(directory.resolve("notes.org"));
    Path lock = directory.resolve(".#notes.org");
    LockFiles locks = new LockFiles(new RealFileOps(), HERE);

    Systems.link(lock, Systems.lockTarget("ann@elsewhere.7:1"));
    Locked found = locks.find(file).orElseThrow();
    assertEquals(lock, found.lock());
    assertEquals(Optional.of(new Holder("ann", "elsewhere", 7)), found.holder());
    assertTrue(found.since().isPresent());

    Files.delete(lock);
    Systems.link(lock, Systems.lockTarget("ann@here.lan.7:1"));
    assertEquals(Optional.empty(), locks.find(file));
    assertTrue(Files.isSymbolicLink(lock));
  }
}
