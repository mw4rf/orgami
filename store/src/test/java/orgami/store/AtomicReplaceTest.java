package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.store.AtomicReplace.Preparation;
import orgami.store.AtomicReplace.Prepared;
import orgami.store.ReplaceOutcome.NotReplaced;
import orgami.store.ReplaceOutcome.Replaced;
import orgami.store.ReplaceOutcome.Step;
import orgami.store.ReplaceOutcome.Unconfirmed;

class AtomicReplaceTest {
  private static final String OLD = "* Old heading\nold body\n";
  private static final String NEW = "* New heading\nnew and longer body\n";
  private static final Set<PosixFilePermission> MODE = PosixFilePermissions.fromString("rw-rw-r--");

  /** The target is reached through a link that lives in another directory. */
  private static final Path LINK = Path.of("/org/notes");

  private static final Path DIRECTORY = Path.of("/data");
  private static final Path TARGET = DIRECTORY.resolve("target");
  private static final Path NEIGHBOUR = DIRECTORY.resolve("neighbour");

  private static final List<String> CALLS =
      List.of(
          "realPath",
          "stat",
          "isWritable",
          "create",
          "append",
          "setPermissions",
          "force",
          "move",
          "forceDirectory",
          "read");

  // Enumeration of every stop and every failure, on the in-memory implementation.

  @Test
  void successIsDurableAndMakesTheExpectedCalls() throws FileOpsException {
    MemoryFileOps memory = scene();
    StepFileOps ops = new StepFileOps(memory, (index, call) -> StepFileOps.Action.PASS);

    assertEquals(new Replaced(), replace(ops, LINK));

    assertEquals(CALLS, ops.calls);
    assertEquals(List.of(NEIGHBOUR, TARGET), memory.list(DIRECTORY));
    assertHolds("after success", memory, Set.of(NEW));
    for (MemoryFileOps survivor : memory.afterPowerLoss()) {
      assertHolds("power loss after success", survivor, Set.of(NEW));
    }
  }

  @ParameterizedTest
  @EnumSource(names = {"STOP_BEFORE", "STOP_HALFWAY"})
  void stopAnywhereLeavesOldOrNew(StepFileOps.Action action) throws FileOpsException {
    int states = 0;
    for (int stop = 0; stop < CALLS.size(); stop++) {
      MemoryFileOps memory = scene();
      StepFileOps ops = at(stop, action, memory);

      assertThrows(StepFileOps.Stopped.class, () -> replace(ops, LINK));

      String point = action + " " + ops.calls.getLast();
      assertEquals(stop + 1, ops.calls.size(), point);
      boolean moved = ops.calls.subList(0, stop).contains("move");
      // The program died: the machine goes on, or loses power too.
      assertHolds(point, memory, Set.of(moved ? NEW : OLD));
      states++;
      for (MemoryFileOps survivor : memory.afterPowerLoss()) {
        assertHolds(point + ", power loss", survivor, moved ? Set.of(OLD, NEW) : Set.of(OLD));
        states++;
      }
    }
    // 10 stop points: 10 states of a machine that goes on, and 48 that a power loss may leave.
    assertEquals(58, states);
  }

  @ParameterizedTest
  @EnumSource(names = {"FAIL_WITHOUT_EFFECT", "FAIL_HALFWAY", "FAIL_AFTER_EFFECT"})
  void anyFailureLeavesOldOrNewAndTellsWhich(StepFileOps.Action action) throws FileOpsException {
    for (int failure = 0; failure < CALLS.size(); failure++) {
      MemoryFileOps memory = scene();

      ReplaceOutcome outcome = replace(at(failure, action, memory), LINK);

      String point = action + " " + CALLS.get(failure);
      boolean movedAnyway =
          CALLS.get(failure).equals("move") && action == StepFileOps.Action.FAIL_AFTER_EFFECT;
      Set<String> now;
      Set<String> afterPowerLoss;
      if (failure > CALLS.indexOf("move")) {
        assertInstanceOf(Unconfirmed.class, outcome, point);
        now = Set.of(NEW);
        afterPowerLoss = Set.of(OLD, NEW);
      } else if (movedAnyway) {
        assertInstanceOf(Replaced.class, outcome, point);
        now = Set.of(NEW);
        afterPowerLoss = Set.of(NEW);
      } else {
        assertEquals(
            Optional.empty(), assertInstanceOf(NotReplaced.class, outcome, point).leftover());
        now = Set.of(OLD);
        afterPowerLoss = Set.of(OLD);
      }
      assertHolds(point, memory, now);
      assertEquals(List.of(NEIGHBOUR, TARGET), memory.list(DIRECTORY), point);
      for (MemoryFileOps survivor : memory.afterPowerLoss()) {
        assertHolds(point + ", power loss", survivor, afterPowerLoss);
      }
    }
  }

