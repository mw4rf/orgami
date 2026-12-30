package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.store.Desk.APPLICATION;
import static orgami.store.Desk.FILE;
import static orgami.store.Desk.OLD;
import static orgami.store.Desk.ORG;
import static orgami.store.Desk.OTHER;
import static orgami.store.Desk.OTHER_OLD;
import static orgami.store.Desk.addLine;
import static orgami.store.Desk.await;
import static orgami.store.WriteSequence.bytes;
import static orgami.store.WriteSequence.text;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.FileOperation.CreateFolder;
import orgami.store.FileOperation.MoveFile;
import orgami.store.FileOperation.RestoreFile;
import orgami.store.FileOperation.TrashFile;
import orgami.store.FileResult.Done;
import orgami.store.FileResult.HalfDone;
import orgami.store.FileResult.NothingDone;
import orgami.store.Refusal.Plain;
import orgami.store.WriteCoordinator.Course;
import orgami.store.WriteCoordinator.UndoRefusals;
import orgami.store.WriteResult.Refused;

/** What the operations on files and folders do, refuse, and tell (DEC-043). */
class FileCommandsTest {
  private static final Path SUB = ORG.resolve("sub");
  private static final Path DEEP = SUB.resolve("deep.org");
  private static final Path ARCHIVE = ORG.resolve("notes.org_archive");
  private static final Path RENAMED = ORG.resolve("renamed.org");
  private static final Path LOCK = ORG.resolve(".#notes.org");

  private final MemoryFileOps memory = Desk.drive();
  private Desk desk;

  @BeforeEach
  void open() {
    memory.putDirectory(SUB);
    memory.putFile(DEEP, bytes("* Deep\n"));
    memory.putFile(ARCHIVE, bytes("* Old\n"));
    desk = new Desk(memory, 1);
    await(desk.workspace.refresh());
  }

  private static MoveFile move(Path file, String content, Path to) {
    return new MoveFile(file, to, Fingerprint.of(bytes(content)), false);
  }

  private FileResult submit(FileOperation operation) {
    return await(desk.coordinator.submit(FileCommand.of(operation)));
  }

  private Done done(FileOperation operation) {
    FileResult result = submit(operation);
    return assertInstanceOf(Done.class, result, () -> result.toString());
  }

  private Done undo(FileUndo undo) {
    return assertInstanceOf(Done.class, await(desk.coordinator.undo(undo)));
  }

  private FileOperation moveFolder(Path folder, Path to) {
    return FileOperation.moveFolder(desk.workspace.current(), folder, to);
  }

  private void assertRefused(Refusal reason, FileOperation operation) throws FileOpsException {
    Map<Path, String> before = snapshot();
    FileResult result = submit(operation);
    assertEquals(new Refused(List.of(reason)), assertInstanceOf(NothingDone.class, result).why());
    // What a question would say is what happens.
    assertEquals(
        List.of(reason),
        assertInstanceOf(
                FilePreview.Refused.class,
                await(desk.coordinator.dryRun(FileCommand.of(operation))))
            .reasons());
    assertEquals(before, snapshot());
  }

  private Map<Path, String> snapshot() throws FileOpsException {
    return snapshot(memory, ORG);
  }

  private static Map<Path, String> snapshot(FileOps ops, Path directory) throws FileOpsException {
    Map<Path, String> found = new TreeMap<>();
    for (Path path : ops.list(directory)) {
      switch (ops.stat(path).type()) {
        case DIRECTORY -> {
          found.put(path, "a folder");
          found.putAll(snapshot(ops, path));
        }
        case FILE -> found.put(path, text(ops, path));
        default -> found.put(path, "a link");
      }
    }
    return found;
  }

  private List<TrashedFile> trash() {
    return assertInstanceOf(TrashList.Found.class, await(desk.coordinator.trash())).files();
  }

  private Set<Path> shown() {
    return desk.workspace.current().files().keySet();
  }

  // --- What is done ----------------------------------------------------------

  @Test
  void aFileIsRenamedUndoneAndRedone() throws FileOpsException {
    Object identity = memory.stat(FILE).identity();

    Done done = done(move(FILE, OLD, RENAMED));

    assertEquals(OLD, text(memory, RENAMED));
    assertEquals(identity, memory.stat(RENAMED).identity(), "copied");
    assertEquals("rename-file", done.undo().operation());
    assertEquals(List.of(RENAMED), done.files().stream().map(FileSnapshot::path).toList());
    assertEquals(Set.of(RENAMED, OTHER, DEEP, ARCHIVE), shown());

    Done undone = undo(done.undo());
    assertEquals(OLD, text(memory, FILE));
    assertEquals(Course.UNDO, undone.undo().course());
    assertEquals(Set.of(FILE, OTHER, DEEP, ARCHIVE), shown());

    Done redone = undo(undone.undo());
    assertEquals(OLD, text(memory, RENAMED));
    assertEquals(Course.REDO, redone.undo().course());
    undo(redone.undo());
    assertEquals(OLD, text(memory, FILE));
  }

  @Test
  void aFolderIsMadeAndAFileMovedIntoIt() throws FileOpsException {
    Path made = SUB.resolve("made");
    Done folder = done(new CreateFolder(made));
    Done file = done(move(FILE, OLD, made.resolve("notes.org")));
    assertEquals("move-file", file.undo().operation());
    assertEquals(OLD, text(memory, made.resolve("notes.org")));

    // A folder that something is in stays.
    assertEquals(
        Refused.because(new Refusal.ByOperation(UndoRefusals.CHANGED_SINCE)),
        assertInstanceOf(NothingDone.class, await(desk.coordinator.undo(folder.undo()))).why());
    undo(file.undo());
    Done gone = undo(folder.undo());
    assertFalse(memory.list(SUB).contains(made));
    undo(gone.undo());
    assertTrue(memory.list(SUB).contains(made));
  }

  @Test
  void aFolderGoesWithAllItsFilesAndItsArchives() throws FileOpsException {
    Path archive = SUB.resolve("deep.org_archive");
    memory.putFile(archive, bytes("* Kept\n"));
    memory.putFile(SUB.resolve("picture.png"), bytes("png"));
    await(desk.workspace.refresh());
    Path to = ORG.resolve("elsewhere");

    Done done = done(moveFolder(SUB, to));

    assertEquals("rename-folder", done.undo().operation());
    assertEquals("* Deep\n", text(memory, to.resolve("deep.org")));
    assertEquals("* Kept\n", text(memory, to.resolve("deep.org_archive")));
    assertEquals("png", text(memory, to.resolve("picture.png")));
    assertFalse(memory.list(ORG).contains(SUB));
    assertTrue(shown().contains(to.resolve("deep.org")));
    assertTrue(shown().stream().noneMatch(path -> path.startsWith(SUB)));

    // What was written in it since goes back with it.
    memory.putFile(to.resolve("later.org"), bytes("* Later\n"));
    undo(done.undo());
    assertEquals("* Later\n", text(memory, SUB.resolve("later.org")));
    assertEquals("* Deep\n", text(memory, DEEP));
  }

  @Test
  void aFileGoesToTheTrashAndBack() throws FileOpsException {
    Done first = done(new TrashFile(FILE, Fingerprint.of(bytes(OLD)), false));
    done(new TrashFile(DEEP, Fingerprint.of(bytes("* Deep\n")), false));

    assertEquals(List.of(), first.files());
    List<TrashedFile> trash = trash();
    assertEquals(List.of(DEEP, FILE), trash.stream().map(TrashedFile::file).toList());
    assertEquals(OLD, text(memory, trash.getLast().place()));
    assertEquals(FILE.getFileName(), trash.getLast().place().getFileName());
    assertTrue(trash.getLast().place().startsWith(APPLICATION));
    assertEquals(Set.of(OTHER, ARCHIVE), shown());

    Done restored = done(new RestoreFile(trash.getLast()));
    assertEquals(OLD, text(memory, FILE));
    assertEquals(List.of(DEEP), trash().stream().map(TrashedFile::file).toList());
    assertTrue(shown().contains(FILE));

    undo(restored.undo());
    assertEquals(trash, trash());
    // The first command left the file where it is again.
    undo(first.undo());
    assertEquals(OLD, text(memory, FILE));
  }

  /** Gives the folder a picture, a link and a folder with nothing in it. */
  private void fillSub() {
    memory.putFile(SUB.resolve("inner").resolve("a.png"), bytes("png"));
    memory.putDirectory(SUB.resolve("nothing"));
    memory.putLink(SUB.resolve("up"), OTHER);
    await(desk.workspace.refresh());
  }

  private FileOperation trashSub() {
    return FileOperation.trashFolder(desk.workspace.current(), SUB);
  }

