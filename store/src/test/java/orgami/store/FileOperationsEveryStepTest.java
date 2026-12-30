package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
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

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.store.CrashMatrix.Counts;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FileResult.Done;
import orgami.store.FileResult.HalfDone;
import orgami.store.FileResult.NothingDone;
import orgami.store.WriteCoordinator.Course;

/**
 * The obligations of plan/SAFETY.md §11 for the operations on files and folders (DEC-043): every
 * call of a session, for each operation, for its undo and for a command with writes, stopped and
 * failed in every way it can be. Whatever happens, each content is in one place, or in two between
 * two volumes, and never in none.
 */
@Timeout(value = 300, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class FileOperationsEveryStepTest {
  private static final Path SUB = ORG.resolve("sub");
  private static final Path DEEP = SUB.resolve("deep.org");
  private static final Path ARCHIVE = SUB.resolve("deep.org_archive");
  private static final String DEEP_OLD = "* Deep\r\n";
  private static final String FOLDER = "a folder";
  private static final String IN_TRASH = "trash:";
  private static final String LINK = "a link to ";

  /** A folder with all that a folder may have. */
  private static final Path BOX = ORG.resolve("box");

  private static final Path IN_BOX = BOX.resolve("in.org");
  private static final String BOXED = "* Boxed\r\n";
  private static final Path BOX_LINK = BOX.resolve("up");
  private static final Path BOX_IMAGE = BOX.resolve("inner").resolve("image.png");
  private static final Path BOX_EMPTY = BOX.resolve("empty");
  private static final String TO_OTHER = Path.of("..").resolve("other.org").toString();

  private static final Pattern BY_CHANCE =
      Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}|(?<=\\.orgami-)[0-9a-f]{32}");

  /** What is below the workspace and in the trash: contents by path, and folders. */
  private static Map<String, String> tree(FileOps ops) throws FileOpsException {
    Map<String, String> tree = new TreeMap<>();
    collect(ops, ORG, tree);
    Map<String, String> trash = new TreeMap<>();
    if (ops.list(APPLICATION).contains(APPLICATION.resolve("trash"))) {
      collect(ops, APPLICATION.resolve("trash"), trash);
    }
    Path root = APPLICATION.resolve("trash");
    trash.forEach((text, content) -> {
      Path path = root.relativize(Path.of(text));
      if (path.getNameCount() > 1 && !path.endsWith("trashed.toml")) {
        tree.put(IN_TRASH + path.subpath(1, path.getNameCount()), content);
      }
    });
    return tree;
  }

  private static void collect(FileOps ops, Path directory, Map<String, String> tree)
      throws FileOpsException {
    for (Path path : ops.list(directory)) {
      if (TempFileName.matches(path)) {
        continue;
      }
      FileStat.Type type = ops.stat(path).type();
      if (type == FileStat.Type.DIRECTORY) {
        tree.put(path.toString(), FOLDER);
        collect(ops, path, tree);
      } else if (type == FileStat.Type.SYMBOLIC_LINK) {
        tree.put(path.toString(), LINK + ops.readLink(path));
      } else {
        tree.put(path.toString(), text(ops, path));
      }
    }
  }

  private static Map<String, String> start() {
    return new TreeMap<>(
        Map.of(
            FILE.toString(),
            OLD,
            OTHER.toString(),
            OTHER_OLD,
            SUB.toString(),
            FOLDER,
            DEEP.toString(),
            DEEP_OLD,
            ARCHIVE.toString(),
            "* Old\n"));
  }

  private static Map<String, String> boxed(String link) {
    Map<String, String> tree = new TreeMap<>(start());
    tree.put(BOX.toString(), FOLDER);
    tree.put(IN_BOX.toString(), BOXED);
    tree.put(BOX_LINK.toString(), LINK + link);
    tree.put(BOX_IMAGE.getParent().toString(), FOLDER);
    tree.put(BOX_IMAGE.toString(), "png");
    tree.put(BOX_EMPTY.toString(), FOLDER);
    return tree;
  }

  private static final Map<Path, Fingerprint> SEEN_IN_BOX =
      Map.of(IN_BOX, Fingerprint.of(bytes(BOXED)));

  /** The state after the start with some keys renamed, and then some contents replaced. */
  private static Map<String, String> moved(Map<String, String> from, String old, String now) {
    Map<String, String> tree = new TreeMap<>();
    from.forEach((path, content) ->
        tree.put(
            path.equals(old) || path.startsWith(old + File.separator)
                ? now + path.substring(old.length())
                : path,
            content));
    return tree;
  }

  private static Map<String, String> with(Map<String, String> from, String path, String content) {
    Map<String, String> tree = new TreeMap<>(from);
    tree.put(path, content);
    return tree;
  }

  private static FileOperation move(Path file, String content, Path to) {
    return new FileOperation.MoveFile(file, to, Fingerprint.of(bytes(content)), false);
  }

  private static FileOperation moveFolder(Path to) {
    return new FileOperation.MoveFolder(
        SUB,
        to,
        Map.of(DEEP, Fingerprint.of(bytes(DEEP_OLD)), ARCHIVE, Fingerprint.of(bytes("* Old\n"))),
        false);
  }

  private static FileOperation trash(Path file, String content) {
    return new FileOperation.TrashFile(file, Fingerprint.of(bytes(content)), false);
  }

  /** The tree goes through these states in turn, one more transaction each time. */
  private enum Way {
    RENAME(List.of(start(), moved(start(), FILE.toString(), ORG.resolve("new.org").toString()))) {
      @Override
      FileCommand command() {
        return FileCommand.of(move(FILE, OLD, ORG.resolve("new.org")));
      }
    },
    LETTER_CASE(
        List.of(start(), moved(start(), FILE.toString(), ORG.resolve("Notes.org").toString()))) {
      @Override
      FileCommand command() {
        return FileCommand.of(move(FILE, OLD, ORG.resolve("Notes.org")));
      }
    },
    MOVE(List.of(start(), moved(start(), FILE.toString(), SUB.resolve("notes.org").toString()))) {
      @Override
      FileCommand command() {
        return FileCommand.of(move(FILE, OLD, SUB.resolve("notes.org")));
      }
    },
    MOVE_WITHOUT_LINKS(MOVE.states) {
      @Override
      FileCommand command() {
        return MOVE.command();
      }

      @Override
      boolean links() {
        return false;
      }
    },
    COPY_WITHOUT_LINKS(MOVE.states) {
      @Override
      FileCommand command() {
        return MOVE.command();
      }

      @Override
      boolean links() {
        return false;
      }

      @Override
      Optional<Path> volume() {
        return Optional.of(SUB);
      }
    },
    MOVE_TO_ANOTHER_VOLUME(MOVE.states) {
      @Override
      FileCommand command() {
        return MOVE.command();
      }

      @Override
      Optional<Path> volume() {
        return Optional.of(SUB);
      }
    },
    TRASH(List.of(start(), moved(start(), DEEP + "", IN_TRASH + "deep.org"))) {
      @Override
      FileCommand command() {
        return FileCommand.of(trash(DEEP, DEEP_OLD));
      }
    },
    TRASH_ON_ANOTHER_VOLUME(TRASH.states) {
      @Override
      FileCommand command() {
        return TRASH.command();
      }

      @Override
      Optional<Path> volume() {
        return Optional.of(APPLICATION);
      }
    },
    CREATE_FOLDER(List.of(start(), with(start(), ORG.resolve("made").toString(), FOLDER))) {
      @Override
      FileCommand command() {
        return FileCommand.of(new FileOperation.CreateFolder(ORG.resolve("made")));
      }
    },
    RENAME_FOLDER(
        List.of(start(), moved(start(), SUB.toString(), ORG.resolve("other").toString()))) {
      @Override
      FileCommand command() {
        return FileCommand.of(moveFolder(ORG.resolve("other")));
      }
    },
    FOLDER_LETTER_CASE(
        List.of(start(), moved(start(), SUB.toString(), ORG.resolve("Sub").toString()))) {
      @Override
      FileCommand command() {
        return FileCommand.of(moveFolder(ORG.resolve("Sub")));
      }
    },
    TRASH_FOLDER(
        List.of(boxed(TO_OTHER), moved(boxed(TO_OTHER), BOX.toString(), IN_TRASH + "box"))) {
      @Override
      FileCommand command() {
        return FileCommand.of(new FileOperation.TrashFolder(BOX, SEEN_IN_BOX, false));
      }

      @Override
      Optional<String> box() {
        return Optional.of(TO_OTHER);
      }
    },
    TRASH_FOLDER_ON_ANOTHER_VOLUME(TRASH_FOLDER.states) {
      @Override
      FileCommand command() {
        return TRASH_FOLDER.command();
      }

      @Override
      Optional<String> box() {
        return Optional.of(TO_OTHER);
      }

      @Override
      Optional<Path> volume() {
        return Optional.of(APPLICATION);
      }
    },
    RESTORE_FOLDER(TRASH_FOLDER.states.reversed()) {
      @Override
      Optional<FileCommand> before() {
        return Optional.of(TRASH_FOLDER.command());
      }

      @Override
      FileCommand command() {
        return FileCommand.of(
            new FileOperation.RestoreFile(
                new TrashedFile(
                    APPLICATION.resolve("trash").resolve("0000000001").resolve("box"),
                    BOX,
                    Instant.EPOCH,
                    Optional.of(new TrashedFile.Contents(1, 2)))));
      }

      @Override
      Optional<String> box() {
        return Optional.of(TO_OTHER);
      }
    },
    RESTORE_FOLDER_FROM_ANOTHER_VOLUME(RESTORE_FOLDER.states) {
      @Override
      Optional<FileCommand> before() {
        return RESTORE_FOLDER.before();
      }

      @Override
      FileCommand command() {
        return RESTORE_FOLDER.command();
      }

      @Override
      Optional<String> box() {
        return Optional.of(TO_OTHER);
      }

      @Override
      Optional<Path> volume() {
        return Optional.of(APPLICATION);
      }
    },
    MOVE_FOLDER_TO_ANOTHER_VOLUME(
        List.of(
            boxed(OTHER.toString()),
            moved(boxed(OTHER.toString()), BOX.toString(), SUB.resolve("box").toString()))) {
      @Override
      FileCommand command() {
        return FileCommand.of(
            new FileOperation.MoveFolder(BOX, SUB.resolve("box"), SEEN_IN_BOX, false));
      }

      @Override
      Optional<String> box() {
        return Optional.of(OTHER.toString());
      }

      @Override
      Optional<Path> volume() {
        return Optional.of(SUB);
      }
    },
    /** The file that moves is one of those that are written. */
    WITH_WRITES(
        List.of(
            start(),
            with(start(), OTHER.toString(), OTHER_OLD + "added\n"),
            with(
                with(start(), OTHER.toString(), OTHER_OLD + "added\n"),
                FILE.toString(),
                "* One\nbody\nadded\n* Two\nmore\n"),
            moved(
                with(
                    with(start(), OTHER.toString(), OTHER_OLD + "added\n"),
                    FILE.toString(),
                    "* One\nbody\nadded\n* Two\nmore\n"),
                FILE.toString(),
                SUB.resolve("notes.org").toString()))) {
      @Override
      FileCommand command() {
        return new FileCommand(
            move(FILE, OLD, SUB.resolve("notes.org")),
            List.of(addLine(OTHER, OTHER_OLD, 0, "added"), addLine("added")));
      }
    };

    final List<Map<String, String>> states;

    Way(List<Map<String, String>> states) {
      this.states = states;
    }

    abstract FileCommand command();

    /** What is done before, by another session. */
    Optional<FileCommand> before() {
      return Optional.empty();
    }

    /** What the link in the folder holds, if there is that folder. */
    Optional<String> box() {
      return Optional.empty();
    }

    boolean copiesFolder() {
      return box().isPresent() && volume().isPresent();
    }

    /** Whether the drive can give a file a second name. */
    boolean links() {
      return true;
    }

    /** The directory that is another volume than the rest. */
    Optional<Path> volume() {
      return Optional.empty();
    }
  }

  /** A way, or its undo from the last state to the first. */
  private static final class Stage {
    private final Way way;
    private final boolean undone;
    private final List<Map<String, String>> states;
    private Optional<FileUndo> made = Optional.empty();
    private int committed;
    private Optional<MemoryFileOps> start = Optional.empty();
    private final Set<String> proven = new HashSet<>();

    Stage(Way way, boolean undone) {
      this.way = way;
      this.undone = undone;
      this.states = undone ? way.states.reversed() : way.states;
    }

    /** The same start for each run, down to what an earlier session has left. */
    MemoryFileOps create() throws FileOpsException {
      if (start.isEmpty()) {
        start = Optional.of(prepare());
      }
      return start.get().copy();
    }

    private MemoryFileOps prepare() throws FileOpsException {
      MemoryFileOps drive = Desk.drive();
      way.volume().ifPresent(drive::putVolume);
      if (!way.links()) {
        drive.refuseLinks();
      }
      drive.putDirectory(SUB);
      drive.putFile(DEEP, bytes(DEEP_OLD));
      drive.putFile(ARCHIVE, bytes("* Old\n"));
      if (way.box().isPresent()) {
        drive.putDirectory(BOX_EMPTY);
        drive.putDirectory(BOX_IMAGE.getParent());
        drive.putFile(IN_BOX, bytes(BOXED));
        drive.putFile(BOX_IMAGE, bytes("png"));
        drive.putLink(BOX_LINK, Path.of(way.box().get()));
      }
      committed = 0;
      if (way.before().isPresent()) {
        Desk desk = new Desk(drive, 1);
        assertInstanceOf(Done.class, await(desk.coordinator.submit(way.before().get())));
        await(desk.coordinator.shutDown());
        // That was long ago: all that it did is on the drive for good.
        drive = drive.afterPowerLoss().getLast();
        committed++;
      }
      if (undone) {
        Desk desk = new Desk(drive, 1);
        FileResult result = await(desk.coordinator.submit(way.command()));
        made = Optional.of(assertInstanceOf(Done.class, result).undo());
        await(desk.coordinator.shutDown());
        committed += made.get().steps().size();
      }
      assertEquals(states.getFirst(), tree(drive));
      return drive;
    }

    FileResult act(FileOps ops) {
      WriteCoordinator coordinator = new Desk(ops, 2).coordinator;
      return await(
          undone ? coordinator.undo(made.orElseThrow()) : coordinator.submit(way.command()));
    }

    /**
     * @param powerLost whether nothing is pending on the drive: what follows then depends on what
     *     it holds and on nothing else, and is done once for each drive that differs. Two losses
     *     with only a question in between leave the same one.
     */
    void check(Optional<FileResult> told, MemoryFileOps drive, boolean powerLost)
        throws FileOpsException {
      Map<String, String> tree = tree(drive);
      Map<String, String> found = tree;
      int state = states.indexOf(found);
      boolean both = state < 0;
      if (both) {
        state = bothSince(found);
        assertTrue(state >= 0, () -> "not a state on the way: " + tree);
      }
      if (told.isPresent()) {
        check(told.get(), state, both);
      }
      if (powerLost && !proven.add(everything(drive))) {
        return;
      }

      Desk next = new Desk(drive, 3);
      StartUp report = await(next.coordinator.started());
      assertEquals(Optional.empty(), report.obstacle());
      assertEquals(List.of(), report.problems());
      if (both && (way.volume().isEmpty() || way.copiesFolder())) {
        // One file with two names, or a folder and its whole copy: the start has finished the move.
        state++;
        found = states.get(state);
        both = false;
        assertEquals(
            List.of(StartUp.Conclusion.WRITTEN),
            report.interrupted().stream().map(StartUp.Interrupted::conclusion).toList());
      }
      assertEquals(found, tree(drive), "after the recovery");
      assertNoneIsLeft(drive, ORG);
      if (drive.list(APPLICATION).contains(APPLICATION.resolve("trash"))) {
        assertNoneIsLeft(drive, APPLICATION.resolve("trash"));
      }
      if (both) {
        assertEquals(
            List.of(StartUp.Conclusion.IN_BOTH_PLACES),
            report.interrupted().stream().map(StartUp.Interrupted::conclusion).toList());
        assertTrue(report.interrupted().getFirst().to().isPresent());
        return;
      }
      assertTrue(
          report.interrupted().stream()
              .allMatch(one ->
                  one.conclusion() == StartUp.Conclusion.WRITTEN
                      || one.conclusion() == StartUp.Conclusion.NOT_WRITTEN));

      TrashList trash = await(next.coordinator.trash());
      assertEquals(
          found.keySet().stream()
              .filter(path -> path.startsWith(IN_TRASH) && !path.contains(File.separator))
              .count(),
          assertInstanceOf(TrashList.Found.class, trash).files().size());

      // What the journal has can be undone and redone after the start.
      List<FileUndo.Step> steps = steps(drive);
      assertEquals(state, steps.size(), "transactions on record");
      if (state > 0) {
        FileUndo undo = new FileUndo("test", Course.CHANGE, steps);
        Done undone = assertInstanceOf(Done.class, await(next.coordinator.undo(undo)));
        assertEquals(states.getFirst(), tree(drive), "undone");
        assertInstanceOf(Done.class, await(next.coordinator.undo(undone.undo())));
        assertEquals(found, tree(drive), "redone");
      }
    }

    /**
     * All that a drive holds and says of it, the files of the application included. Transactions
     * and temp files have names by chance: here they have a number, in the order in which they
     * appear.
     */
    private static String everything(MemoryFileOps drive) throws FileOpsException {
      StringBuilder text = new StringBuilder();
      describe(drive, ORG.getRoot(), text);
      Map<String, String> numbers = new HashMap<>();
      return BY_CHANCE
          .matcher(text)
          .replaceAll(found ->
              numbers.computeIfAbsent(found.group().replace("-", ""), _ -> "#" + numbers.size()));
    }

    private static void describe(MemoryFileOps drive, Path directory, StringBuilder text)
        throws FileOpsException {
      for (Path path : drive.list(directory)) {
        FileStat stat = drive.stat(path);
        text.append(path).append('\0').append(stat).append('\0');
        switch (stat.type()) {
          case DIRECTORY -> describe(drive, path, text);
          case SYMBOLIC_LINK -> text.append(drive.readLink(path)).append('\0');
          case FILE, OTHER -> {
            byte[] content = drive.read(path);
            if (path.getParent().equals(APPLICATION.resolve("journal"))) {
              text.append(JournalFormat.decode(content));
            } else {
              text.append(new String(content, StandardCharsets.ISO_8859_1));
            }
            text.append('\0');
          }
        }
      }
    }

    /** No temp file and no temp folder. */
    private static void assertNoneIsLeft(MemoryFileOps drive, Path directory)
        throws FileOpsException {
      for (Path path : drive.list(directory)) {
        assertFalse(TempFileName.matches(path), "something is left");
        if (drive.stat(path).type() == FileStat.Type.DIRECTORY) {
          assertNoneIsLeft(drive, path);
        }
      }
    }

    private static void check(FileResult told, int state, boolean both) {
      switch (told) {
        case Done done -> assertEquals(done.undo().steps().size(), both ? -1 : state, "done");
        case NothingDone _ -> assertEquals(0, both ? -1 : state, "nothing done");
        case HalfDone half -> {
          int steps = half.undo().steps().size();
          boolean open = half.why() instanceof WriteResult.ReplacedNotConfirmed;
          assertTrue(!both && (state == steps || open && state == steps - 1), "half done");
        }
        case FileResult.NotConfirmed open -> {
          int steps = open.undo().steps().size();
          assertTrue(state == steps || state == steps - 1, "not confirmed");
        }
        case FileResult.NoChange _ -> throw new AssertionError("there is a change");
      }
    }

    /** The state after which the file is in two places; none if it is in fewer. */
    private int bothSince(Map<String, String> found) {
      if (way.volume().isEmpty() && !way.links()) {
        return -1;
      }
      if (way.copiesFolder()) {
        Map<String, String> whole = new TreeMap<>(states.getFirst());
        whole.putAll(states.getLast());
        return found.equals(whole) ? 0 : -1;
      }
      for (int i = 0; i + 1 < states.size(); i++) {
        Map<String, String> both = new TreeMap<>(states.get(i));
        both.putAll(states.get(i + 1));
        // Where a folder moves or a text changes, there is no such state.
        if (both.size() == states.get(i).size() + 1
            && states.get(i).size() == states.get(i + 1).size()
            && found.equals(both)) {
          return i;
        }
      }
      return -1;
    }

    private List<FileUndo.Step> steps(MemoryFileOps drive) throws FileOpsException {
      return new WriteSequence(drive.copy(), APPLICATION)
          .journal.read().transactions().stream()
              .filter(Journal.Transaction::committed)
              .skip(committed)
              .map(Journal.Transaction::begin)
              .map(begin ->
                  new FileUndo.Step(
                      begin.transaction(),
                      begin.file(),
                      begin
                          .relocation()
                          .filter(where -> !FileNames.same(where.to(), begin.file()))
                          .map(JournalRecord.Relocation::to)))
              .toList();
    }
  }

  @ParameterizedTest
  @EnumSource
  void anyFaultLeavesEveryContentInItsPlaceOrInTheNext(Way way) throws FileOpsException {
    for (boolean undone : new boolean[] {false, true}) {
      Stage stage = new Stage(way, undone);

      Counts counts =
          CrashMatrix.checkEachStateOnce(
              stage::create,
              stage::act,
              (run, drive, powerLost) -> {
                if (run.faults().isEmpty()) {
                  assertInstanceOf(Done.class, run.result().orElseThrow());
                }
                stage.check(run.result(), drive, powerLost);
              },
              1);

      assertTrue(counts.states() > 300, counts::toString);
    }
  }

  /** Two failures in one run, of the operation alone: also while it takes back what it did. */
  @ParameterizedTest
  @EnumSource(
      names = {
        "LETTER_CASE",
        "MOVE",
        "MOVE_WITHOUT_LINKS",
        "MOVE_TO_ANOTHER_VOLUME",
        "RENAME_FOLDER",
        "FOLDER_LETTER_CASE",
        "MOVE_FOLDER_TO_ANOTHER_VOLUME",
        "CREATE_FOLDER"
      })
  void aFaultWhileAnotherIsHandledLosesNothing(Way way) throws FileOpsException {
    Stage stage = new Stage(way, false);
    CrashMatrix.check(
        stage::create,
        ops -> {
          FileCommand command = way.command();
          Workspace workspace =
              new Workspace(ops, Desk.settings(), SyntaxResolver.DEFAULTS, Runnable::run);
          FilePlanner planner = new FilePlanner(workspace, WritePolicy.ALWAYS, Optional.empty());
          if (!(planner.plan(FilePlanner.Wanted.of(command.operation()))
              instanceof FilePlanner.Planned.Ready(FilePlanner.Plan plan))) {
            return false;
          }
          WriteSequence sequence = new WriteSequence(ops, APPLICATION);
          Path to = plan.realTo().orElse(plan.realFrom());
          return new Relocations(ops, sequence.vault, sequence.journal)
                  .run(plan, to, plan.realFrom(), UUID::randomUUID)
              instanceof Relocations.Made.Done;
        },
        (run, drive, _) -> {
          Map<String, String> found = tree(drive);
          int state = stage.states.indexOf(found);
          assertTrue(state >= 0 || stage.bothSince(found) >= 0, () -> "lost: " + found);
          run.result().filter(done -> done).ifPresent(_ -> assertEquals(1, state));
        },
        2);
  }

  /** Everything fails from some call on, until the end of the session. */
  @ParameterizedTest
  @EnumSource
  void aDriveThatGoesAwayLosesNothing(Way way) throws FileOpsException {
    for (boolean undone : new boolean[] {false, true}) {
      Stage stage = new Stage(way, undone);
      FaultyFileOps counting = new FaultyFileOps(stage.create(), _ -> Action.PASS);
      assertInstanceOf(Done.class, stage.act(counting));
      for (int from = 0; from < counting.calls().size(); from++) {
        int start = from;
        MemoryFileOps drive = stage.create();
        FileResult told =
            stage.act(
                new FaultyFileOps(
                    drive,
                    call -> call.index() >= start ? Action.FAIL_WITHOUT_EFFECT : Action.PASS));
        stage.check(Optional.of(told), drive, false);
      }
    }
  }
}
