package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.WorkspaceFolder.Outcome;
import orgami.store.WorkspaceFolder.Reason;

class WorkspaceFolderTest {
  @TempDir private Path temporary;
  private Path root;
  private Path outside;

  @BeforeEach
  void prepare() throws IOException {
    Path directory = temporary.toRealPath();
    root = Files.createDirectory(directory.resolve("root"));
    outside = Files.createDirectory(directory.resolve("outside"));
  }

  private Outcome create(Path folder) {
    return new WorkspaceFolder(List.of(root)).create(folder);
  }

  /** Everything there is, links not followed. */
  private Set<String> all() throws IOException {
    try (Stream<Path> paths = Files.walk(root.getParent())) {
      return paths
          .filter(path -> !path.equals(root.getParent()))
          .map(path -> Systems.name(root.getParent().relativize(path)))
          .collect(Collectors.toCollection(TreeSet::new));
    }
  }

  private void assertRefused(Reason reason, Path folder) throws IOException {
    Set<String> before = all();
    assertEquals(new Outcome.Refused(reason), create(folder));
    assertEquals(before, all());
  }

  @Test
  void theFolderAndWhatIsMissingOnTheWayAreMadeAndNothingElse() throws IOException {
    Files.createDirectory(root.resolve("a"));
    assertEquals(new Outcome.Present(2), create(root.resolve("a/b/c")));
    assertEquals(Set.of("root", "outside", "root/a", "root/a/b", "root/a/b/c"), all());
    if (Systems.POSIX) {
      assertEquals(
          "rwx------",
          PosixFilePermissions.toString(Files.getPosixFilePermissions(root.resolve("a/b/c"))));
    }
  }