  @Test
  void aFolderGoesToTheTrashAndBack() throws FileOpsException {
    fillSub();
    for (boolean volumes : new boolean[] {false, true}) {
      if (volumes) {
        memory.putVolume(APPLICATION);
      }
      Map<Path, String> before = snapshot();
      Set<Path> shown = shown();

      Done first = done(trashSub());
      assertEquals("trash-folder", first.undo().operation());
      assertEquals(List.of(), first.files());
      TrashedFile trashed = trash().getFirst();
      assertEquals(SUB, trashed.file());
      assertEquals(Optional.of(new TrashedFile.Contents(1, 2)), trashed.folder());
      assertFalse(memory.list(ORG).contains(SUB));
      assertEquals(Set.of(FILE, OTHER, ARCHIVE), shown());

      Done restored = done(new RestoreFile(trashed));
      assertEquals("restore-folder", restored.undo().operation());
      assertEquals(before, snapshot());
      assertEquals(shown, shown());
      assertEquals(List.of(), trash());

      undo(restored.undo());
      assertEquals(List.of(trashed), trash());
      undo(first.undo());
      assertEquals(before, snapshot());
      assertEquals(shown, shown());
    }
  }

  /** Never a half of it, and never one in another. */
  @Test
  void aFolderIsNotRestoredOverAnother() throws FileOpsException {
    fillSub();
    done(trashSub());
    TrashedFile trashed = trash().getFirst();
    memory.putFile(ORG.resolve("Sub").resolve("new.org"), bytes("* New\n"));
    assertRefused(Plain.FILE_EXISTS, new RestoreFile(trashed));
    assertEquals(List.of(trashed), trash());
  }

  @Test
  void aFolderThatHoldsWhatMustStayIsNotTrashed() throws FileOpsException {
    assertRefused(Plain.ROOT_FOLDER, FileOperation.trashFolder(desk.workspace.current(), ORG));

    Path archive = SUB.resolve("deep.org_archive");
    memory.putFile(archive, bytes("* Kept\n"));
    await(desk.workspace.refresh());
    assertRefused(new Refusal.ReadOnlyFile(new ReadOnlyReason.Archive()), trashSub());
    memory.delete(archive);
    await(desk.workspace.refresh());

    FileOperation shown = trashSub();
    memory.putFile(DEEP, bytes("* Deeper\n"));
    assertRefused(Plain.CHANGED_SINCE_READ, shown);
    memory.putFile(DEEP, bytes("* Deep\n"));
    memory.putFile(SUB.resolve("new.org"), bytes("* New\n"));
    assertRefused(Plain.CHANGED_SINCE_READ, shown);
    memory.delete(SUB.resolve("new.org"));

    memory.setPermissions(DEEP, PosixFilePermissions.fromString("r--------"));
    await(desk.workspace.refresh());
    assertRefused(new Refusal.ReadOnlyFile(new ReadOnlyReason.WriteProtected()), trashSub());
    memory.setPermissions(DEEP, PosixFilePermissions.fromString("rw-------"));
    await(desk.workspace.refresh());

    // A repository, and a file that names one, at any depth.
    Path git = SUB.resolve("inner").resolve(".git");
    memory.putFile(git, bytes("gitdir: x"));
    assertRefused(Plain.GIT_FOLDER, trashSub());
    memory.delete(git);
    memory.putDirectory(SUB.resolve(".Git"));
    assertRefused(Plain.GIT_FOLDER, trashSub());
  }

  @Test
  void aFolderBehindALinkIsNotTrashed() throws FileOpsException {
    Path far = Path.of("/far").toAbsolutePath();
    memory.putFile(far.resolve("in").resolve("a.org"), bytes("* A\n"));
    Path link = ORG.resolve("link");
    memory.putLink(link, far);
    await(desk.workspace.refresh());
    for (Path folder : List.of(link, link.resolve("in"))) {
      assertRefused(
          Plain.SYMBOLIC_LINK, FileOperation.trashFolder(desk.workspace.current(), folder));
    }
  }

  @Test
  void whatOrgamiKeepsStaysWhereItIs() throws FileOpsException {
    Path ours = SUB.resolve("ours");
    memory.putDirectory(ours);
    Workspace workspace =
        new Workspace(memory, Desk.settings(), SyntaxResolver.DEFAULTS, Runnable::run);
    FilePlanner planner =
        new FilePlanner(
            workspace,
            WritePolicy.ALWAYS,
            Optional.of(new Trash(new SafetyDirectory(memory, ours), WriteSequence.CLOCK)));
    Map<Path, Fingerprint> seen = Map.of(DEEP, Fingerprint.of(bytes("* Deep\n")));
    for (FileOperation operation :
        List.of(
            new FileOperation.TrashFolder(SUB, seen, false),
            new FileOperation.MoveFolder(SUB, ORG.resolve("x"), seen, false),
            new FileOperation.TrashFolder(ours, Map.of(), false))) {
      assertEquals(
          new FilePlanner.Planned.Refused(operation.subject(), List.of(Plain.OWN_FILES)),
          planner.plan(FilePlanner.Wanted.of(operation)));
    }
  }

  @Test
  void aFileIsNotRestoredOverAnother() throws FileOpsException {
    done(new TrashFile(FILE, Fingerprint.of(bytes(OLD)), false));
    memory.putFile(ORG.resolve("Notes.org"), bytes("* New\n"));

    assertRefused(Plain.FILE_EXISTS, new RestoreFile(trash().getFirst()));
    assertEquals(OLD, text(memory, trash().getFirst().place()));
  }

  @Test
  void onlyAFileOfTheTrashIsRestored() throws FileOpsException {
    Path foreign = APPLICATION.resolve("else.org");
    memory.putFile(foreign, bytes("x"));

    assertRefused(
        Plain.NOT_IN_WORKSPACE,
        new RestoreFile(new TrashedFile(foreign, RENAMED, WriteSequence.CLOCK.instant())));
  }

  /** Whatever a caller says of a place: its record names the file, or it is none. */
  @Test
  void onlyWhatTheTrashListsIsRestored() throws FileOpsException {
    Path elsewhere = Path.of("/elsewhere").toAbsolutePath();
    memory.putDirectory(elsewhere);
    memory.putFile(elsewhere.resolve("foreign.org"), bytes("* Foreign\n"));
    done(new TrashFile(FILE, Fingerprint.of(bytes(OLD)), false));
    TrashedFile real = trash().getFirst();
    Path root = APPLICATION.resolve("trash");
    Path number = real.place().getParent();
    memory.putFile(number.resolve("else.org"), bytes("* Else\n"));
    memory.putFile(root.resolve("loose.org"), bytes("* Loose\n"));
    memory.putLink(root.resolve("0000000007"), elsewhere);
    memory.putFile(
        elsewhere.resolve("trashed.toml"),
        text(memory, number.resolve("trashed.toml"))
            .replace("notes.org", "foreign.org")
            .getBytes(StandardCharsets.UTF_8));

    for (TrashedFile forged :
        List.of(
            new TrashedFile(
                root.resolve("..").resolve("..").resolve("elsewhere").resolve("foreign.org"),
                RENAMED,
                real.time()),
            new TrashedFile(
                root.resolve("0000000007").resolve("foreign.org"),
                ORG.resolve("foreign.org"),
                real.time()),
            new TrashedFile(number.resolve("else.org"), RENAMED, real.time()),
            new TrashedFile(root.resolve("loose.org"), RENAMED, real.time()),
            new TrashedFile(real.place(), RENAMED, real.time()))) {
      assertRefused(Plain.NOT_IN_WORKSPACE, new RestoreFile(forged));
    }
    done(new RestoreFile(real));
    assertEquals(OLD, text(memory, FILE));
  }

  @Test
  void onlyAFolderThatTheTrashListsIsRestored() throws FileOpsException {
    done(FileOperation.trashFolder(desk.workspace.current(), SUB));
    TrashedFile real = trash().getFirst();
    assertTrue(real.isFolder());
    Path moved = ORG.resolve("moved");
    Path number = real.place().getParent();
    for (Path place :
        List.of(
            real.place(),
            number,
            number.getParent(),
            number.resolve("..").resolve(number.getFileName()).resolve("sub"))) {
      assertRefused(
          Plain.NOT_IN_WORKSPACE,
          new RestoreFile(new TrashedFile(place, moved, real.time(), real.folder())));
    }
    for (Path place : List.of(real.place(), number.resolve("new"))) {
      assertRefused(
          Plain.NOT_IN_WORKSPACE, new FileOperation.MoveFolder(place, moved, Map.of(), false));
      assertRefused(Plain.NOT_IN_WORKSPACE, new FileOperation.TrashFolder(place, Map.of(), false));
    }
    done(new RestoreFile(real));
    assertEquals("* Deep\n", text(memory, DEEP));
  }

  @Test
  void anUndoPutsNothingElseIntoTheTrash() throws FileOpsException {
    Done done = done(move(FILE, OLD, RENAMED));
    done(new TrashFile(OTHER, Fingerprint.of(bytes(OTHER_OLD)), false));
    Path place = trash().getFirst().place();
    undo(done(new RestoreFile(trash().getFirst())).undo());
    FileUndo.Step step = done.undo().steps().getFirst();
    FileUndo forged =
        new FileUndo(
            "move-file",
            Course.CHANGE,
            List.of(
                new FileUndo.Step(
                    step.transaction(), place.resolveSibling("x.org"), Optional.of(RENAMED))));
    assertEquals(
        new Refused(List.of(Plain.NOT_IN_WORKSPACE)),
        assertInstanceOf(NothingDone.class, await(desk.coordinator.undo(forged))).why());
    assertEquals(OLD, text(memory, RENAMED));
  }