  /** Checks everything but the outcome: contents, permissions, link, neighbour, stray files. */
  private static void assertHolds(String point, FileOps ops, Set<String> allowed)
      throws FileOpsException {
    String content = text(ops, TARGET);
    assertTrue(Set.of(OLD, NEW).contains(content), () -> point + ": CORRUPT, neither old nor new");
    assertTrue(allowed.contains(content), () -> point + ": old and new are confused");
    assertEquals(MODE, ops.stat(TARGET).permissions(), point);
    assertEquals(FileStat.Type.SYMBOLIC_LINK, ops.stat(LINK).type(), point);
    assertEquals(TARGET, ops.realPath(LINK), point);
    assertEquals("neighbour", text(ops, NEIGHBOUR), point);
    assertEquals(List.of(LINK), ops.list(LINK.getParent()), point);
    for (Path path : ops.list(DIRECTORY)) {
      assertTrue(
          Set.of(TARGET, NEIGHBOUR).contains(path) || TempFileName.matches(path),
          () -> point + ": " + path);
    }
  }

  private static MemoryFileOps scene() throws FileOpsException {
    MemoryFileOps memory = new MemoryFileOps(() -> Instant.EPOCH);
    memory.putDirectory(DIRECTORY);
    memory.putDirectory(LINK.getParent());
    memory.putFile(TARGET, bytes(OLD));
    memory.setPermissions(TARGET, MODE);
    memory.force(TARGET);
    memory.putFile(NEIGHBOUR, bytes("neighbour"));
    memory.putLink(LINK, TARGET);
    return memory;
  }

  private static StepFileOps at(int chosen, StepFileOps.Action action, FileOps ops) {
    return new StepFileOps(
        ops, (index, call) -> index == chosen ? action : StepFileOps.Action.PASS);
  }

  // What the enumeration cannot show.

  @Test
  void readBackNoticesAnotherContent() throws FileOpsException {
    for (String found : List.of("", OLD, NEW + "x", NEW.toUpperCase(Locale.ROOT))) {
      MemoryFileOps memory = scene();
      StepFileOps ops =
          new StepFileOps(memory, (index, call) -> StepFileOps.Action.PASS) {
            @Override
            void after(String call) {
              if (call.equals("move")) {
                memory.putFile(TARGET, bytes(found));
              }
            }
          };

      Unconfirmed outcome = assertInstanceOf(Unconfirmed.class, replace(ops, LINK));

      assertEquals(Step.READ_BACK, outcome.step());
      assertFalse(outcome.reason().contains("heading"), outcome.reason());
      assertEquals(found, text(memory, TARGET), "what is there belongs to someone else");
    }
  }

  @Test
  void unconfirmedNamesTheDirectoryFlush() throws FileOpsException {
    StepFileOps ops =
        at(CALLS.indexOf("forceDirectory"), StepFileOps.Action.FAIL_WITHOUT_EFFECT, scene());

    assertEquals(
        Step.FORCE_DIRECTORY, assertInstanceOf(Unconfirmed.class, replace(ops, LINK)).step());
  }

  @Test
  void moveOfUnknownEffectIsUnconfirmed() throws FileOpsException {
    // The move fails, then so does the look at the temp file that would tell what happened.
    StepFileOps ops =
        new StepFileOps(
            scene(),
            (index, call) ->
                index >= CALLS.indexOf("move")
                    ? StepFileOps.Action.FAIL_WITHOUT_EFFECT
                    : StepFileOps.Action.PASS);

    assertEquals(Step.MOVE, assertInstanceOf(Unconfirmed.class, replace(ops, LINK)).step());
  }

  @Test
  void tempFileThatCannotBeDeletedIsReported() throws FileOpsException {
    MemoryFileOps memory = scene();
    StepFileOps ops =
        new StepFileOps(
            memory,
            (index, call) ->
                call.equals("force") || call.equals("delete")
                    ? StepFileOps.Action.FAIL_WITHOUT_EFFECT
                    : StepFileOps.Action.PASS);

    NotReplaced outcome = assertInstanceOf(NotReplaced.class, replace(ops, LINK));

    Path leftover = outcome.leftover().orElseThrow();
    assertTrue(TempFileName.matches(leftover));
    assertEquals(
        new TreeSet<>(Set.of(leftover, NEIGHBOUR, TARGET)), new TreeSet<>(memory.list(DIRECTORY)));
    assertEquals(OLD, text(memory, TARGET));
  }

  @Test
  void prepareLeavesTargetAloneAndDiscardCleansUp() throws FileOpsException {
    MemoryFileOps memory = scene();
    FileStat before = memory.stat(TARGET);

    Prepared prepared = prepared(new AtomicReplace(memory).prepare(LINK, bytes(NEW)));
    assertEquals(TARGET, prepared.file());
    assertEquals(before, memory.stat(TARGET));
    assertEquals(3, memory.list(DIRECTORY).size());

    assertEquals(Optional.empty(), prepared.discard());
    assertEquals(before, memory.stat(TARGET));
    assertEquals(List.of(NEIGHBOUR, TARGET), memory.list(DIRECTORY));
    assertThrows(IllegalStateException.class, prepared::commit);
  }

