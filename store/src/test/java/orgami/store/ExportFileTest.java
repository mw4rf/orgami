package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.store.ExportFile.Outcome;
import orgami.store.ExportFile.Reason;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;

class ExportFileTest {
  private static final String MARK = "THE MARK OF AN EXPORT\r\n";
  private static final String OLD = MARK + "old\r\n";
  private static final String NEW = MARK + "new and longer\r\n";

  private static final Path DIRECTORY = Path.of("/data").toAbsolutePath();
  private static final Path TARGET = DIRECTORY.resolve("export.ics");
  private static final Path NEIGHBOUR = DIRECTORY.resolve("neighbour");

  // --- Every stop and every failure ----------------------------------------------

  @Test
  void aReplacedFileIsOldOrNewWhateverHappens() throws FileOpsException {
    CrashMatrix.Counts counts = matrix(Optional.of(OLD));

    assertEquals(new CrashMatrix.Counts(95, 38, 312), counts);
  }

  @Test
  void aCreatedFileIsAbsentOrNewWhateverHappens() throws FileOpsException {
    CrashMatrix.Counts counts = matrix(Optional.empty());

    assertEquals(new CrashMatrix.Counts(68, 27, 221), counts);
  }

  private static CrashMatrix.Counts matrix(Optional<String> old) throws FileOpsException {
    return CrashMatrix.check(
        () -> scene(old),
        ops -> write(ops, TARGET),
        (run, drive, powerLost) -> check(old, run, drive, powerLost),
        2);
  }

  private static void check(
      Optional<String> old, CrashMatrix.Run<Outcome> run, MemoryFileOps drive, boolean powerLost)
      throws FileOpsException {
    Optional<String> found = text(drive, TARGET);
    boolean moved = run.tookEffect(Kind.MOVE);
    boolean confirmed = run.result().orElse(null) instanceof Outcome.Written;
    if (moved && (!powerLost || confirmed)) {
      assertEquals(Optional.of(NEW), found);
    } else if (moved) {
      assertTrue(found.equals(old) || found.equals(Optional.of(NEW)), "neither old nor new");
    } else {
      assertEquals(old, found);
    }
    assertEquals(Optional.of("neighbour"), text(drive, NEIGHBOUR));

    boolean leftover = run.result().isEmpty();
    if (run.result().isPresent()) {
      switch (run.result().get()) {
        case Outcome.Written _ -> assertTrue(moved);
        case Outcome.Refused _ -> assertFalse(moved);
        case Outcome.NotWritten(_, Optional<Path> temp) -> {
          assertFalse(moved);
          leftover = temp.isPresent();
          assertTrue(!leftover || run.faults().size() == 2, "a temp file after one failure");
        }
        case Outcome.NotConfirmed _ -> leftover = !moved;
      }
    }
    for (Path path : drive.list(DIRECTORY)) {
      assertTrue(
          Set.of(TARGET, NEIGHBOUR).contains(path)
              || TempFileName.matches(path) && (leftover || powerLost),
          () -> "a stray file: " + path);
    }
  }

  // --- Another program -----------------------------------------------------------

  /** Whatever the change is, just before the file is looked at again. */
  @ParameterizedTest
  @ValueSource(strings = {"rewritten", "same size and time", "touched", "link", "removed"})
  void aFileThatChangesMeanwhileStays(String change) throws FileOpsException {
    MemoryFileOps memory = scene(Optional.of(OLD));
    String other = OLD.replace("old", "abc");
    Outcome outcome =
        write(
            before(
                Kind.FORCE,
                () -> {
                  switch (change) {
                    case "rewritten" -> memory.putFile(TARGET, bytes("foreign"));
                    case "same size and time" -> memory.rewriteFile(TARGET, bytes(other));
                    case "touched" -> memory.setModified(TARGET, Instant.EPOCH.plusSeconds(9));
                    case "link" -> memory.putLink(TARGET, NEIGHBOUR);
                    default -> memory.delete(TARGET);
                  }
                },
                memory),
            TARGET);

    assertEquals(new Outcome.Refused(Reason.CHANGED_MEANWHILE), outcome);
    Optional<String> expected =
        switch (change) {
          case "rewritten" -> Optional.of("foreign");
          case "same size and time" -> Optional.of(other);
          case "touched" -> Optional.of(OLD);
          case "link" -> Optional.of("neighbour");
          default -> Optional.empty();
        };
    assertEquals(expected, text(memory, TARGET));
    assertNoStrayFile(memory);
  }