  @Test
  void aDamagedRecordHidesNoOtherFile() throws FileOpsException {
    done(new TrashFile(FILE, Fingerprint.of(bytes(OLD)), false));
    done(new TrashFile(OTHER, Fingerprint.of(bytes(OTHER_OLD)), false));
    List<TrashedFile> files = trash();
    Path record = files.getFirst().place().resolveSibling("trashed.toml");
    String good = text(memory, record);
    String name = "file = \"";
    int at = good.indexOf(name) + name.length();
    String after = good.substring(good.indexOf('\n', at));

    assertTrash(files, 0);
    for (String damaged :
        List.of(
            "",
            "\n\n",
            good.substring(0, at) + "/\"" + after,
            good.substring(0, at) + "\\uZZZZ\"" + after,
            good.substring(0, at) + "a\\u0000b\"" + after,
            good.substring(0, at) + "\"" + after,
            good.substring(0, at) + "other.org\"" + after,
            good.replace("other.org", "another.org"),
            good.substring(0, good.length() - 9))) {
      memory.putFile(record, bytes(damaged));
      assertTrash(files.subList(1, 2), 1);
    }
    // One that cannot be read at all, and one that is gone.
    memory.putFile(record, bytes(good));
    memory.setPermissions(record, PosixFilePermissions.fromString("---------"));
    assertTrash(files.subList(1, 2), 1);
    memory.delete(record);
    assertTrash(files.subList(1, 2), 1);
    memory.putFile(record, bytes(good));
    assertTrash(files, 0);

    // A place from which the file has gone back has lost nothing.
    done(new RestoreFile(files.getFirst()));
    memory.putFile(record, bytes("x"));
    memory.putFile(record.resolveSibling(".DS_Store"), bytes("x"));
    assertTrash(files.subList(1, 2), 0);
  }

  private void assertTrash(List<TrashedFile> files, int unreadable) {
    assertEquals(new TrashList.Found(files, unreadable), await(desk.coordinator.trash()));
  }

  /** Whatever a record holds, by chance or by a damage to a good one, the other is listed. */
  @Test
  void anyBytesMayBeInTheRecord() throws FileOpsException {
    done(new TrashFile(FILE, Fingerprint.of(bytes(OLD)), false));
    done(new TrashFile(OTHER, Fingerprint.of(bytes(OTHER_OLD)), false));
    List<TrashedFile> files = trash();
    Path record = files.getFirst().place().resolveSibling("trashed.toml");
    byte[] good = memory.read(record);
    for (int seed = 0; seed < 5_000; seed++) {
      Random random = new Random(seed);
      byte[] bytes = good.clone();
      if (seed % 5 == 0) {
        bytes = new byte[random.nextInt(200)];
        random.nextBytes(bytes);
      } else {
        String signs = "\"\\u/\n0 .=:\0\u007f";
        for (int i = random.nextInt(4); i >= 0; i--) {
          bytes[random.nextInt(bytes.length)] = (byte) signs.charAt(random.nextInt(signs.length()));
        }
      }
      memory.putFile(record, bytes);
      TrashList.Found found =
          assertInstanceOf(TrashList.Found.class, await(desk.coordinator.trash()), "seed " + seed);
      assertEquals(files.getLast(), found.files().getLast(), "seed " + seed);
    }
  }

  @Test
  void maintenanceNeverEmptiesTheTrash() throws FileOpsException {
    done(new TrashFile(FILE, Fingerprint.of(bytes(OLD)), false));
    for (long session = 2; session < 5; session++) {
      Desk later = new Desk(memory, session * 1_000_000);
      await(later.coordinator.started());
      desk = later;
      assertEquals(1, trash().size());
      await(later.coordinator.shutDown());
    }
  }

  @Test
  void theLetterCaseOfANameIsChanged() throws FileOpsException {
    Path upper = ORG.resolve("NOTES.org");
    Done done = done(move(FILE, OLD, upper));
    assertEquals(OLD, text(memory, upper));
    assertEquals(Optional.of(upper.toString()), written(ORG, "notes.org"));
    assertEquals(List.of(upper.toString()), shownAs("notes.org"));
    undo(done.undo());
    assertEquals(OLD, text(memory, FILE));
    assertEquals(Optional.of(FILE.toString()), written(ORG, "notes.org"));
    assertEquals(List.of(FILE.toString()), shownAs("notes.org"));
  }

  @Test
  void theLetterCaseOfAFolderIsChanged() throws FileOpsException {
    Path upper = ORG.resolve("SUB");
    Done done = done(moveFolder(SUB, upper));
    assertEquals(Optional.of(upper.toString()), written(ORG, "sub"));
    assertEquals(List.of(upper.resolve("deep.org").toString()), shownAs("deep.org"));
    undo(done.undo());
    assertEquals(Optional.of(SUB.toString()), written(ORG, "sub"));
    assertEquals(List.of(DEEP.toString()), shownAs("deep.org"));
  }

  /** A name as the directory has it: paths that differ by their letters may be equal. */
  private Optional<String> written(Path directory, String name) throws FileOpsException {
    return memory.list(directory).stream()
        .filter(path -> path.getFileName().toString().equalsIgnoreCase(name))
        .map(Path::toString)
        .collect(java.util.stream.Collectors.reducing((_, _) -> "two of them"));
  }

  private List<String> shownAs(String name) {
    return shown().stream()
        .map(Path::toString)
        .filter(path -> path.toLowerCase(java.util.Locale.ROOT).endsWith(name))
        .toList();
  }

  /** Where paths ignore the letter case, the file that is known is found under its new name. */
  @Test
  void aNameWhoseLetterCaseChangedElsewhereIsShownAsItIs() throws FileOpsException {
    await(desk.coordinator.started());
    Path upper = ORG.resolve("NOTES.org");
    memory.rename(FILE, upper);
    await(desk.workspace.refresh());
    assertEquals(List.of(upper.toString()), shownAs("notes.org"));
  }

  @Test
  void aFileIsNotMovedOntoItself() throws FileOpsException {
    Path link = Path.of("/link").toAbsolutePath();
    memory.putLink(link, ORG);
    Workspace workspace =
        new Workspace(
            memory,
            new WorkspaceSettings(
                List.of(ORG, link), List.of("**/*.org"), List.of(), List.of(), 1 << 20),
            SyntaxResolver.DEFAULTS,
            Runnable::run);
    FilePlanner planner = new FilePlanner(workspace, WritePolicy.ALWAYS, Optional.empty());
    Path there = link.resolve("notes.org");
    assertEquals(
        new FilePlanner.Planned.Refused(there, List.of(Plain.FILE_EXISTS)),
        planner.plan(FilePlanner.Wanted.of(move(FILE, OLD, there))));
  }

  @Test
  void whatIsThereAlreadyIsNoChange() {
    assertInstanceOf(FileResult.NoChange.class, submit(move(FILE, OLD, FILE)));
  }

  @Test
  void theBackupsOfAFileTellOfItsMove() {
    done(move(FILE, OLD, RENAMED));
    BackupList.Found found =
        assertInstanceOf(BackupList.Found.class, await(desk.coordinator.backups(FILE)));
    assertEquals(
        List.of(Optional.of("rename-file")),
        found.backups().stream().map(StoredBackup::operation).toList());
  }

  // --- What is refused -------------------------------------------------------

  @Test
  void namesThatAreTakenAreRefusedWhateverTheirLetters() throws FileOpsException {
    memory.putFile(ORG.resolve("\u00c9t\u00e9.org"), bytes("x"));
    for (String name : List.of("other.org", "OTHER.org", "e\u0301te\u0301.org")) {
      assertRefused(Plain.FILE_EXISTS, move(FILE, OLD, ORG.resolve(name)));
    }
    assertRefused(Plain.FILE_EXISTS, new CreateFolder(ORG.resolve("Sub")));
    assertRefused(Plain.FILE_EXISTS, moveFolder(SUB, ORG.resolve("other.org")));
  }

  @Test
  void aPlaceOutsideTheWorkspaceIsRefused() throws FileOpsException {
    for (Path place :
        List.of(
            APPLICATION.resolve("notes.org"),
            ORG.resolve(".hidden/notes.org"),
            ORG.resolve("notes.txt"),
            ORG.resolve("sub/../x.org"))) {
      assertRefused(Plain.NOT_IN_WORKSPACE, move(FILE, OLD, place));
    }
    assertRefused(Plain.DIRECTORY_NOT_FOUND, move(FILE, OLD, ORG.resolve("absent/notes.org")));
    assertRefused(Plain.NOT_IN_WORKSPACE, new CreateFolder(APPLICATION.resolve("x")));
    assertRefused(Plain.NOT_IN_WORKSPACE, new CreateFolder(ORG.resolve(".x")));
    assertRefused(Plain.NOT_IN_WORKSPACE, moveFolder(SUB, APPLICATION.resolve("x")));
  }