  @Test
  void contentIsTheOneGivenToPrepare() throws FileOpsException {
    MemoryFileOps memory = scene();
    byte[] content = bytes(NEW);
    Prepared prepared = prepared(new AtomicReplace(memory).prepare(TARGET, content));

    content[0] = 'X';

    assertEquals(new Replaced(), prepared.commit());
    assertEquals(NEW, text(memory, TARGET));
  }

  @Test
  void refusesWhatIsNotWritableExistingFile() throws FileOpsException {
    MemoryFileOps memory = scene();
    memory.putLink(DIRECTORY.resolve("dangling"), DIRECTORY.resolve("absent"));
    memory.setPermissions(NEIGHBOUR, PosixFilePermissions.fromString("r--r--r--"));
    List<Path> before = memory.list(DIRECTORY);

    for (Path path :
        List.of(DIRECTORY, DIRECTORY.resolve("absent"), DIRECTORY.resolve("dangling"), NEIGHBOUR)) {
      NotReplaced outcome = assertInstanceOf(NotReplaced.class, replace(memory, path));
      assertEquals(Step.CHECK_TARGET, outcome.step(), path::toString);
    }
    assertEquals(before, memory.list(DIRECTORY));
    assertEquals("neighbour", text(memory, NEIGHBOUR));
  }

  // On the real file system.

  @Test
  void replacesRealFileThroughLink(@TempDir Path temporary) throws Exception {
    Path directory = Files.createDirectory(temporary.toRealPath().resolve("data"));
    Path target = Files.writeString(directory.resolve("target"), OLD);
    Files.setPosixFilePermissions(target, MODE);
    Path link = Files.createSymbolicLink(temporary.resolve("link"), Path.of("data/target"));

    assertEquals(new Replaced(), replace(new RealFileOps(), link));

    assertEquals(NEW, Files.readString(target));
    assertEquals(MODE, Files.getPosixFilePermissions(target));
    assertEquals(Path.of("data/target"), Files.readSymbolicLink(link));
    assertEquals(List.of(target), new RealFileOps().list(directory));
  }

  @Test
  void anyFailureOnRealFilesLeavesOldOrNew(@TempDir Path temporary) throws Exception {
    Path target = temporary.toRealPath().resolve("target");
    for (StepFileOps.Action action :
        List.of(
            StepFileOps.Action.FAIL_WITHOUT_EFFECT,
            StepFileOps.Action.FAIL_HALFWAY,
            StepFileOps.Action.FAIL_AFTER_EFFECT)) {
      for (int failure = 0; failure < CALLS.size(); failure++) {
        Files.writeString(target, OLD);

        ReplaceOutcome outcome = replace(at(failure, action, new RealFileOps()), target);

        String point = action + " " + CALLS.get(failure);
        assertEquals(outcome instanceof NotReplaced ? OLD : NEW, Files.readString(target), point);
        assertEquals(List.of(target), new RealFileOps().list(target.getParent()), point);
      }
    }
  }

  @Test
  void readOnlyRealDirectoryIsTypedFailure(@TempDir Path temporary) throws IOException {
    Path directory = Files.createDirectory(temporary.resolve("data"));
    Path target = Files.writeString(directory.resolve("target"), OLD);
    Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("r-x------"));
    try {
      NotReplaced outcome = assertInstanceOf(NotReplaced.class, replace(new RealFileOps(), target));

      assertEquals(Step.WRITE_TEMP, outcome.step());
      assertEquals(Optional.empty(), outcome.leftover());
      assertEquals(OLD, Files.readString(target));
    } finally {
      Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"));
    }
  }

  // Names of temp files.

  @Test
  void tempNamesAreRecognisedAndNothingElseIs() {
    Path temp = TempFileName.nextTo(TARGET);

    assertEquals(DIRECTORY, temp.getParent());
    assertTrue(TempFileName.matches(temp), temp::toString);
    assertFalse(temp.equals(TempFileName.nextTo(TARGET)));
    for (String other :
        List.of(
            "target",
            ".orgami.tmp",
            ".orgami-.tmp",
            ".orgami-notes.tmp",
            "x.orgami-0123456789abcdef0123456789abcdef.tmp",
            ".orgami-0123456789abcdef0123456789abcdef.tmp~")) {
      assertFalse(TempFileName.matches(DIRECTORY.resolve(other)), other);
    }
    assertFalse(TempFileName.matches(Path.of("/")));
  }

  private static ReplaceOutcome replace(FileOps ops, Path target) {
    return switch (new AtomicReplace(ops).prepare(target, bytes(NEW))) {
      case Prepared prepared -> prepared.commit();
      case NotReplaced notReplaced -> notReplaced;
    };
  }

  private static Prepared prepared(Preparation preparation) {
    return assertInstanceOf(Prepared.class, preparation);
  }

  private static String text(FileOps ops, Path file) throws FileOpsException {
    return new String(ops.read(file), StandardCharsets.UTF_8);
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }
}
