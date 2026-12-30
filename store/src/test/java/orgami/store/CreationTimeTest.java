package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static orgami.store.Desk.FILE;
import static orgami.store.Desk.OLD;
import static orgami.store.Desk.ORG;
import static orgami.store.Desk.addLine;
import static orgami.store.Desk.await;
import static orgami.store.WriteSequence.bytes;
import static orgami.store.WriteSequence.text;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Call;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.FileOperation.MoveFile;
import orgami.store.FileOperation.MoveFolder;
import orgami.store.WriteResult.Written;

/** A file keeps the time at which it was made, whatever is written in it and wherever it goes. */
class CreationTimeTest {
  private static final Instant MADE = Instant.parse("2001-02-03T04:05:06Z");
  private static final String NEW = "* One\nbody\nadded\n* Two\nmore\n";
  private static final Path VOLUME = ORG.resolve("volume");
  private static final Path MOVED = VOLUME.resolve("notes.org");

  private static MemoryFileOps drive() throws FileOpsException {
    MemoryFileOps drive = Desk.drive();
    drive.putVolume(VOLUME);
    drive.setCreated(FILE, MADE);
    return drive;
  }

  private static FileCommand toTheOtherVolume() {
    return FileCommand.of(new MoveFile(FILE, MOVED, Fingerprint.of(bytes(OLD)), false));
  }

  @Test
  void aWriteAndItsUndoKeepIt() throws FileOpsException {
    MemoryFileOps drive = drive();
    Desk desk = new Desk(drive, 1);

    Written written = assertInstanceOf(Written.class, desk.write(addLine("added")));
    assertEquals(NEW, text(drive, FILE));
    assertEquals(MADE, drive.created(FILE));

    assertInstanceOf(Written.class, await(desk.coordinator.undo(written.undo())));
    assertEquals(OLD, text(drive, FILE));
    assertEquals(MADE, drive.created(FILE));
  }

  /** The look at the file that is replaced waits for no turn that this thread has already. */
  @Test
  void aWriteKeepsItWhereAnOpenFileCannotBeReplaced() throws FileOpsException {
    MemoryFileOps drive = drive();
    WindowsLikeFileOps windows = new WindowsLikeFileOps(drive);

    assertInstanceOf(
        Written.class, new Desk(OrderedFileOps.of(windows), 1).write(addLine("added")));

    assertEquals(MADE, drive.created(FILE));
    assertEquals(0, windows.refusals.get());
  }

  @Test
  void aMoveToAnotherVolumeKeepsIt() throws FileOpsException {
    MemoryFileOps drive = drive();

    assertInstanceOf(
        FileResult.Done.class, await(new Desk(drive, 1).coordinator.submit(toTheOtherVolume())));

    assertEquals(OLD, text(drive, MOVED));
    assertEquals(MADE, drive.created(MOVED));
  }

  // --- Faults ----------------------------------------------------------------

  /** What a session does, and whether it was told as done. */
  private interface Deed {
    boolean isDone(Desk desk);
  }

  private static final Deed WRITE = desk -> desk.write(addLine("added")) instanceof Written;
  private static final Deed MOVE =
      desk -> await(desk.coordinator.submit(toTheOtherVolume())) instanceof FileResult.Done;

  /** The names of the temp files are drawn at random. */
  private static String name(Path path) {
    return TempFileName.matches(path) ? "temp" : path.getFileName().toString();
  }

  private static List<String> names(List<Call> calls) {
    // The backups and the journal have names of their own.
    return calls.stream()
        .map(call ->
            call.kind()
                + (call.path().startsWith(ORG)
                    ? call.paths().stream().map(CreationTimeTest::name).toList().toString()
                    : ""))
        .toList();
  }

  private static int position(List<Call> calls) {
    int found =
        IntStream.range(0, calls.size())
            .filter(i -> calls.get(i).kind() == Kind.SET_CREATED)
            .findFirst()
            .orElseThrow();
    assertEquals(Kind.STAT, calls.get(found - 1).kind(), "the look at the other file");
    return found;
  }

  @Test
  void aFailureOfTheTwoCallsChangesNothingElse() throws FileOpsException {
    for (Deed deed : List.of(WRITE, MOVE)) {
      Path result = deed == WRITE ? FILE : MOVED;
      FaultyFileOps calm = new FaultyFileOps(drive(), _ -> Action.PASS);
      assertTrue(deed.isDone(new Desk(calm, 1)));
      int set = position(calm.calls());

      for (int failing : List.of(set - 1, set)) {
        for (Action action : List.of(Action.FAIL_WITHOUT_EFFECT, Action.FAIL_AFTER_EFFECT)) {
          MemoryFileOps drive = drive();
          FaultyFileOps ops =
              new FaultyFileOps(drive, FaultyFileOps.when(call -> call.index() == failing, action));

          assertTrue(deed.isDone(new Desk(ops, 1)), action + " at " + failing);

          assertEquals(deed == WRITE ? NEW : OLD, text(drive, result));
          assertTrue(drive.list(result.getParent()).stream().noneMatch(TempFileName::matches));
          List<String> expected = new ArrayList<>(names(calm.calls()));
          if (failing < set) {
            expected.remove(set);
          }
          assertEquals(expected, names(ops.calls()), "the other calls are the same");
        }
      }
    }
  }