  /** It is refused before anything is said of it, also that there is nothing to do. */
  @Test
  void aPathThatIsNotWrittenOutIsNoPlace() throws FileOpsException {
    for (Path path : List.of(Path.of("notes.org"), SUB.resolve("..").resolve("notes.org"))) {
      assertRefused(Plain.NOT_IN_WORKSPACE, move(path, OLD, path));
      assertRefused(Plain.NOT_IN_WORKSPACE, move(path, OLD, RENAMED));
      assertRefused(Plain.NOT_IN_WORKSPACE, move(OTHER, OTHER_OLD, path));
    }
  }

  /** Nothing gets into the trash but by the command for it, whatever way leads there. */
  @Test
  void aPlaceInTheTrashIsNoneOfTheWorkspace() throws FileOpsException {
    done(new TrashFile(OTHER, Fingerprint.of(bytes(OTHER_OLD)), false));
    Path root = APPLICATION.resolve("trash");
    Path link = ORG.resolve("link");
    memory.putLink(link, root);
    Path place = trash().getFirst().place();
    List<Path> places =
        new ArrayList<>(
            List.of(
                root.resolve("x.org"),
                place.resolveSibling("x.org"),
                root.resolve("..").resolve("..").resolve("elsewhere").resolve("x.org"),
                link.resolve("x.org"),
                link.resolve("absent").resolve("x.org")));
    if (root.equals(APPLICATION.resolve("TRASH"))) {
      places.add(APPLICATION.resolve("TRASH").resolve("x.org"));
    }
    for (Path to : places) {
      assertRefused(Plain.NOT_IN_WORKSPACE, move(FILE, OLD, to));
      assertRefused(Plain.NOT_IN_WORKSPACE, new CreateFolder(to.resolveSibling("x")));
      assertRefused(Plain.NOT_IN_WORKSPACE, moveFolder(SUB, to.resolveSibling("x")));
    }
    // Nor out of it.
    assertRefused(Plain.NOT_IN_WORKSPACE, move(place, OTHER_OLD, RENAMED));
    assertRefused(
        Plain.NOT_IN_WORKSPACE, new TrashFile(place, Fingerprint.of(bytes(OTHER_OLD)), false));
    // Not even to where it was: that is for the command that restores it.
    assertRefused(Plain.NOT_IN_WORKSPACE, move(place, OTHER_OLD, OTHER));
    assertEquals(1, trash().size());
  }

  @Test
  void aLinkThatLeavesTheWorkspaceTakesNothingOut() throws FileOpsException {
    Path elsewhere = Path.of("/elsewhere").toAbsolutePath();
    memory.putDirectory(elsewhere);
    Path link = ORG.resolve("link");
    memory.putLink(link, elsewhere);
    memory.putLink(ORG.resolve("near"), SUB);
    for (FileOperation operation :
        List.of(
            move(FILE, OLD, link.resolve("notes.org")),
            new CreateFolder(link.resolve("x")),
            moveFolder(SUB, link.resolve("x")))) {
      Path name = operation instanceof MoveFile ? Path.of("notes.org") : Path.of("x");
      assertRefused(
          new Refusal.ReadOnlyFile(new ReadOnlyReason.OutsideRoots(elsewhere.resolve(name))),
          operation);
    }
    done(move(FILE, OLD, ORG.resolve("near").resolve("notes.org")));
  }

  @Test
  void anArchiveIsLeftWhereItIs() throws FileOpsException {
    Refusal archive = new Refusal.ReadOnlyFile(new ReadOnlyReason.Archive());
    assertRefused(archive, move(ARCHIVE, "* Old\n", RENAMED));
    assertRefused(archive, new TrashFile(ARCHIVE, Fingerprint.of(bytes("* Old\n")), false));
    assertRefused(archive, move(FILE, OLD, ORG.resolve("new.org_archive")));
  }

  @Test
  void aFileThatCannotBeWrittenIsRefused() throws FileOpsException {
    memory.setPermissions(FILE, PosixFilePermissions.fromString("r--r--r--"));
    Refusal reason = new Refusal.ReadOnlyFile(new ReadOnlyReason.WriteProtected());
    assertRefused(reason, move(FILE, OLD, RENAMED));
    assertRefused(reason, new TrashFile(FILE, Fingerprint.of(bytes(OLD)), false));

    memory.setPermissions(DEEP, PosixFilePermissions.fromString("r--r--r--"));
    assertRefused(reason, moveFolder(SUB, ORG.resolve("x")));
  }

  @Test
  void whatHasChangedSinceItWasShownIsRefused() throws FileOpsException {
    FileOperation folder = moveFolder(SUB, ORG.resolve("x"));
    memory.putFile(FILE, bytes("* Changed\n"));
    assertRefused(Plain.CHANGED_SINCE_READ, move(FILE, OLD, RENAMED));

    memory.putFile(DEEP, bytes("* Changed\n"));
    assertRefused(Plain.CHANGED_SINCE_READ, folder);
    memory.putFile(DEEP, bytes("* Deep\n"));
    memory.putFile(SUB.resolve("new.org"), bytes("* New\n"));
    assertRefused(Plain.CHANGED_SINCE_READ, folder);
  }

  @Test
  void aFileThatIsGoneIsRefused() throws FileOpsException {
    assertRefused(Plain.FILE_NOT_FOUND, move(ORG.resolve("absent.org"), "", RENAMED));
    assertRefused(Plain.FILE_NOT_FOUND, moveFolder(ORG.resolve("absent"), ORG.resolve("x")));
  }

  @Test
  void linksAreNotMoved() throws FileOpsException {
    Path link = ORG.resolve("link.org");
    memory.putLink(link, OTHER);
    assertRefused(Plain.SYMBOLIC_LINK, move(link, OTHER_OLD, RENAMED));
    assertRefused(
        Plain.SYMBOLIC_LINK, new TrashFile(link, Fingerprint.of(bytes(OTHER_OLD)), false));

    memory.putLink(SUB.resolve("relative.txt"), Path.of("../other.org"));
    assertRefused(Plain.SYMBOLIC_LINK, moveFolder(SUB, ORG.resolve("x")));
  }

  @Test
  void aFolderStaysOutOfItselfAndARootWhereItIs() throws FileOpsException {
    assertRefused(Plain.INSIDE_ITSELF, moveFolder(SUB, SUB.resolve("x")));
    assertRefused(Plain.ROOT_FOLDER, moveFolder(ORG, ORG.resolveSibling("x")));
  }

  @Test
  void aFolderGoesToAnotherVolume() throws FileOpsException {
    Path drive = ORG.resolve("drive");
    memory.putVolume(drive);
    fillSub();
    Map<Path, String> before = snapshot();
    Set<Path> shown = shown();

    Done done = done(moveFolder(SUB, drive.resolve("sub")));
    assertEquals("png", text(memory, drive.resolve("sub").resolve("inner").resolve("a.png")));
    assertFalse(memory.list(ORG).contains(SUB));
    assertTrue(shown().contains(drive.resolve("sub").resolve("deep.org")));

    undo(done.undo());
    assertEquals(before, snapshot());
    assertEquals(shown, shown());
  }

  @Test
  void whatCannotBeCopiedIsRefusedBefore() throws FileOpsException {
    Path drive = ORG.resolve("drive");
    memory.putVolume(drive);
    Path inner = SUB.resolve("inner");
    memory.putDirectory(inner);
    memory.setPermissions(inner, PosixFilePermissions.fromString("r-x------"));
    assertRefused(
        new Refusal.ReadOnlyFile(new ReadOnlyReason.WriteProtected()),
        moveFolder(SUB, drive.resolve("sub")));
    // Its name is all that changes here.
    done(moveFolder(SUB, ORG.resolve("elsewhere")));
  }

  @Test
  void theLockOfEmacsIsHonoured() throws FileOpsException {
    LockFiles.Machine here =
        new LockFiles.Machine() {
          @Override
          public Optional<String> hostName() {
            return Optional.of("here");
          }

          @Override
          public boolean runs(long process) {
            return process == 7;
          }
        };
    for (WhenLocked rule : List.of(WhenLocked.REFUSE, WhenLocked.WARN)) {
      MemoryFileOps drive = Desk.drive();
      drive.putDirectory(SUB);
      drive.putLink(LOCK, Systems.lockTarget("ann@here.7:1"));
      Desk locked =
          new Desk(
              drive,
              1,
              SyntaxResolver.DEFAULTS,
              new EmacsPolicy(new ExternalWriters(drive, here), rule),
              Runnable::run);
      FileCommand command = FileCommand.of(move(FILE, OLD, RENAMED));

      FileResult result = await(locked.coordinator.submit(command));
      if (rule == WhenLocked.REFUSE) {
        Refused why =
            assertInstanceOf(Refused.class, assertInstanceOf(NothingDone.class, result).why());
        assertInstanceOf(Refusal.ByPolicy.class, why.reasons().getFirst());
        assertEquals(OLD, text(drive, FILE));
        result = await(locked.coordinator.submit(command.overridingPolicy()));
      }
      Done done = assertInstanceOf(Done.class, result);
      assertEquals(
          List.of(EmacsPolicy.LOCKED),
          done.warnings().stream().map(WritePolicy.Reason::key).toList());
      assertEquals(OLD, text(drive, RENAMED));
    }
  }