  /** The name is a link while the temp file is prepared, and nothing is written behind it. */
  @Test
  void aLinkThatTakesTheNameIsNotFollowed() throws FileOpsException {
    MemoryFileOps memory = scene(Optional.of(OLD));
    memory.putFile(DIRECTORY.resolve("other"), bytes(OLD));

    Outcome outcome =
        write(
            before(
                Kind.IS_WRITABLE, () -> memory.putLink(TARGET, DIRECTORY.resolve("other")), memory),
            TARGET);

    assertEquals(new Outcome.Refused(Reason.CHANGED_MEANWHILE), outcome);
    assertEquals(Optional.of(OLD), text(memory, DIRECTORY.resolve("other")));
  }

  @Test
  void aFileMadeMeanwhileStays() throws FileOpsException {
    for (String made : List.of("foreign", OLD)) {
      MemoryFileOps memory = scene(Optional.empty());

      Outcome outcome =
          write(before(Kind.FORCE, () -> memory.putFile(TARGET, bytes(made)), memory), TARGET);

      assertEquals(new Outcome.Refused(Reason.CHANGED_MEANWHILE), outcome);
      assertEquals(Optional.of(made), text(memory, TARGET));
      assertNoStrayFile(memory);
    }
  }

  // --- Refusals ------------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {"", "THE MARK", "the mark of an export\r\nold", " " + MARK, "* a\n"})
  void aFileWithoutTheMarkStays(String content) throws FileOpsException {
    MemoryFileOps memory = scene(Optional.of(content));

    assertRefused(Reason.FOREIGN_FILE, memory, TARGET);
    assertEquals(Optional.of(content), text(memory, TARGET));
  }

  /** Even with the mark, and even if there is no such file. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "a.org", "A.ORG", ".org", "a.org_archive", "a.ORG_Archive", "a.org_archive.ics",
        "a.org_archive_2026", "a.org~", "a.org.~1~", "a.org_archive~", "#a.org#", "a.org "
      })
  void nothingHasTheNameOfAnOrgFile(String name) throws FileOpsException {
    if (!Systems.POSIX && name.endsWith(" ")) {
      // Windows has no such name at all.
      assertThrows(InvalidPathException.class, () -> DIRECTORY.resolve(name));
      return;
    }
    MemoryFileOps memory = scene(Optional.empty());
    Path path = DIRECTORY.resolve(name);

    assertRefused(Reason.ORG_NAME, memory, path);

    memory.putFile(path, bytes(OLD));
    assertRefused(Reason.ORG_NAME, memory, path);
    assertEquals(Optional.of(OLD), text(memory, path));
  }

  @ParameterizedTest
  @EnumSource
  void aFileOfTheWorkspaceStays(Alias alias) throws FileOpsException {
    MemoryFileOps memory = scene(Optional.of(OLD));
    memory.putLink(Path.of("/linked").toAbsolutePath(), DIRECTORY);
    Path elsewhere = Path.of("/elsewhere/a.txt").toAbsolutePath();
    FileSnapshot loaded =
        new FileSnapshot(
            alias == Alias.PATH ? TARGET : elsewhere,
            alias == Alias.REAL_PATH ? Optional.of(TARGET) : Optional.empty(),
            alias == Alias.IDENTITY ? Optional.of(memory.stat(TARGET)) : Optional.empty(),
            new UnreadContent(new ReadOnlyReason.WriteProtected()),
            List.of());
    TreeMap<Path, FileSnapshot> files = new TreeMap<>();
    files.put(loaded.path(), loaded);
    Path path = alias == Alias.REAL_PATH ? Path.of("/linked/export.ics").toAbsolutePath() : TARGET;

    assertEquals(
        new Outcome.Refused(Reason.WORKSPACE_FILE),
        new ExportFile(memory, path, bytes(MARK))
            .write(bytes(NEW), new WorkspaceSnapshot(files, List.of())));
    assertEquals(Optional.of(OLD), text(memory, TARGET));
  }

  /** By what the file system tells that a path is a file of the workspace. */
  private enum Alias {
    PATH,
    REAL_PATH,
    IDENTITY
  }

