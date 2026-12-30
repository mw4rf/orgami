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
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.store.AtomicReplace.Preparation;
import orgami.store.AtomicReplace.Prepared;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Call;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.ReplaceOutcome.NotReplaced;
import orgami.store.ReplaceOutcome.Replaced;
import orgami.store.ReplaceOutcome.Step;
import orgami.store.ReplaceOutcome.Unconfirmed;

class AtomicReplaceTest {
  private static final String OLD = "* Old heading\nold body\n";
  private static final String NEW = "* New heading\nnew and longer body\n";
  private static final Set<PosixFilePermission> MODE = PosixFilePermissions.fromString("rw-rw-r--");

  /** The target is reached through a link that lives in another directory. */
  private static final Path LINK = Path.of("/org/notes").toAbsolutePath();

  private static final Path DIRECTORY = Path.of("/data").toAbsolutePath();
  private static final Path TARGET = DIRECTORY.resolve("target");
  private static final Path NEIGHBOUR = DIRECTORY.resolve("neighbour");

  private static final List<Kind> CALLS =
      List.of(
          Kind.REAL_PATH,
          Kind.STAT,
          Kind.IS_WRITABLE,
          Kind.CREATE,
          Kind.APPEND,
          Kind.SET_PERMISSIONS,
          Kind.FORCE,
          Kind.MOVE,
          Kind.FORCE_DIRECTORY,
          Kind.READ);

  // Enumeration of every stop and every failure, on the in-memory implementation.

  @Test
  void successMakesTheExpectedCalls() throws FileOpsException {
    MemoryFileOps memory = scene();
    FaultyFileOps ops = new FaultyFileOps(memory, call -> Action.PASS);

    assertEquals(new Replaced(), replace(ops, LINK));

    assertEquals(CALLS, ops.calls().stream().map(Call::kind).toList());
    assertEquals(List.of(NEIGHBOUR, TARGET), memory.list(DIRECTORY));
  }

  @Test
  void crashMatrixHoldsAndOutcomeTellsTheTruth() throws FileOpsException {
    CrashMatrix.Counts counts =
        CrashMatrix.check(
            AtomicReplaceTest::scene,
            ops -> replace(ops, LINK),
            AtomicReplaceTest::checkOutcomeAndContent,
            2);

    // 74 runs with up to 2 failures: 45 come to an end, 29 are stopped.
    assertEquals(new CrashMatrix.Counts(74, 29, 255), counts);
  }

  private static void checkOutcomeAndContent(
      CrashMatrix.Run<ReplaceOutcome> run, MemoryFileOps drive, boolean powerLost)
      throws FileOpsException {
    boolean moved = run.tookEffect(Kind.MOVE);
    Set<String> allowed = Set.of(moved ? NEW : OLD);
    if (moved && powerLost && !(run.result().orElse(null) instanceof Replaced)) {
      allowed = Set.of(OLD, NEW);
    }
    if (run.result().isPresent()) {
      switch (run.result().get()) {
        case Replaced() -> {
          assertTrue(moved);
          assertTrue(
              run.calls().stream()
                  .filter(call -> Set.of(Kind.FORCE_DIRECTORY, Kind.READ).contains(call.kind()))
                  .noneMatch(call -> run.faults().containsKey(call.index())),
              "replaced, although not confirmed");
        }
        case NotReplaced notReplaced -> {
          assertFalse(moved);
          assertTrue(notReplaced.leftover().isEmpty() || run.faults().size() == 2);
          if (!powerLost && notReplaced.leftover().isEmpty()) {
            assertEquals(List.of(NEIGHBOUR, TARGET), drive.list(DIRECTORY));
          }
        }
        case Unconfirmed unconfirmed ->
            assertTrue(moved || unconfirmed.step() == Step.MOVE, unconfirmed::toString);
      }
    }
    assertHolds("", drive, allowed);
  }