  // --- With writes -----------------------------------------------------------

  @Test
  void aRenameAndItsWritesAreOneCommand() throws FileOpsException {
    FileCommand command =
        new FileCommand(
            move(FILE, OLD, RENAMED),
            List.of(addLine(OTHER, OTHER_OLD, 0, "[[file:renamed.org]]"), addLine("mine")));
    FilePreview.Change preview =
        assertInstanceOf(FilePreview.Change.class, await(desk.coordinator.dryRun(command)));
    assertTrue(preview.isPossible());
    assertEquals(List.of(FILE), preview.files());
    assertEquals(Optional.of(RENAMED), preview.to());
    assertEquals(2, preview.writes().size());

    Done done = assertInstanceOf(Done.class, await(desk.coordinator.submit(command)));

    assertEquals("* One\nbody\nmine\n* Two\nmore\n", text(memory, RENAMED));
    assertEquals(OTHER_OLD + "[[file:renamed.org]]\n", text(memory, OTHER));
    assertEquals(List.of(OTHER, RENAMED), done.files().stream().map(FileSnapshot::path).toList());
    assertEquals(3, done.undo().steps().size());

    Done undone = undo(done.undo());
    assertEquals(OLD, text(memory, FILE));
    assertEquals(OTHER_OLD, text(memory, OTHER));
    undo(undone.undo());
    assertEquals("* One\nbody\nmine\n* Two\nmore\n", text(memory, RENAMED));
  }

  @Test
  void oneRefusalAndNothingIsDone() throws FileOpsException {
    Map<Path, String> before = snapshot();
    WriteRequest good = addLine(OTHER, OTHER_OLD, 0, "x");
    WriteRequest bad = addLine(DEEP, "* Another\n", 0, "x");

    NothingDone write =
        assertInstanceOf(
            NothingDone.class,
            await(
                desk.coordinator.submit(
                    new FileCommand(move(FILE, OLD, RENAMED), List.of(good, bad)))));
    assertEquals(DEEP, write.file());
    NothingDone move =
        assertInstanceOf(
            NothingDone.class,
            await(desk.coordinator.submit(new FileCommand(move(FILE, OLD, DEEP), List.of(good)))));
    assertEquals(Refused.because(Plain.FILE_EXISTS), move.why());
    assertEquals(before, snapshot());
  }

  @Test
  void aCommandIsNotUndoneOverAChangeMadeSince() throws FileOpsException {
    FileCommand command =
        new FileCommand(move(FILE, OLD, RENAMED), List.of(addLine(OTHER, OTHER_OLD, 0, "x")));
    Done done = assertInstanceOf(Done.class, await(desk.coordinator.submit(command)));
    Refused since = Refused.because(new Refusal.ByOperation(UndoRefusals.CHANGED_SINCE));

    memory.putFile(OTHER, bytes("* Foreign\n"));
    NothingDone refused =
        assertInstanceOf(NothingDone.class, await(desk.coordinator.undo(done.undo())));
    assertEquals(new NothingDone(OTHER, since), refused);
    assertEquals(OLD, text(memory, RENAMED));

    memory.putFile(OTHER, bytes(OTHER_OLD + "x\n"));
    memory.putFile(RENAMED, bytes("* Foreign\n"));
    assertEquals(new NothingDone(RENAMED, since), await(desk.coordinator.undo(done.undo())));
    memory.putFile(RENAMED, bytes(OLD));
    memory.putFile(FILE, bytes("* Taken\n"));
    assertEquals(
        new NothingDone(FILE, Refused.because(Plain.FILE_EXISTS)),
        await(desk.coordinator.undo(done.undo())));
    assertEquals(OTHER_OLD + "x\n", text(memory, OTHER));
  }

  @Test
  void whatWasWrittenBeforeAFailureIsToldAndCanBeUndone() throws FileOpsException {
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call ->
                call.kind() == Kind.RENAME || call.kind() == Kind.LINK
                    ? Action.FAIL_WITHOUT_EFFECT
                    : Action.PASS);
    await(desk.coordinator.shutDown());
    desk = new Desk(ops, 2);
    FileCommand command =
        new FileCommand(move(FILE, OLD, RENAMED), List.of(addLine(OTHER, OTHER_OLD, 0, "x")));

    HalfDone half = assertInstanceOf(HalfDone.class, await(desk.coordinator.submit(command)));