  /** What a power loss may leave of the Org files, just before each call and at the end. */
  private static List<Set<Map<String, String>>> powerLosses(Deed deed, boolean kept)
      throws FileOpsException {
    MemoryFileOps drive = drive();
    List<Set<Map<String, String>>> found = new ArrayList<>();
    FaultyFileOps ops =
        new FaultyFileOps(
            drive,
            call -> {
              found.add(survivors(drive));
              return kept || call.kind() != Kind.SET_CREATED
                  ? Action.PASS
                  : Action.FAIL_WITHOUT_EFFECT;
            });
    assertTrue(deed.isDone(new Desk(ops, 1)));
    found.add(survivors(drive));
    assertEquals(kept, drive.created(deed == WRITE ? FILE : MOVED).equals(MADE));
    // Just before the look at the other file, and just after the time was set.
    int set = position(ops.calls());
    assertEquals(found.get(set - 1), found.get(set + 1));
    return found;
  }

  private static Set<Map<String, String>> survivors(MemoryFileOps drive) {
    Set<Map<String, String>> states = new HashSet<>();
    try {
      for (MemoryFileOps state : drive.afterPowerLoss()) {
        Map<String, String> files = new TreeMap<>();
        for (Path directory : List.of(ORG, VOLUME)) {
          for (Path path : state.list(directory)) {
            FileStat stat = state.stat(path);
            files.put(
                directory.getFileName() + "/" + name(path),
                stat.permissions() + (stat.type() == FileStat.Type.FILE ? text(state, path) : ""));
          }
        }
        states.add(files);
      }
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
    return states;
  }

  /** A write whose call fails without effect is a write as it was before there was that call. */
  @Test
  void aPowerLossLeavesTheSameStates() throws FileOpsException {
    for (Deed deed : List.of(WRITE, MOVE)) {
      List<Set<Map<String, String>>> with = powerLosses(deed, true);

      assertEquals(powerLosses(deed, false), with);
      assertTrue(with.stream().anyMatch(states -> states.size() > 1), "nothing was at stake");
    }
  }

  // --- On the drive of this machine ------------------------------------------

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aFileOfThisSystemKeepsIt(boolean asItIs, @TempDir Path directory) throws Exception {
    FileOps ops = OrderedFileOps.of(asItIs ? new RealFileOps() : new RealFileOps(false));
    Path root = Files.createDirectory(directory.toRealPath().resolve("org"));
    Path sub = Files.createDirectory(root.resolve("sub"));
    Path file = Files.writeString(root.resolve("a.org"), OLD);
    ops.setCreated(file, MADE);
    assumeTrue(ops.created(file).equals(MADE), "this system does not let it be set");
    Object key = Files.readAttributes(file, "*").get("fileKey");
    WorkspaceSettings settings =
        new WorkspaceSettings(
            List.of(root), List.of("**/*.org"), List.of("**/.*"), List.of(), 1 << 20);
    WriteCoordinator coordinator =
        new WriteCoordinator(
            new Workspace(ops, settings, SyntaxResolver.DEFAULTS, Runnable::run),
            Files.createDirectory(directory.toRealPath().resolve("app")),
            Desk.RETENTION,
            WritePolicy.ALWAYS,
            Runnable::run,
            InstantSource.system(),
            new Desk.Session(1));

    assertInstanceOf(Written.class, await(coordinator.submit(addLine(file, OLD, 0, "added"))));

    assertEquals(NEW, Files.readString(file));
    if (key != null) {
      assertFalse(key.equals(Files.readAttributes(file, "*").get("fileKey")), "another file");
    }
    assertEquals(MADE, ops.created(file), "after a write");

    Fingerprint seen = Fingerprint.of(bytes(NEW));
    Path renamed = root.resolve("b.org");
    Path moved = sub.resolve("b.org");
    Path folder = root.resolve("other");
    move(coordinator, new MoveFile(file, renamed, seen, false));
    assertEquals(MADE, ops.created(renamed), "after a rename");
    move(coordinator, new MoveFile(renamed, moved, seen, false));
    assertEquals(MADE, ops.created(moved), "after a move");
    move(coordinator, new MoveFolder(sub, folder, Map.of(moved, seen), false));
    assertEquals(MADE, ops.created(folder.resolve("b.org")), "after a move of its folder");
  }

  private static void move(WriteCoordinator coordinator, FileOperation operation) {
    assertInstanceOf(FileResult.Done.class, await(coordinator.submit(FileCommand.of(operation))));
  }
}