  @Test
  void aLinkStaysWhereverItLeads() throws FileOpsException {
    MemoryFileOps memory = scene(Optional.of(OLD));
    for (Path target : List.of(TARGET, NEIGHBOUR, DIRECTORY, DIRECTORY.resolve("missing"))) {
      Path link = DIRECTORY.resolve("link");
      memory.putLink(link, target);

      assertRefused(Reason.SYMBOLIC_LINK, memory, link);
      assertEquals(FileStat.Type.SYMBOLIC_LINK, memory.stat(link).type());
    }
    assertEquals(Optional.of(OLD), text(memory, TARGET));
  }

  @Test
  void aDirectoryStaysAndNoneIsMade() throws FileOpsException {
    MemoryFileOps memory = scene(Optional.empty());

    assertRefused(Reason.DIRECTORY, memory, DIRECTORY);
    assertRefused(Reason.DIRECTORY_NOT_FOUND, memory, DIRECTORY.resolve("missing/a.ics"));
    assertThrows(FileOpsException.class, () -> memory.stat(DIRECTORY.resolve("missing")));
  }

  @Test
  void aPipeStays() throws IOException, InterruptedException {
    Systems.needPosix("no pipe among the files");
    Path pipe = disk.resolve("pipe");
    assertEquals(0, new ProcessBuilder("mkfifo", pipe.toString()).start().waitFor());

    assertEquals(
        new Outcome.Refused(Reason.NOT_A_FILE),
        new ExportFile(pipe, bytes(MARK)).write(bytes(NEW), WorkspaceSnapshot.EMPTY));
  }

  @Test
  void aProtectedFileStays() throws FileOpsException {
    MemoryFileOps memory = scene(Optional.of(OLD));
    memory.setPermissions(TARGET, Set.of());

    assertInstanceOf(Outcome.NotWritten.class, write(memory, TARGET));
    assertNoStrayFile(memory);
  }

  /** There is no way to write anything without the mark. */
  @Test
  void theMarkIsRequired() {
    ExportFile file = new ExportFile(disk.resolve("a.ics"), bytes(MARK));

    assertThrows(
        IllegalArgumentException.class, () -> file.write(bytes("new"), WorkspaceSnapshot.EMPTY));
    for (byte[] mark : List.of(new byte[0], new byte[ExportFile.MIN_MARK - 1])) {
      assertThrows(
          IllegalArgumentException.class, () -> new ExportFile(disk.resolve("a.ics"), mark));
    }
    for (Path path : List.of(Path.of("a.ics"), Path.of("/").toAbsolutePath())) {
      assertThrows(IllegalArgumentException.class, () -> new ExportFile(path, bytes(MARK)));
    }
  }

  // --- A file that the user has chosen --------------------------------------------

  private static final Path CHOSEN = DIRECTORY.resolve("report.csv");

  /** Its pattern takes files whose name does not say that they are Org files. */
  private static final WorkspaceSettings WORKSPACE =
      new WorkspaceSettings(
          List.of(DIRECTORY), List.of("**/*.org", "**/*.txt"), List.of(), List.of(), 1_000);

  private static Outcome choose(FileOps ops, Path path, boolean replace) {
    return ExportFile.chosen(ops, path, replace, WORKSPACE)
        .write(bytes("a,b\r\n"), WorkspaceSnapshot.EMPTY);
  }