    assertEquals(FILE, half.file());
    assertEquals(OTHER_OLD + "x\n", text(memory, OTHER));
    undo(half.undo());
    assertEquals(OTHER_OLD, text(memory, OTHER));
  }

  @Test
  void oneFileHasOneRequest() {
    WriteRequest write = addLine("x");
    FileOperation operation = move(FILE, OLD, RENAMED);
    assertThrows(
        IllegalArgumentException.class, () -> new FileCommand(operation, List.of(write, write)));
  }

  // --- Beside other programs -------------------------------------------------

  /** Another program writes the file, or takes the name, just before each call. */
  @Test
  void whatAnotherProgramWritesIsNeverLost() throws FileOpsException {
    for (boolean volumes : new boolean[] {false, true}) {
      for (Path foreign : List.of(FILE, SUB.resolve("notes.org"))) {
        int before = 0;
        boolean reached = true;
        while (reached) {
          MemoryFileOps drive = Desk.drive();
          if (volumes) {
            drive.putVolume(SUB);
          }
          drive.putDirectory(SUB);
          int at = before++;
          boolean[] written = {false};
          boolean[] replaced = {false};
          FaultyFileOps ops =
              new FaultyFileOps(
                  drive,
                  call -> {
                    // Between the last look and the rename there is a moment that nobody can
                    // close (SAFETY S7).
                    if (call.index() == at
                        && !(foreign.equals(FILE)
                            && (call.kind() == Kind.RENAME && call.path().equals(FILE)
                                || call.kind() == Kind.DELETE && call.path().equals(FILE)))) {
                      // What it finds in its place, it replaces.
                      replaced[0] = contents(drive).equals(List.of(OLD)) && !foreign.equals(FILE);
                      drive.putFile(foreign, bytes("* Foreign\n"));
                      written[0] = true;
                    }
                    return Action.PASS;
                  });
          FileResult result =
              await(
                  new Desk(ops, 1)
                      .coordinator.submit(
                          FileCommand.of(move(FILE, OLD, SUB.resolve("notes.org")))));
          reached = ops.calls().size() > at;
          Map<Path, String> found = snapshot(drive, ORG);
          assertEquals(
              written[0] ? 1 : 0,
              found.values().stream().filter("* Foreign\n"::equals).count(),
              () -> at + ": " + result + found);
          if (!foreign.equals(FILE)) {
            assertTrue(found.containsValue(OLD) || replaced[0], () -> at + ": " + result + found);
          }
        }
        assertTrue(before > 30, "nothing was tried");
      }
    }
  }

  /**
   * Another program writes in the folder, or in its new place, before each call of the operation.
   * After the next start its text is somewhere, and so is all that was in the folder.
   */
  @Test
  void whatIsWrittenInAFolderThatGoesIsNeverLost() throws FileOpsException {
    Path drives = ORG.resolve("drive");
    Path picture = SUB.resolve("inner").resolve("a.png");
    for (boolean toTrash : new boolean[] {false, true}) {
      for (boolean volumes : new boolean[] {false, true}) {
        for (Path foreign :
            List.of(
                DEEP, picture, SUB.resolve("new.org"), drives.resolve("sub").resolve("deep.org"))) {
          if (toTrash && foreign.startsWith(drives)) {
            continue;
          }
          int tried = 0;
          boolean reached = true;
          while (reached) {
            MemoryFileOps drive = Desk.drive();
            if (volumes) {
              drive.putVolume(toTrash ? APPLICATION : drives);
            }
            drive.putDirectory(drives);
            drive.putFile(DEEP, bytes("* Deep\n"));
            drive.putFile(picture, bytes("png"));
            int at = tried++;
            boolean[] written = {false};
            String[] replaced = {""};
            FaultyFileOps ops =
                new FaultyFileOps(
                    drive,
                    call -> {
                      if (call.index() == at) {
                        try {
                          replaced[0] = text(drive, foreign);
                        } catch (FileOpsException e) {
                          // Nothing is there.
                        }
                        drive.putFile(foreign, bytes("* Foreign\n"));
                        written[0] = true;
                      }
                      return Action.PASS;
                    });
            Map<Path, Fingerprint> seen = Map.of(DEEP, Fingerprint.of(bytes("* Deep\n")));
            Desk first = new Desk(ops, 1);
            FileResult result =
                await(
                    first.coordinator.submit(
                        FileCommand.of(
                            toTrash
                                ? new FileOperation.TrashFolder(SUB, seen, false)
                                : new FileOperation.MoveFolder(
                                    SUB, drives.resolve("sub"), seen, false))));
            await(first.coordinator.shutDown());
            reached = written[0];
            await(new Desk(drive, 2).coordinator.started());
            List<String> found = new ArrayList<>(snapshot(drive, ORG).values());
            if (drive.list(APPLICATION).contains(APPLICATION.resolve("trash"))) {
              found.addAll(snapshot(drive, APPLICATION.resolve("trash")).values());
            }
            assertEquals(written[0], found.contains("* Foreign\n"), () -> at + ": " + result);
            for (String text : List.of("* Deep\n", "png")) {
              // What it writes over is its own affair.
              assertTrue(
                  text.equals(replaced[0]) || found.contains(text), () -> at + ": " + result);
            }
          }
          assertTrue(tried > 30, "nothing was tried");
        }
      }
    }
  }

  @Test
  void aFolderInTwoPlacesIsToldAndTheNextStartGoesOn() throws FileOpsException {
    memory.putVolume(APPLICATION);
    fillSub();
    Map<Path, String> before = snapshot();
    FileOperation operation = trashSub();
    await(desk.coordinator.shutDown());
    // The original cannot be set aside nor the copy be taken out of the trash.
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call ->
                call.kind() == Kind.RENAME
                        && (call.path().equals(SUB)
                            || call.path().startsWith(APPLICATION)
                                && !TempFileName.matches(call.path()))
                    ? Action.FAIL_WITHOUT_EFFECT
                    : Action.PASS);
    desk = new Desk(ops, 2);
    assertInstanceOf(FileResult.NotConfirmed.class, submit(operation));
    assertEquals(before, snapshot());
    assertEquals(1, trash().size());
    await(desk.coordinator.shutDown());

    // Something is written in the one that the user has.
    memory.putFile(DEEP, bytes("* Deeper\n"));
    desk = new Desk(memory, 3);
    StartUp.Interrupted told = await(desk.coordinator.started()).interrupted().getFirst();
    assertEquals(StartUp.Conclusion.IN_BOTH_PLACES, told.conclusion());
    assertEquals(SUB, told.file());
    assertEquals("* Deeper\n", text(memory, DEEP));
    await(desk.coordinator.shutDown());

    // It is the same again: the move goes on to its end.
    memory.putFile(DEEP, bytes("* Deep\n"));
    desk = new Desk(memory, 4);
    assertEquals(
        StartUp.Conclusion.WRITTEN,
        await(desk.coordinator.started()).interrupted().getFirst().conclusion());
    assertFalse(memory.list(ORG).contains(SUB));
    assertEquals(SUB, trash().getFirst().file());
  }

  @Test
  void aChangeSeenAtTheLastLookStopsTheMove() throws FileOpsException {
    boolean[] written = {false};
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call -> {
              // The record of the journal is the last thing before that look.
              if (!written[0]
                  && call.kind() == Kind.FORCE
                  && call.path().startsWith(APPLICATION.resolve("journal"))) {
                memory.putFile(FILE, bytes("* Foreign\n"));
                written[0] = true;
              }
              return Action.PASS;
            });
    await(desk.coordinator.shutDown());
    desk = new Desk(ops, 2);

    NothingDone stopped = assertInstanceOf(NothingDone.class, submit(move(FILE, OLD, RENAMED)));

    assertInstanceOf(WriteResult.ChangedOnDisk.class, stopped.why());
    assertEquals("* Foreign\n", text(memory, FILE));
    assertFalse(memory.list(ORG).contains(RENAMED));
  }

  /** Written in the folder just before that look: once all is copied, if it is. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aChangeSeenAtTheLastLookStopsTheMoveOfAFolder(boolean volumes) throws FileOpsException {
    Path place = ORG.resolve("drive");
    memory.putDirectory(place);
    if (volumes) {
      memory.putVolume(place);
    }
    FileOperation operation = moveFolder(SUB, place.resolve("sub"));
    boolean[] written = {false};
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call -> {
              boolean last =
                  volumes
                      ? call.kind() == Kind.FORCE_DIRECTORY
                          && place.equals(call.path().getParent())
                          && TempFileName.matches(call.path())
                      : call.kind() == Kind.FORCE
                          && call.path().startsWith(APPLICATION.resolve("journal"));
              if (!written[0] && last) {
                memory.putFile(DEEP, bytes("* Foreign\n"));
                written[0] = true;
              }
              return Action.PASS;
            });
    await(desk.coordinator.shutDown());
    desk = new Desk(ops, 2);

    NothingDone stopped = assertInstanceOf(NothingDone.class, submit(operation));

    assertTrue(written[0]);
    assertInstanceOf(WriteResult.ChangedOnDisk.class, stopped.why());
    assertEquals("* Foreign\n", text(memory, DEEP));
    assertEquals(List.of(), memory.list(place));
  }

  @Test
  void aDamagedCopyNeverTakesTheName() throws FileOpsException {
    MemoryFileOps drive = Desk.drive();
    drive.putVolume(SUB);
    FaultyFileOps ops =
        new FaultyFileOps(
            drive,
            call -> {
              if (call.kind() == Kind.FORCE
                  && TempFileName.matches(call.path())
                  && call.path().startsWith(SUB)) {
                drive.putFile(call.path(), bytes("* Dam"));
              }
              return Action.PASS;
            });

    FileCommand command = FileCommand.of(move(FILE, OLD, SUB.resolve("notes.org")));
    assertInstanceOf(NothingDone.class, await(new Desk(ops, 1).coordinator.submit(command)));

    assertEquals(OLD, text(drive, FILE));
    assertEquals(List.of(), drive.list(SUB));
    assertTrue(
        ops.calls().stream()
            .noneMatch(call ->
                (call.kind() == Kind.RENAME || call.kind() == Kind.LINK)
                    && TempFileName.matches(call.path())),
        "the copy got the name");
  }

  @Test
  void aDamagedCopyOfAFolderNeverTakesItsPlace() throws FileOpsException {
    Path place = ORG.resolve("drive");
    memory.putVolume(place);
    fillSub();
    FileOperation operation = moveFolder(SUB, place.resolve("sub"));
    Map<Path, String> before = snapshot();
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call -> {
              if (call.kind() == Kind.FORCE && call.path().startsWith(place)) {
                memory.putFile(call.path(), bytes("dam"));
              }
              return Action.PASS;
            });
    await(desk.coordinator.shutDown());
    desk = new Desk(ops, 2);

    assertInstanceOf(NothingDone.class, submit(operation));

    assertEquals(before, snapshot());
  }

  /** The drive loses what it had just confirmed: the original is all there is. */
  @Test
  void theOriginalStaysWhenItsCopyIsDamagedUnderTheNewName() throws FileOpsException {
    Path to = SUB.resolve("notes.org");
    MemoryFileOps drive = Desk.drive();
    drive.putVolume(SUB);
    FaultyFileOps ops =
        new FaultyFileOps(
            drive,
            call -> {
              if (flushesTheNewName(drive, call, to)) {
                drive.putFile(to, bytes("* Dam"));
              }
              return Action.PASS;
            });

    assertInstanceOf(
        FileResult.NotConfirmed.class,
        await(new Desk(ops, 1).coordinator.submit(FileCommand.of(move(FILE, OLD, to)))));

    assertEquals(OLD, text(drive, FILE));
  }

  /** Another program removes the original, and the new name cannot be flushed. */
  @Test
  void aCopyWhoseOriginalIsGoneIsNotTakenBack() throws FileOpsException {
    Path to = SUB.resolve("notes.org");
    MemoryFileOps drive = Desk.drive();
    drive.putVolume(SUB);
    FaultyFileOps ops =
        new FaultyFileOps(
            drive,
            call -> {
              if (!flushesTheNewName(drive, call, to)) {
                return Action.PASS;
              }
              try {
                if (drive.list(ORG).contains(FILE)) {
                  drive.delete(FILE);
                }
              } catch (FileOpsException e) {
                throw new AssertionError(e);
              }
              return Action.FAIL_WITHOUT_EFFECT;
            });

    assertInstanceOf(
        FileResult.NotConfirmed.class,
        await(new Desk(ops, 1).coordinator.submit(FileCommand.of(move(FILE, OLD, to)))));

    assertEquals(OLD, text(drive, to));
  }

  private static boolean flushesTheNewName(
      MemoryFileOps drive, FaultyFileOps.Call call, Path name) {
    try {
      return call.kind() == Kind.FORCE_DIRECTORY
          && call.path().equals(name.getParent())
          && drive.list(name.getParent()).contains(name);
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
  }

  /** A name that is taken after the last look at it is refused by the drive itself. */
  @Test
  void aFileIsRenamedByALinkAndNotByARename() throws FileOpsException {
    for (Path to : List.of(RENAMED, SUB.resolve("notes.org"))) {
      MemoryFileOps drive = Desk.drive();
      drive.putDirectory(SUB);
      FaultyFileOps ops =
          new FaultyFileOps(
              drive,
              call -> {
                if (call.kind() == Kind.LINK) {
                  drive.putFile(to, bytes("* Foreign\n"));
                }
                return Action.PASS;
              });

      NothingDone refused =
          assertInstanceOf(
              NothingDone.class,
              await(new Desk(ops, 1).coordinator.submit(FileCommand.of(move(FILE, OLD, to)))));

      assertEquals(Refused.because(Plain.FILE_EXISTS), refused.why());
      assertEquals("* Foreign\n", text(drive, to));
      assertEquals(OLD, text(drive, FILE));
      assertTrue(ops.calls().stream().noneMatch(call -> call.kind() == Kind.RENAME));
    }
  }

  /** Another program writes into the file while it has both names. */
  @Test
  void whatIsWrittenUnderBothNamesStaysUnderTheFirst() throws FileOpsException {
    MemoryFileOps drive = Desk.drive();
    boolean[] linked = {false};
    FaultyFileOps ops =
        new FaultyFileOps(
            drive,
            call -> {
              if (linked[0] && call.kind() == Kind.FORCE_DIRECTORY) {
                linked[0] = false;
                append(drive, FILE, "* More\n");
              }
              linked[0] |= call.kind() == Kind.LINK;
              return Action.PASS;
            });

    assertInstanceOf(
        NothingDone.class,
        await(new Desk(ops, 1).coordinator.submit(FileCommand.of(move(FILE, OLD, RENAMED)))));

    assertEquals(OLD + "* More\n", text(drive, FILE));
    assertFalse(drive.list(ORG).contains(RENAMED));
  }

  private static void append(MemoryFileOps drive, Path file, String text) {
    try {
      drive.append(file, bytes(text));
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
  }

  /** The program stops between the two names, and the power goes at any call of the next start. */
  @Test
  void aPowerCutDuringTheRecoveryLeavesTheFileUnderAName() throws FileOpsException {
    Path to = SUB.resolve("notes.org");
    int states = 0;
    boolean reached = true;
    for (int at = 0; reached; at++) {
      MemoryFileOps drive = Desk.drive();
      drive.putDirectory(SUB);
      boolean[] linked = {false};
      FaultyFileOps first =
          new FaultyFileOps(
              drive,
              call -> {
                if (linked[0]) {
                  return Action.STOP_BEFORE;
                }
                linked[0] = call.kind() == Kind.LINK;
                return Action.PASS;
              });
      assertThrows(
          FaultyFileOps.Stopped.class,
          () -> await(new Desk(first, 1).coordinator.submit(FileCommand.of(move(FILE, OLD, to)))));
      assertTrue(drive.sameFile(FILE, to));

      int stop = at;
      FaultyFileOps second =
          new FaultyFileOps(drive, call -> call.index() == stop ? Action.STOP_BEFORE : Action.PASS);
      try {
        await(new Desk(second, 2).coordinator.started());
        reached = false;
      } catch (FaultyFileOps.Stopped e) {
        // As wanted.
      }
      for (MemoryFileOps survivor : drive.afterPowerLoss()) {
        assertTrue(snapshot(survivor, ORG).containsValue(OLD), "in none, from call " + stop);
        states++;
      }
    }
    assertTrue(states > 50, states + " states");
  }

  /** Two files that hold the same are not one that has two names. */
  @Test
  void theRecoveryRemovesNoFileThatIsAnotherOne() throws FileOpsException {
    MemoryFileOps drive = Desk.drive();
    FaultyFileOps ops =
        new FaultyFileOps(
            drive, call -> call.kind() == Kind.LINK ? Action.STOP_BEFORE : Action.PASS);
    Desk stopped = new Desk(ops, 1);
    assertThrows(
        FaultyFileOps.Stopped.class,
        () -> await(stopped.coordinator.submit(FileCommand.of(move(FILE, OLD, RENAMED)))));
    drive.putFile(RENAMED, bytes(OLD));

    StartUp report = await(new Desk(drive, 2).coordinator.started());

    assertEquals(
        List.of(StartUp.Conclusion.IN_BOTH_PLACES),
        report.interrupted().stream().map(StartUp.Interrupted::conclusion).toList());
    assertEquals(OLD, text(drive, FILE));
    assertEquals(OLD, text(drive, RENAMED));
  }

  /** What is in the folder that the file goes to. */
  private static List<String> contents(MemoryFileOps drive) {
    try {
      return snapshot(drive, SUB).entrySet().stream()
          .filter(file -> !TempFileName.matches(file.getKey()))
          .map(Map.Entry::getValue)
          .toList();
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
  }

  @Test
  void aFileInTwoPlacesIsToldUntilOneIsGone() throws FileOpsException {
    for (Path removed : List.of(FILE, SUB.resolve("notes.org"))) {
      MemoryFileOps drive = Desk.drive();
      drive.putVolume(SUB);
      FaultyFileOps ops =
          new FaultyFileOps(
              drive,
              call ->
                  call.kind() == Kind.DELETE && call.path().equals(FILE)
                      ? Action.STOP_BEFORE
                      : Action.PASS);
      FileCommand command = FileCommand.of(move(FILE, OLD, SUB.resolve("notes.org")));
      Desk stopped = new Desk(ops, 1);
      assertThrows(FaultyFileOps.Stopped.class, () -> await(stopped.coordinator.submit(command)));

      for (long session : new long[] {2, 3}) {
        Desk next = new Desk(drive, session);
        StartUp.Interrupted told = await(next.coordinator.started()).interrupted().getFirst();
        assertEquals(StartUp.Conclusion.IN_BOTH_PLACES, told.conclusion());
        assertEquals(FILE, told.file());
        assertEquals(Optional.of(SUB.resolve("notes.org")), told.to());
        await(next.coordinator.shutDown());
      }
      // The user puts one of them in the trash.
      Desk next = new Desk(drive, 4);
      assertInstanceOf(
          Done.class,
          await(
              next.coordinator.submit(
                  FileCommand.of(new TrashFile(removed, Fingerprint.of(bytes(OLD)), false)))));
      await(next.coordinator.shutDown());
      // That was the end of it.
      assertEquals(List.of(), await(new Desk(drive, 5).coordinator.started()).interrupted());
    }
  }

  /** Has a file be in two places of a folder, and tells of it in the next session. */
  private void leaveDeepOpen() throws FileOpsException {
    Path renamed = SUB.resolve("renamed.org");
    await(desk.coordinator.shutDown());
    FaultyFileOps ops =
        new FaultyFileOps(
            memory, call -> call.kind() == Kind.LINK ? Action.STOP_BEFORE : Action.PASS);
    Desk stopped = new Desk(ops, 2);
    assertThrows(
        FaultyFileOps.Stopped.class,
        () -> await(stopped.coordinator.submit(FileCommand.of(move(DEEP, "* Deep\n", renamed)))));
    memory.putFile(renamed, bytes("* Deep\n"));
    desk = new Desk(memory, 3);
    assertEquals(
        List.of(StartUp.Conclusion.IN_BOTH_PLACES),
        await(desk.coordinator.started()).interrupted().stream()
            .map(StartUp.Interrupted::conclusion)
            .toList());
    await(desk.workspace.refresh());
  }

  /** The recovery would look for the file where it was, for ever. */
  @Test
  void aFolderStaysWhileWhatIsInItIsLeftOpen() throws FileOpsException {
    leaveDeepOpen();
    Path moved = ORG.resolve("moved");
    for (int session = 4; session < 7; session++) {
      NothingDone refused = assertInstanceOf(NothingDone.class, submit(moveFolder(SUB, moved)));
      assertEquals(DEEP, refused.file());
      assertRefused(Plain.LEFT_OPEN, moveFolder(SUB, moved));
      assertRefused(Plain.LEFT_OPEN, FileOperation.trashFolder(desk.workspace.current(), SUB));
      await(desk.coordinator.shutDown());
      desk = new Desk(memory, session);
      StartUp.Interrupted told = await(desk.coordinator.started()).interrupted().getFirst();
      assertEquals(StartUp.Conclusion.IN_BOTH_PLACES, told.conclusion());
      assertEquals(DEEP, told.file());
      await(desk.workspace.refresh());
    }

    // The user deals with one of the two: that ends it, and the folder goes.
    done(new TrashFile(DEEP, Fingerprint.of(bytes("* Deep\n")), false));
    done(moveFolder(SUB, moved));
    await(desk.coordinator.shutDown());
    assertEquals(List.of(), await(new Desk(memory, 8).coordinator.started()).interrupted());
  }

  /** The user says that both were looked at: no file changes, and nothing is told or refused. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theWordOfTheUserEndsWhatIsLeftOpen(boolean changed) throws FileOpsException {
    leaveDeepOpen();
    Path renamed = SUB.resolve("renamed.org");
    if (changed) {
      memory.putFile(DEEP, bytes("* One\n"));
      memory.putFile(renamed, bytes("* Another\n"));
    }
    UUID transaction = null;
    for (int session = 4; session < 7; session++) {
      await(desk.coordinator.shutDown());
      desk = new Desk(memory, session);
      StartUp.Interrupted told = await(desk.coordinator.started()).interrupted().getFirst();
      assertEquals(
          changed ? StartUp.Conclusion.CHANGED_ELSEWHERE : StartUp.Conclusion.IN_BOTH_PLACES,
          told.conclusion());
      transaction = told.transaction();
      await(desk.workspace.refresh());
      assertRefused(Plain.LEFT_OPEN, moveFolder());
      assertRefused(Plain.LEFT_OPEN, trashSub());
    }
    String one = text(memory, DEEP);
    String other = text(memory, renamed);
    List<Path> names = memory.list(SUB);

    assertEquals(Settled.RECORDED, await(desk.coordinator.settle(transaction)));
    assertEquals(Settled.NOT_OPEN, await(desk.coordinator.settle(transaction)));

    assertEquals(names, memory.list(SUB));
    assertEquals(one, text(memory, DEEP));
    assertEquals(other, text(memory, renamed));
    undo(done(trashSub()).undo());
    done(moveFolder());
    await(desk.coordinator.shutDown());
    assertEquals(List.of(), await(new Desk(memory, 8).coordinator.started()).interrupted());
  }

  private FileOperation moveFolder() {
    return FileOperation.moveFolder(desk.workspace.current(), SUB, ORG.resolve("moved"));
  }

  /** One of the two may get another name as well, or go elsewhere without orgami. */
  @Test
  void whatIsLeftOpenEndsWithOneOfTheTwoPlaces() throws FileOpsException {
    leaveDeepOpen();
    done(move(SUB.resolve("renamed.org"), "* Deep\n", RENAMED));
    Done moved = done(moveFolder(SUB, ORG.resolve("moved")));
    undo(moved.undo());
    memory.delete(RENAMED);

    leaveDeepOpen();
    memory.delete(DEEP);
    await(desk.coordinator.shutDown());
    desk = new Desk(memory, 4);
    assertEquals(
        List.of(StartUp.Conclusion.WRITTEN),
        await(desk.coordinator.started()).interrupted().stream()
            .map(StartUp.Interrupted::conclusion)
            .toList());
    await(desk.workspace.refresh());
    Done trashed = done(FileOperation.trashFolder(desk.workspace.current(), SUB));
    undo(trashed.undo());
    done(moveFolder(SUB, ORG.resolve("moved")));
  }

  // --- A question ------------------------------------------------------------

  @Test
  void aDryRunChangesNothingAnywhere() throws FileOpsException {
    FaultyFileOps ops = new FaultyFileOps(memory, _ -> Action.PASS);
    Workspace workspace =
        new Workspace(ops, Desk.settings(), SyntaxResolver.DEFAULTS, Runnable::run);
    DryRun dryRun = new DryRun(workspace, WritePolicy.ALWAYS);

    List<FileOperation> operations =
        new ArrayList<>(
            List.of(
                move(FILE, OLD, RENAMED),
                new TrashFile(FILE, Fingerprint.of(bytes(OLD)), false),
                new CreateFolder(ORG.resolve("made")),
                trashSub(),
                moveFolder(SUB, ORG.resolve("x"))));
    for (FileOperation operation : operations) {
      assertInstanceOf(FilePreview.Change.class, dryRun.of(FileCommand.of(operation)));
    }
    assertInstanceOf(FilePreview.NoChange.class, dryRun.of(FileCommand.of(move(FILE, OLD, FILE))));
    memory.putFile(SUB.resolve("a.png"), bytes("png"));
    FilePreview.Change trash =
        assertInstanceOf(FilePreview.Change.class, dryRun.of(FileCommand.of(trashSub())));
    assertEquals(List.of(DEEP), trash.files());
    assertEquals(List.of(SUB.resolve("a.png")), trash.others());

    assertTrue(ops.calls().stream().noneMatch(call -> call.kind().mutates()));
  }

  // --- On the drive of this machine ------------------------------------------

  /** The copy, which no test can have between two volumes here. */
  @Test
  void aFolderOfThisSystemIsCopiedByteForByte(@TempDir Path directory) throws Exception {
    Path real = directory.toRealPath();
    Path from = Files.createDirectories(real.resolve("a").resolve("box"));
    Path to = Files.createDirectory(real.resolve("b")).resolve("box");
    byte[] film = new byte[(2 << 20) + 7];
    new Random(1).nextBytes(film);
    Files.write(from.resolve("film.mp4"), film);
    Files.write(from.resolve("none.org"), new byte[0]);
    Files.createDirectories(from.resolve("in").resolve("empty"));
    if (Systems.POSIX) {
      Files.createSymbolicLink(from.resolve("up"), Path.of("..", "absent"));
      Files.setPosixFilePermissions(
          from.resolve("none.org"), PosixFilePermissions.fromString("r--r-----"));
    }
    RealFileOps ops = new RealFileOps();
    FolderTree tree = FolderTree.of(ops, from);
    FolderCopy copy = new FolderCopy(ops, from, to, UUID.randomUUID());
    copy.prepare(tree);
    copy.place();
    copy.setAside();
    copy.removeOriginal();

    FolderTree made = FolderTree.of(ops, to);
    assertEquals(tree.entries().keySet(), made.entries().keySet());
    for (Path path : tree.entries().keySet()) {
      assertEquals(tree.entries().get(path).type(), made.entries().get(path).type());
      assertEquals(tree.entries().get(path).permissions(), made.entries().get(path).permissions());
    }
    assertArrayEquals(film, Files.readAllBytes(to.resolve("film.mp4")));
    assertEquals(List.of(), ops.list(from.getParent()));
    assertEquals(List.of(to), ops.list(to.getParent()));
  }

  @Test
  void theFilesOfThisSystemAreMovedByteForByte(@TempDir Path directory) throws IOException {
    Path root = Files.createDirectory(directory.toRealPath().resolve("org"));
    Path application = Files.createDirectory(directory.toRealPath().resolve("app"));
    Path sub = Files.createDirectory(root.resolve("sub"));
    byte[] content = "\ufeff* \u00c9t\u00e9\r\n".getBytes(StandardCharsets.UTF_8);
    Path file = Files.write(root.resolve("a.org"), content);
    Object modified = Files.getLastModifiedTime(file);
    WorkspaceSettings settings =
        new WorkspaceSettings(
            List.of(root), List.of("**/*.org"), List.of("**/.*"), List.of(), 1 << 20);
    Workspace workspace =
        new Workspace(new RealFileOps(), settings, SyntaxResolver.DEFAULTS, Runnable::run);
    WriteCoordinator coordinator =
        new WriteCoordinator(
            workspace,
            application,
            Desk.RETENTION,
            WritePolicy.ALWAYS,
            Runnable::run,
            java.time.InstantSource.system(),
            new Desk.Session(1));
    Fingerprint seen = Fingerprint.of(content);

    Path upper = root.resolve("A.org");
    Path moved = sub.resolve("b.org");
    Path folder = root.resolve("SUB");
    List<FileCommand> commands =
        List.of(
            FileCommand.of(new MoveFile(file, upper, seen, false)),
            FileCommand.of(new MoveFile(upper, moved, seen, false)),
            FileCommand.of(new FileOperation.MoveFolder(sub, folder, Map.of(moved, seen), false)),
            FileCommand.of(new TrashFile(folder.resolve("b.org"), seen, false)),
            FileCommand.of(new FileOperation.TrashFolder(folder, Map.of(), false)));
    List<FileUndo> undos = new ArrayList<>();
    for (FileCommand command : commands) {
      undos.add(assertInstanceOf(Done.class, await(coordinator.submit(command))).undo());
    }
    TrashedFile trashed =
        assertInstanceOf(TrashList.Found.class, await(coordinator.trash())).files().getLast();
    assertArrayEquals(content, Files.readAllBytes(trashed.place()));
    Path foreign =
        Files.write(
            Files.createDirectory(root.resolveSibling("elsewhere")).resolve("a.org"), content);
    Path trash = application.resolve("trash");
    Path link = root.resolve("link");
    if (Systems.POSIX) {
      Files.createSymbolicLink(link, trash);
    }
    Path other = Files.write(root.resolve("other.org"), content);
    Path outside = trash.resolve("..").resolve("..").resolve("elsewhere");
    for (FileOperation operation :
        List.of(
            new MoveFile(other, outside.resolve("moved.org"), seen, false),
            new MoveFile(other, trash.resolve("x.org"), seen, false),
            new MoveFile(other, link.resolve("x.org"), seen, false),
            new RestoreFile(
                new TrashedFile(
                    outside.resolve("a.org"), root.resolve("taken.org"), trashed.time())))) {
      assertInstanceOf(
          FileResult.NothingDone.class,
          await(coordinator.submit(FileCommand.of(operation))),
          operation.name());
    }
    assertArrayEquals(content, Files.readAllBytes(foreign));
    Files.delete(other);
    Files.deleteIfExists(link);
    for (FileUndo undo : undos.reversed()) {
      assertInstanceOf(Done.class, await(coordinator.undo(undo)));
    }

    assertArrayEquals(content, Files.readAllBytes(file));
    assertEquals(modified, Files.getLastModifiedTime(file));
    try (var names = Files.list(root)) {
      assertEquals(
          Set.of("a.org", "sub"),
          Set.copyOf(names.map(path -> path.getFileName().toString()).toList()));
    }
    await(coordinator.shutDown());
  }
}