  @Test
  void crashMatrixCatchesMissingFlush() {
    CrashMatrix.Scenario<Boolean> careless =
        ops -> {
          Path temp = TempFileName.nextTo(TARGET);
          ops.create(temp);
          ops.append(temp, bytes(NEW));
          ops.setPermissions(temp, MODE);
          ops.move(temp, TARGET);
          return true;
        };

    AssertionError error =
        assertThrows(
            AssertionError.class,
            () ->
                CrashMatrix.check(
                    AtomicReplaceTest::scene,
                    careless,
                    (run, drive, powerLost) -> assertHolds("", drive, Set.of(OLD, NEW)),
                    0));

    assertTrue(error.getMessage().contains("no fault, then power loss"), error::getMessage);
    assertTrue(error.getMessage().contains("CORRUPT"), error::getMessage);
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

  private static FaultyFileOps failing(FileOps ops, Predicate<Call> chosen) {
    return new FaultyFileOps(ops, FaultyFileOps.when(chosen, Action.FAIL_WITHOUT_EFFECT));
  }

  // What the enumeration cannot show.

  @Test
  void readBackNoticesAnotherContent() throws FileOpsException {
    for (String found : List.of("", OLD, NEW + "x", NEW.toUpperCase(Locale.ROOT))) {
      MemoryFileOps memory = scene();
      FaultyFileOps ops =
          new FaultyFileOps(
              memory,
              call -> {
                if (call.kind() == Kind.READ) {
                  memory.putFile(TARGET, bytes(found));
                }
                return Action.PASS;
              });

      Unconfirmed outcome = assertInstanceOf(Unconfirmed.class, replace(ops, LINK));

      assertEquals(Step.READ_BACK, outcome.step());
      assertFalse(outcome.reason().contains("heading"), outcome.reason());
      assertEquals(found, text(memory, TARGET), "what is there belongs to someone else");
    }
  }

  @Test
  void unconfirmedNamesTheDirectoryFlush() throws FileOpsException {
    FaultyFileOps ops = failing(scene(), call -> call.kind() == Kind.FORCE_DIRECTORY);

    assertEquals(
        Step.FORCE_DIRECTORY, assertInstanceOf(Unconfirmed.class, replace(ops, LINK)).step());
  }

  @Test
  void moveOfUnknownEffectIsUnconfirmed() throws FileOpsException {
    // The move fails, then so does the look at the temp file that would tell what happened.
    FaultyFileOps ops = failing(scene(), call -> call.index() >= CALLS.indexOf(Kind.MOVE));

    assertEquals(Step.MOVE, assertInstanceOf(Unconfirmed.class, replace(ops, LINK)).step());
  }

  @Test
  void tempFileThatCannotBeDeletedIsReported() throws FileOpsException {
    MemoryFileOps memory = scene();
    FaultyFileOps ops =
        failing(memory, call -> call.kind() == Kind.FORCE || call.kind() == Kind.DELETE);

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
    if (Systems.POSIX) {
      Files.setPosixFilePermissions(target, MODE);
    }
    Path link = Systems.link(temporary.resolve("link"), Path.of("data/target"));

    assertEquals(new Replaced(), replace(new RealFileOps(), link));

    assertEquals(NEW, Files.readString(target));
    if (Systems.POSIX) {
      assertEquals(MODE, Files.getPosixFilePermissions(target));
    }
    assertEquals(Path.of("data/target"), Files.readSymbolicLink(link));
    assertEquals(List.of(target), new RealFileOps().list(directory));
  }

  @Test
  void anyFailureOnRealFilesLeavesOldOrNew(@TempDir Path temporary) throws Exception {
    Path target = temporary.toRealPath().resolve("target");
    for (Action action :
        List.of(Action.FAIL_WITHOUT_EFFECT, Action.FAIL_HALFWAY, Action.FAIL_AFTER_EFFECT)) {
      for (int failure = 0; failure < CALLS.size(); failure++) {
        Files.writeString(target, OLD);

        int chosen = failure;
        FaultyFileOps ops =
            new FaultyFileOps(
                new RealFileOps(), FaultyFileOps.when(call -> call.index() == chosen, action));
        ReplaceOutcome outcome = replace(ops, target);

        String point = action + " " + CALLS.get(failure);
        assertEquals(outcome instanceof NotReplaced ? OLD : NEW, Files.readString(target), point);
        assertEquals(List.of(target), new RealFileOps().list(target.getParent()), point);
      }
    }
  }

  @Test
  void readOnlyRealDirectoryIsTypedFailure(@TempDir Path temporary) throws IOException {
    Systems.needPosix(Systems.NO_PROTECTED_DIRECTORY);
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
    assertFalse(TempFileName.matches(Path.of("/").toAbsolutePath()));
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