  @Test
  void aChosenFileIsMadeOrReplacedWithExactlyTheContent() throws FileOpsException {
    MemoryFileOps memory = scene(Optional.empty());

    assertEquals(new Outcome.Written(), choose(memory, CHOSEN, false));
    assertEquals(Optional.of("a,b\r\n"), text(memory, CHOSEN));

    memory.putFile(CHOSEN, bytes("foreign"));
    assertEquals(new Outcome.Written(), choose(memory, CHOSEN, true));
    assertEquals(Optional.of("a,b\r\n"), text(memory, CHOSEN));
    assertNoStrayFile(memory);
  }

  /** The user was not asked about the file, as it was not there. */
  @Test
  void aFileThatWasNotThereAtTheChoiceStays() throws FileOpsException {
    MemoryFileOps memory = scene(Optional.empty());
    memory.putFile(CHOSEN, bytes("foreign"));
    assertEquals(new Outcome.Refused(Reason.CHANGED_MEANWHILE), choose(memory, CHOSEN, false));
    assertEquals(Optional.of("foreign"), text(memory, CHOSEN));

    memory.delete(CHOSEN);
    FileOps late = before(Kind.FORCE, () -> memory.putFile(CHOSEN, bytes("late")), memory);
    assertEquals(new Outcome.Refused(Reason.CHANGED_MEANWHILE), choose(late, CHOSEN, false));
    assertEquals(Optional.of("late"), text(memory, CHOSEN));
    assertNoStrayFile(memory);
  }

  /** The agreement to lose a file is about none of these. */
  @Test
  void aChosenFileIsNeverAnOrgFileNorOneOfTheWorkspaceNorALink() throws FileOpsException {
    MemoryFileOps memory = scene(Optional.empty());
    memory.putLink(DIRECTORY.resolve("link.csv"), NEIGHBOUR);
    for (var expected :
        List.of(
            Map.entry("a.org", Reason.ORG_NAME),
            Map.entry("a.org_archive", Reason.ORG_NAME),
            Map.entry("notes.txt", Reason.WORKSPACE_FILE),
            Map.entry("link.csv", Reason.SYMBOLIC_LINK))) {
      Path path = DIRECTORY.resolve(expected.getKey());
      List<Path> before = memory.list(DIRECTORY);
      assertEquals(new Outcome.Refused(expected.getValue()), choose(memory, path, true));
      assertEquals(before, memory.list(DIRECTORY));
      if (expected.getValue() != Reason.SYMBOLIC_LINK) {
        memory.putFile(path, bytes("* a"));
        assertEquals(new Outcome.Refused(expected.getValue()), choose(memory, path, true));
        assertEquals(Optional.of("* a"), text(memory, path));
      }
    }
    assertEquals(Optional.of("neighbour"), text(memory, NEIGHBOUR));
  }

  private static final Path LINKED = Path.of("/linked").toAbsolutePath();
  private static final Path ELSEWHERE = Path.of("/elsewhere").toAbsolutePath();

  /**
   * A file that does not exist yet has no identity: only its names tell that a workspace would load
   * it. {@code /linked} and {@code /other} lead to {@code /data}, and the folder {@code side} in it
   * to {@code /elsewhere}.
   */
  @ParameterizedTest
  @CsvSource({
    "/data,   /data/new.txt",
    // A linked root reached by its real folder, and a real root reached through a link.
    "/linked, /data/new.txt",
    "/data,   /linked/new.txt",
    // Neither the root nor the path given is the real one.
    "/linked, /other/new.txt",
    // A link in the middle: the real path is outside of every root.
    "/data,   /data/side/new.txt",
    "/linked, /linked/side/new.txt",
    "/linked, /data/side/new.txt",
    // A root that is itself behind the link in the middle.
    "/elsewhere, /linked/side/new.txt"
  })
  void aNameThatTheWorkspaceWouldTakeIsRefusedByAnyWay(Path root, Path chosen)
      throws FileOpsException {
    MemoryFileOps memory = linkedScene();
    List<Path> data = memory.list(DIRECTORY);

    Outcome outcome =
        ExportFile.chosen(memory, chosen.toAbsolutePath(), true, taking(root.toAbsolutePath()))
            .write(bytes("a"), WorkspaceSnapshot.EMPTY);

    assertEquals(new Outcome.Refused(Reason.WORKSPACE_FILE), outcome);
    assertEquals(data, memory.list(DIRECTORY));
    assertEquals(List.of(), memory.list(ELSEWHERE));
  }

