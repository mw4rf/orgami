package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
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

  /** What is below the workspace and in the trash: contents by path, and folders. */
  private static Map<String, String> tree(FileOps ops) throws FileOpsException {
    Map<String, String> tree = new TreeMap<>();
    collect(ops, ORG, tree);
    Map<String, String> trash = new TreeMap<>();
    if (ops.list(APPLICATION).contains(APPLICATION.resolve("trash"))) {
      collect(ops, APPLICATION.resolve("trash"), trash);
    }
    trash.forEach((path, content) -> {
      if (!content.equals(FOLDER) && !path.endsWith("trashed.toml")) {
        tree.put(IN_TRASH + Path.of(path).getFileName(), content);
      }
    });
    return tree;
  }

  private static void collect(FileOps ops, Path directory, Map<String, String> tree)
      throws FileOpsException {
    for (Path path : ops.list(directory)) {
      if (ops.stat(path).type() == FileStat.Type.DIRECTORY) {
        tree.put(path.toString(), FOLDER);
        collect(ops, path, tree);
      } else if (!TempFileName.matches(path)) {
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

    Stage(Way way, boolean undone) {
      this.way = way;
      this.undone = undone;
      this.states = undone ? way.states.reversed() : way.states;
    }

    MemoryFileOps create() throws FileOpsException {
      MemoryFileOps drive = Desk.drive();
      way.volume().ifPresent(drive::putVolume);
      if (!way.links()) {
        drive.refuseLinks();
      }
      drive.putDirectory(SUB);
      drive.putFile(DEEP, bytes(DEEP_OLD));
      drive.putFile(ARCHIVE, bytes("* Old\n"));
      if (undone) {
        Desk desk = new Desk(drive, 1);
        FileResult result = await(desk.coordinator.submit(way.command()));
        made = Optional.of(assertInstanceOf(Done.class, result).undo());
        await(desk.coordinator.shutDown());
        committed = made.get().steps().size();
      }
      assertEquals(states.getFirst(), tree(drive));
      return drive;
    }

    FileResult act(FileOps ops) {
      WriteCoordinator coordinator = new Desk(ops, 2).coordinator;
      return await(
          undone ? coordinator.undo(made.orElseThrow()) : coordinator.submit(way.command()));
    }

    void check(Optional<FileResult> told, MemoryFileOps drive) throws FileOpsException {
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

      Desk next = new Desk(drive, 3);
      StartUp report = await(next.coordinator.started());
      assertEquals(Optional.empty(), report.obstacle());
      assertEquals(List.of(), report.problems());
      boolean linked = both && way.volume().isEmpty();
      if (linked) {
        // One file with two names: the start has finished the move.
        state++;
        found = states.get(state);
        both = false;
        assertEquals(
            List.of(StartUp.Conclusion.WRITTEN),
            report.interrupted().stream().map(StartUp.Interrupted::conclusion).toList());
      }
      assertEquals(found, tree(drive), "after the recovery");
      for (Path directory : drive.list(ORG).contains(SUB) ? List.of(ORG, SUB) : List.of(ORG)) {
        assertTrue(
            drive.list(directory).stream().noneMatch(TempFileName::matches), "a temp file is left");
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
          found.keySet().stream().filter(path -> path.startsWith(IN_TRASH)).count(),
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
          CrashMatrix.check(
              stage::create,
              stage::act,
              (run, drive, _) -> {
                if (run.faults().isEmpty()) {
                  assertInstanceOf(Done.class, run.result().orElseThrow());
                }
                stage.check(run.result(), drive);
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
        stage.check(Optional.of(told), drive);
      }
    }
  }
}