  @Test
  void aFolderThatIsThereStaysAsItIs() throws IOException {
    Files.createDirectory(root.resolve("notes"));
    Files.writeString(root.resolve("notes/x.org"), "* X\n");
    assertEquals(new Outcome.Present(0), create(root.resolve("notes")));
    assertEquals("* X\n", Files.readString(root.resolve("notes/x.org")));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "..", "../outside/notes", "a/../../outside/notes", "a/../notes", "./a"})
  void aPathThatIsNotBelowTheRootOrGoesUpIsRefused(String name) throws IOException {
    assertRefused(Reason.OUTSIDE_WORKSPACE, root.resolve(name));
  }

  @Test
  void anotherFolderIsRefused() throws IOException {
    assertRefused(Reason.OUTSIDE_WORKSPACE, outside.resolve("notes"));
    // The name of the root is only the start of this one.
    assertRefused(Reason.OUTSIDE_WORKSPACE, root.resolveSibling("root2").resolve("notes"));
  }

  @Test
  void aRootThatIsALinkIsFollowed() throws IOException {
    Path link = Systems.link(root.resolveSibling("link"), root);
    assertEquals(
        new Outcome.Present(1), new WorkspaceFolder(List.of(link)).create(link.resolve("notes")));
    assertTrue(Files.isDirectory(root.resolve("notes"), LinkOption.NOFOLLOW_LINKS));
  }

  @Test
  void aRootThatIsNotThereIsNotMade() throws IOException {
    Files.delete(root);
    assertRefused(Reason.ROOT_NOT_FOUND, root.resolve("notes"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"link", "link/notes", "link/a/notes"})
  void aLinkThatLeadsOutsideIsNotFollowed(String name) throws IOException {
    Systems.link(root.resolve("link"), outside);
    assertRefused(Reason.SYMBOLIC_LINK, root.resolve(name));
  }

  @Test
  void aLinkThatLeadsNowhereIsNotFollowed() throws IOException {
    Systems.link(root.resolve("link"), outside.resolve("nothing"));
    assertRefused(Reason.SYMBOLIC_LINK, root.resolve("link"));
    assertRefused(Reason.SYMBOLIC_LINK, root.resolve("link/notes"));
  }

  @Test
  void aLinkThatStaysInsideIsFollowed() throws IOException {
    Files.createDirectory(root.resolve("a"));
    Systems.link(root.resolve("link"), root.resolve("a"));
    assertEquals(new Outcome.Present(1), create(root.resolve("link/notes")));
    assertTrue(Files.isDirectory(root.resolve("a/notes")));
  }

  /** Where letter case makes no other name, the folder that is there is taken. */
  @Test
  void aFolderInOtherLettersIsTheOneOfTheFileSystem() throws IOException {
    Files.createDirectory(root.resolve("Notes"));
    boolean same = Files.exists(root.resolve("notes"));
    assertEquals(new Outcome.Present(same ? 1 : 2), create(root.resolve("notes/deeper")));
    assertTrue(Files.isDirectory(root.resolve("notes/deeper")));
  }

  @Test
  void aFileInTheWayStays() throws IOException {
    Files.writeString(root.resolve("notes"), "x");
    assertRefused(Reason.NOT_A_FOLDER, root.resolve("notes"));
    assertRefused(Reason.NOT_A_FOLDER, root.resolve("notes/deeper"));
    assertEquals("x", Files.readString(root.resolve("notes")));
  }

  @Test
  void aParentThatCannotBeWrittenIsAFailure() throws IOException {
    Systems.needPosix(Systems.NO_PROTECTED_DIRECTORY);
    Path parent = Files.createDirectory(root.resolve("a"));
    Files.setPosixFilePermissions(parent, PosixFilePermissions.fromString("r-xr-xr-x"));
    try {
      Outcome.Failed failed =
          assertInstanceOf(Outcome.Failed.class, create(parent.resolve("b/notes")));
      assertEquals(0, failed.made());
      assertFalse(Files.exists(parent.resolve("b")));
    } finally {
      Files.setPosixFilePermissions(parent, PosixFilePermissions.fromString("rwx------"));
    }
  }

  // --- Another program ---------------------------------------------------------

  /** Does something just before the first folder is created. */
  private Outcome createWhile(Meddler other, Path folder) {
    boolean[] done = new boolean[1];
    FileOps ops =
        new FaultyFileOps(
            new RealFileOps(),
            call -> {
              if (call.kind() == Kind.CREATE_DIRECTORY && !done[0]) {
                done[0] = true;
                other.act();
              }
              return Action.PASS;
            });
    return new WorkspaceFolder(ops, List.of(root)).create(folder);
  }

  private interface Meddler {
    void run() throws IOException;

    default void act() {
      try {
        run();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }

  @Test
  void aFolderThatAppearsMeanwhileIsTaken() throws IOException {
    Path notes = root.resolve("notes");
    assertEquals(
        new Outcome.Present(1),
        createWhile(() -> Files.createDirectory(notes), notes.resolve("deeper")));
    assertTrue(Files.isDirectory(notes.resolve("deeper")));
  }

  @Test
  void aLinkThatAppearsMeanwhileIsNotFollowed() throws IOException {
    Path notes = root.resolve("notes");
    assertEquals(
        new Outcome.Refused(Reason.SYMBOLIC_LINK),
        createWhile(() -> Systems.link(notes, outside), notes.resolve("deeper")));
    assertFalse(Files.exists(outside.resolve("deeper")));
  }

  /** Between the two looks at a folder, a link takes its place. */
  @Test
  void aLinkThatTakesThePlaceOfAFolderIsNotFollowed() throws IOException {
    Path notes = Files.createDirectory(root.resolve("notes"));
    Meddler other =
        () -> {
          Files.delete(notes);
          Systems.link(notes, outside);
        };
    FileOps ops =
        new FaultyFileOps(
            new RealFileOps(),
            call -> {
              if (call.kind() == Kind.REAL_PATH && call.path().equals(notes)) {
                other.act();
              }
              return Action.PASS;
            });
    assertEquals(
        new Outcome.Refused(Reason.SYMBOLIC_LINK),
        new WorkspaceFolder(ops, List.of(root)).create(notes.resolve("deeper")));
    assertFalse(Files.exists(outside.resolve("deeper")));
  }

  @Test
  void aFileThatAppearsMeanwhileStays() throws IOException {
    Path notes = root.resolve("notes");
    assertEquals(
        new Outcome.Refused(Reason.NOT_A_FOLDER),
        createWhile(() -> Files.writeString(notes, "x"), notes));
    assertEquals("x", Files.readString(notes));
  }

  @Test
  void whateverFailsOnlyTheFoldersOfTheWayAreMade() throws IOException {
    int calls = 0;
    for (Action action : List.of(Action.FAIL_WITHOUT_EFFECT, Action.FAIL_AFTER_EFFECT)) {
      for (int at = 0; ; at++) {
        int failing = at;
        FaultyFileOps ops =
            new FaultyFileOps(
                new RealFileOps(), FaultyFileOps.when(call -> call.index() == failing, action));
        Outcome outcome = new WorkspaceFolder(ops, List.of(root)).create(root.resolve("a/b/notes"));
        if (ops.calls().size() <= at) {
          assertEquals(new Outcome.Present(3), outcome);
          break;
        }
        if (action == Action.FAIL_AFTER_EFFECT
            && ops.calls().get(at).kind() == Kind.STAT
            && outcome instanceof Outcome.Present) {
          // The name was missing: the answer was that already, and no fault came after it.
          clean();
          continue;
        }
        calls++;
        Outcome.Failed failed = assertInstanceOf(Outcome.Failed.class, outcome);
        List<String> way = List.of("a", "a/b", "a/b/notes");
        Set<String> left = all();
        left.removeAll(Set.of("root", "outside"));
        assertTrue(left.size() >= failed.made() && left.size() <= failed.made() + 1);
        for (int i = 0; i < left.size(); i++) {
          assertTrue(left.contains("root/" + way.get(i)));
        }
        clean();
      }
      clean();
    }
    assertTrue(calls > 20, "too few steps: " + calls);
  }

  private void clean() throws IOException {
    for (String name : List.of("a/b/notes", "a/b", "a")) {
      Files.deleteIfExists(root.resolve(name));
    }
  }

  // --- Loss of power -----------------------------------------------------------

  private static final Path DESK = Path.of("/desk").toAbsolutePath();

  /** How the second attempt goes about the folder. */
  private enum Second {
    CREATE,
    /** As the window does: it looks after a folder that is there, and creates one that is not. */
    KEEP
  }

  /** Whatever goes wrong before, a note that is said to be written is there, in its folder. */
  @ParameterizedTest
  @CsvSource({
    "notes, '', CREATE",
    "notes, '', KEEP",
    "a/b/notes, '', CREATE",
    "a/b/notes, '', KEEP",
    "a/b/notes, a, CREATE",
    "a/b/notes, a, KEEP"
  })
  void aNoteThatIsWrittenAfterASecondAttemptLasts(String name, String there, Second second)
      throws FileOpsException {
    Path folder = DESK.resolve(name);
    Path note = folder.resolve("x.org");
    CrashMatrix.Counts counts =
        CrashMatrix.check(
            () -> {
              MemoryFileOps drive = new MemoryFileOps(WriteSequence.CLOCK);
              drive.putDirectory(DESK.resolve(there));
              return drive;
            },
            ops -> {
              new WorkspaceFolder(ops, List.of(DESK)).create(folder);
              return secondAttempt(ops, folder, note, second);
            },
            (run, drive, powerLost) -> {
              if (run.result().orElse(false)) {
                assertEquals("* X\n", WriteSequence.text(drive, note));
              } else if (!powerLost) {
                // The program has stopped, or has said that it failed: the next session tries.
                assertTrue(secondAttempt(drive, folder, note, second), "another attempt");
                for (MemoryFileOps survivor : drive.afterPowerLoss()) {
                  assertEquals("* X\n", WriteSequence.text(survivor, note), "written, then lost");
                }
              }
            },
            2);
    assertTrue(counts.stopped() > 10, counts::toString);
  }

  /** Returns whether the note is said to be written. */
  private static boolean secondAttempt(FileOps ops, Path folder, Path note, Second second) {
    WorkspaceFolder store = new WorkspaceFolder(ops, List.of(DESK));
    Outcome outcome =
        second == Second.CREATE
            ? store.create(folder)
            : store.keep(folder).orElseGet(() -> store.create(folder));
    if (!(outcome instanceof Outcome.Present)) {
      return false;
    }
    try {
      if (WriteSequence.text(ops, note).equals("* X\n")) {
        // The attempt that wrote it did not say so: that is for the recovery.
        ops.forceDirectory(folder);
        return true;
      }
    } catch (FileOpsException e) {
      // It is not there.
    }
    return new AtomicReplace(ops).prepareNew(note, WriteSequence.bytes("* X\n"))
            instanceof AtomicReplace.Prepared prepared
        && prepared.commit() instanceof ReplaceOutcome.Replaced;
  }

  @Test
  void aFolderWhoseFlushFailsIsCounted() throws FileOpsException {
    MemoryFileOps drive = new MemoryFileOps(WriteSequence.CLOCK);
    drive.putDirectory(DESK);
    FaultyFileOps ops =
        new FaultyFileOps(
            drive,
            FaultyFileOps.when(
                call -> call.kind() == Kind.FORCE_DIRECTORY, Action.FAIL_WITHOUT_EFFECT));
    WorkspaceFolder store = new WorkspaceFolder(ops, List.of(DESK));
    for (int made : List.of(1, 0)) {
      Outcome outcome = store.create(DESK.resolve("notes"));
      assertEquals(made, assertInstanceOf(Outcome.Failed.class, outcome).made());
    }
  }

  /** One flush for a folder that is there, however deep, and none for a root. */
  @Test
  void toKeepAFolderMakesNothingAndCostsOneFlush() throws FileOpsException {
    MemoryFileOps drive = new MemoryFileOps(WriteSequence.CLOCK);
    drive.putDirectory(DESK.resolve("a/b"));
    FaultyFileOps ops = new FaultyFileOps(drive, _ -> Action.PASS);
    WorkspaceFolder store = new WorkspaceFolder(ops, List.of(DESK));
    assertEquals(java.util.Optional.empty(), store.keep(DESK.resolve("a/b/c")));
    assertEquals(java.util.Optional.of(new Outcome.Present(0)), store.keep(DESK));
    assertTrue(ops.calls().stream().noneMatch(call -> call.kind() == Kind.FORCE_DIRECTORY));
    assertEquals(java.util.Optional.of(new Outcome.Present(0)), store.keep(DESK.resolve("a/b")));
    assertEquals(
        List.of(DESK.resolve("a")),
        ops.calls().stream()
            .filter(call -> call.kind() == Kind.FORCE_DIRECTORY)
            .map(call -> call.path())
            .toList());
    assertTrue(ops.calls().stream().noneMatch(call -> call.kind().mutates()));
  }
}