  /** The same ways, for a name that no pattern takes, and beside a root that does not exist. */
  @ParameterizedTest
  @ValueSource(strings = {"/data/new.csv", "/linked/new.csv", "/linked/side/new.csv"})
  void aNameThatTheWorkspaceLeavesIsWrittenByAnyWay(Path chosen) throws FileOpsException {
    MemoryFileOps memory = linkedScene();

    Outcome outcome =
        ExportFile.chosen(
                memory,
                chosen.toAbsolutePath(),
                false,
                taking(Path.of("/missing").toAbsolutePath(), LINKED))
            .write(bytes("a"), WorkspaceSnapshot.EMPTY);

    assertEquals(new Outcome.Written(), outcome);
    assertEquals(Optional.of("a"), text(memory, chosen.toAbsolutePath()));
  }

  private static MemoryFileOps linkedScene() throws FileOpsException {
    MemoryFileOps memory = scene(Optional.empty());
    memory.putDirectory(ELSEWHERE);
    memory.putLink(LINKED, DIRECTORY);
    memory.putLink(Path.of("/other").toAbsolutePath(), DIRECTORY);
    memory.putLink(DIRECTORY.resolve("side"), ELSEWHERE);
    return memory;
  }

  private static WorkspaceSettings taking(Path... roots) {
    return new WorkspaceSettings(List.of(roots), List.of("**/*.txt"), List.of(), List.of(), 1_000);
  }

  /** The same steps as for a file with a mark: old or new as a whole, whatever stops them. */
  @Test
  void aChosenFileIsOldOrNewWhateverHappens() throws FileOpsException {
    for (Optional<String> old : List.of(Optional.of("foreign"), Optional.<String>empty())) {
      CrashMatrix.Counts counts =
          CrashMatrix.check(
              () -> scene(old),
              ops ->
                  ExportFile.chosen(ops, TARGET, old.isPresent(), WORKSPACE)
                      .write(bytes(NEW), WorkspaceSnapshot.EMPTY),
              (run, drive, powerLost) -> check(old, run, drive, powerLost),
              2);
      assertTrue(counts.stopped() > 20, counts::toString);
    }
  }

  /**
   * A second name of an Org file, which the user agreed to lose. A loaded file is told by its
   * identity. One that is not loaded only loses that name, as nothing is written into a file that
   * exists.
   */
  @Test
  void anOrgFileIsNotWrittenThroughAHardLink() throws IOException {
    Systems.needPosix("no identity of a file, by which a second name of it is known");
    Path org = Files.writeString(disk.resolve("a.org"), "* a\n");
    Path link = Files.createLink(disk.resolve("report.csv"), org);
    WorkspaceSettings settings =
        new WorkspaceSettings(List.of(disk), List.of("**/*.org"), List.of(), List.of(), 1_000);
    ExportFile file = ExportFile.chosen(link, true, settings);
    FileSnapshot loaded =
        new FileSnapshot(
            org,
            Optional.empty(),
            Optional.of(stat(org)),
            new UnreadContent(new ReadOnlyReason.WriteProtected()),
            List.of());
    TreeMap<Path, FileSnapshot> files = new TreeMap<>(Map.of(org, loaded));

    assertEquals(
        new Outcome.Refused(Reason.WORKSPACE_FILE),
        file.write(bytes("b"), new WorkspaceSnapshot(files, List.of())));
    assertEquals("* a\n", Files.readString(link));
    assertEquals("* a\n", Files.readString(org));

    assertEquals(new Outcome.Written(), file.write(bytes("b"), WorkspaceSnapshot.EMPTY));
    assertEquals("b", Files.readString(link));
    assertEquals("* a\n", Files.readString(org));
  }

  private static FileStat stat(Path file) {
    try {
      return new RealFileOps().stat(file);
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
  }

  // --- On the disk -----------------------------------------------------------------

  @TempDir private Path disk;

  @Test
  void aFileIsMadeThenReplacedOnTheDisk() throws IOException {
    Path folder = Files.createDirectory(disk.resolve("example.org"));
    Path path = Systems.link(disk.resolve("linked"), folder).resolve("export.ics");
    ExportFile file = new ExportFile(path, bytes(MARK));

    for (String content : List.of(OLD, NEW)) {
      assertEquals(new Outcome.Written(), file.write(bytes(content), WorkspaceSnapshot.EMPTY));
      assertEquals(content, Files.readString(path));
      try (var names = Files.list(folder)) {
        assertEquals(1, names.count());
      }
    }
  }

  // --- Helpers ---------------------------------------------------------------------

  private interface Intrusion {
    void run() throws FileOpsException;
  }

  /** Plays another program just before the first call of a kind. */
  private static FileOps before(Kind kind, Intrusion intrusion, MemoryFileOps memory) {
    boolean[] done = {false};
    return new FaultyFileOps(
        memory,
        call -> {
          if (call.kind() == kind && !done[0]) {
            done[0] = true;
            try {
              intrusion.run();
            } catch (FileOpsException e) {
              throw new AssertionError(e);
            }
          }
          return Action.PASS;
        });
  }

  /** The file may go to another machine; one that is there keeps its name. */
  @ParameterizedTest
  @ValueSource(strings = {"con.ics", "a?.ics", "a.ics."})
  void aNameThatWindowsDoesNotHaveIsRefusedForANewFileOnly(String name) throws FileOpsException {
    if (!canBeNamed(name)) {
      return;
    }
    MemoryFileOps memory = scene(Optional.empty());
    Path file = DIRECTORY.resolve(name);

    assertEquals(new Outcome.Refused(Reason.FILE_NAME), write(memory, file));
    assertEquals(Optional.empty(), text(memory, file));

    memory.putFile(file, bytes(OLD));
    assertEquals(new Outcome.Written(), write(memory, file));
    assertEquals(Optional.of(NEW), text(memory, file));
  }

  private static boolean canBeNamed(String name) {
    try {
      Path.of(name);
      return true;
    } catch (java.nio.file.InvalidPathException e) {
      return false;
    }
  }

  private static Outcome write(FileOps ops, Path path) {
    return new ExportFile(ops, path, bytes(MARK)).write(bytes(NEW), WorkspaceSnapshot.EMPTY);
  }

  private static void assertRefused(Reason reason, MemoryFileOps memory, Path path)
      throws FileOpsException {
    List<Path> before = memory.list(DIRECTORY);
    assertEquals(new Outcome.Refused(reason), write(memory, path));
    assertEquals(before, memory.list(DIRECTORY));
  }

  private static void assertNoStrayFile(MemoryFileOps memory) throws FileOpsException {
    assertTrue(memory.list(DIRECTORY).stream().noneMatch(TempFileName::matches));
  }

  private static MemoryFileOps scene(Optional<String> old) {
    MemoryFileOps memory = new MemoryFileOps(() -> Instant.EPOCH);
    memory.putDirectory(DIRECTORY);
    old.ifPresent(content -> memory.putFile(TARGET, bytes(content)));
    memory.putFile(NEIGHBOUR, bytes("neighbour"));
    return memory;
  }

  private static Optional<String> text(FileOps ops, Path path) throws FileOpsException {
    try {
      return Optional.of(new String(ops.read(path), StandardCharsets.UTF_8));
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return Optional.empty();
      }
      throw e;
    }
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }
}
