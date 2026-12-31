package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.store.CrashMatrix.Counts;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Call;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.GateTarget.Extent;
import orgami.store.WriteResult.Written;

/**
 * The release criterion of plan/SAFETY.md §12: every step of §3 under every fault, for each way the
 * store has of writing Org files. A way that is added to the coordinator has its place in {@link
 * Way}, and a step that is added to a write has its place in {@link #steps}.
 */
@Timeout(value = 300, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class EveryStepTest {
  private static final Path THIRD = ORG.resolve("third.org");
  private static final Path CREATED = ORG.resolve("new.org");
  private static final Path ARCHIVE = ORG.resolve("notes.org_archive");
  private static final String THIRD_OLD = "* Third\n";
  private static final String MOVED = "* Two\nmore\n";
  private static final String FOREIGN = "* Foreign\n";

  private static final Map<Path, String> START =
      Map.of(FILE, OLD, OTHER, OTHER_OLD, THIRD, THIRD_OLD);
  private static final Map<Path, String> LINE_ADDED = with(START, THIRD, THIRD_OLD + "added\n");
  private static final Map<Path, String> COPIED = with(START, OTHER, OTHER_OLD + MOVED);
  private static final Map<Path, String> REFILED = with(COPIED, FILE, "* One\nbody\n");
  private static final Map<Path, String> IN_ARCHIVE = with(START, ARCHIVE, MOVED);

  private static Map<Path, String> with(Map<Path, String> state, Path file, String text) {
    Map<Path, String> changed = new HashMap<>(state);
    changed.put(file, text);
    return Map.copyOf(changed);
  }

  /** How a write ended, or several in a row. */
  private enum End {
    CONFIRMED,
    /** It may have been made. */
    OPEN,
    NOT_MADE
  }

  /**
   * What the user of the coordinator was told.
   *
   * @param written how many writes were confirmed, one after the other
   * @param end that of the last one
   */
  private record Told(int written, End end) {
    static final Told NOTHING = new Told(0, End.NOT_MADE);

    static Told of(WriteResult result) {
      return switch (result) {
        case Written _ -> new Told(1, End.CONFIRMED);
        case WriteResult.ReplacedNotConfirmed _ -> new Told(0, End.OPEN);
        case WriteResult.Refused _, WriteResult.ChangedOnDisk _ -> NOTHING;
        case WriteResult.NoChange _, WriteResult.RecoveryPending _ ->
            throw new AssertionError(result);
      };
    }

    static Told of(PairResult result) {
      return switch (result) {
        case PairResult.Done _ -> new Told(2, End.CONFIRMED);
        case PairResult.NothingDone _ -> NOTHING;
        case PairResult.HalfDone half ->
            of(half.first()).then(() -> of(half.second().orElseThrow()));
      };
    }

    /** Goes on as the application does: only after a write that was confirmed. */
    Told then(Supplier<Told> next) {
      if (end != End.CONFIRMED) {
        return this;
      }
      Told last = next.get();
      return new Told(written + last.written, last.end);
    }
  }

  /** The files that a way writes hold these texts in turn, one more write each time. */
  private enum Way {
    WRITE(List.of(START, LINE_ADDED)) {
      @Override
      Told act(Desk desk, List<UndoToken> before) {
        return Told.of(desk.write(line()));
      }
    },
    CREATION(List.of(START, with(START, CREATED, "* New\n"))) {
      @Override
      Told act(Desk desk, List<UndoToken> before) {
        return Told.of(await(desk.coordinator.create("new", CREATED, "* New\n")));
      }
    },
    PAIR(List.of(START, COPIED, REFILED)) {
      @Override
      Told act(Desk desk, List<UndoToken> before) {
        return Told.of(await(desk.coordinator.submitPair(adding(), removing())));
      }
    },
    /** The first of the two files does not exist yet. */
    ARCHIVING(List.of(START, IN_ARCHIVE, with(IN_ARCHIVE, FILE, "* One\nbody\n"))) {
      @Override
      Told act(Desk desk, List<UndoToken> before) {
        WriteRequest into =
            new WriteRequest(
                "archive-add", ARCHIVE, new WriteTarget.NewFile(true), Desk.entry(MOVED), false);
        return Told.of(await(desk.coordinator.submitPair(into, removing())));
      }
    },
    RESTORATION(List.of(LINE_ADDED, START)) {
      @Override
      List<UndoToken> prepare(Desk desk) {
        return List.of(token(desk.write(line())));
      }

      @Override
      Told act(Desk desk, List<UndoToken> before) {
        if (!(await(desk.coordinator.backups(THIRD)) instanceof BackupList.Found(var found))) {
          return Told.NOTHING;
        }
        return await(desk.coordinator.compare(THIRD, found.getLast()))
            .restore()
            .map(request -> Told.of(desk.write(request)))
            .orElse(Told.NOTHING);
      }
    },
    VERSION(List.of(START, with(START, THIRD, "intro\n* Before\n** Third\n"))) {
      @Override
      Told act(Desk desk, List<UndoToken> before) {
        return Told.of(
            desk.write(
                VersionRequests.wholeFile(
                    THIRD,
                    bytes("intro\n* Before\n** Third\n"),
                    Fingerprint.of(bytes(THIRD_OLD)))));
      }
    },
    DELETED_FILE(List.of(START, with(START, CREATED, "* New\n"))) {
      @Override
      Told act(Desk desk, List<UndoToken> before) {
        return Told.of(desk.write(VersionRequests.deletedFile(CREATED, bytes("* New\n"))));
      }
    },
    UNDO(List.of(LINE_ADDED, START)) {
      @Override
      List<UndoToken> prepare(Desk desk) {
        return List.of(token(desk.write(line())));
      }

      @Override
      Told act(Desk desk, List<UndoToken> before) {
        return Told.of(await(desk.coordinator.undo(before.getFirst())));
      }
    },
    UNDO_OF_A_PAIR(List.of(REFILED, COPIED, START)) {
      @Override
      List<UndoToken> prepare(Desk desk) {
        return refile(desk);
      }

      @Override
      Told act(Desk desk, List<UndoToken> before) {
        return Told.of(await(desk.coordinator.undoPair(before.getFirst(), before.getLast())));
      }
    },
    /** A command of the window on several files: all are tried first, then written in turn. */
    PARTS(
        List.of(
            START,
            LINE_ADDED,
            with(LINE_ADDED, OTHER, OTHER_OLD + MOVED),
            with(REFILED, THIRD, THIRD_OLD + "added\n"))) {
      @Override
      Told act(Desk desk, List<UndoToken> before) {
        for (WriteRequest request : List.of(line(), adding(), removing())) {
          if (!(await(desk.coordinator.dryRun(request)) instanceof Preview.Change)) {
            return Told.NOTHING;
          }
        }
        return Told.of(desk.write(line()))
            .then(() -> Told.of(await(desk.coordinator.submitPair(adding(), removing()))));
      }
    },
    /** From the last write to the first. */
    UNDO_OF_PARTS(
        List.of(
            with(REFILED, THIRD, THIRD_OLD + "added\n"),
            with(LINE_ADDED, OTHER, OTHER_OLD + MOVED),
            LINE_ADDED,
            START)) {
      @Override
      List<UndoToken> prepare(Desk desk) {
        List<UndoToken> tokens = new ArrayList<>(List.of(token(desk.write(line()))));
        tokens.addAll(refile(desk));
        return tokens;
      }

      @Override
      Told act(Desk desk, List<UndoToken> before) {
        return Told.of(await(desk.coordinator.undoPair(before.get(1), before.get(2))))
            .then(() -> Told.of(await(desk.coordinator.undo(before.getFirst()))));
      }
    };

    final List<Map<Path, String>> states;

    Way(List<Map<Path, String>> states) {
      this.states = states;
    }

    /** Leads to the first state, and returns what can be undone. */
    List<UndoToken> prepare(Desk desk) {
      return List.of();
    }

    abstract Told act(Desk desk, List<UndoToken> before);

    boolean creates() {
      return this == CREATION || this == DELETED_FILE || this == ARCHIVING;
    }

    /** Whether a text is in two files in this state. */
    boolean isHalf(int state) {
      return states.get(state).values().stream().filter(text -> text.contains(MOVED)).count() == 2;
    }

    int writes() {
      return states.size() - 1;
    }
  }

  private static WriteRequest line() {
    return addLine(THIRD, THIRD_OLD, 0, "added");
  }

  private static WriteRequest adding() {
    return WriteRequest.wholeFile("refile-add", OTHER, Desk.entry(MOVED));
  }

  private static WriteRequest removing() {
    return WriteRequest.entry(
        "refile-remove", FILE, Desk.ref(OLD, 1), Extent.SUBTREE, Desk.removal());
  }

  private static UndoToken token(WriteResult result) {
    return assertInstanceOf(Written.class, result).undo();
  }

  private static List<UndoToken> refile(Desk desk) {
    PairResult.Done done =
        assertInstanceOf(
            PairResult.Done.class, await(desk.coordinator.submitPair(adding(), removing())));
    return List.of(done.first().undo(), done.second().undo());
  }

  /** A drive in the first state of a way, and the session that takes it. */
  private static final class Stage {
    private final Way way;
    private List<UndoToken> before = List.of();
    private int committed;

    Stage(Way way) {
      this.way = way;
    }

    MemoryFileOps create() throws FileOpsException {
      MemoryFileOps drive = Desk.drive();
      drive.putFile(THIRD, bytes(THIRD_OLD));
      Desk desk = new Desk(drive, 1);
      before = way.prepare(desk);
      await(desk.coordinator.shutDown());
      assertEquals(way.states.getFirst(), texts(drive));
      committed = before.size();
      return drive;
    }

    Told act(FileOps ops) {
      return way.act(new Desk(ops, 2), before);
    }

    /**
     * The files, the journal, the backups and what was told say the same, now and after a start.
     */
    void check(Optional<Told> told, MemoryFileOps drive) throws FileOpsException {
      Map<Path, String> found = texts(drive);
      if (way.creates()) {
        // A creation that was cut short may leave an empty file.
        found.values().removeIf(String::isEmpty);
      }
      int state = way.states.indexOf(found);
      assertTrue(state >= 0, "not a state on the way");
      if (told.isPresent()) {
        int written = told.get().written();
        assertTrue(
            state == written || told.get().end() == End.OPEN && state == written + 1,
            () -> "told " + told.get() + ", but " + state + " are on the drive");
      }

      Map<Path, String> raw = texts(drive);
      Desk next = new Desk(drive, 3);
      StartUp report = await(next.coordinator.started());
      assertEquals(Optional.empty(), report.obstacle());
      assertEquals(List.of(), report.problems());
      assertEquals(way.isHalf(state) ? 1 : 0, report.halfPairs().size(), "half-done pairs");
      assertTrue(
          report.interrupted().stream()
              .allMatch(one ->
                  one.conclusion() == StartUp.Conclusion.WRITTEN
                      || one.conclusion() == StartUp.Conclusion.NOT_WRITTEN));
      assertEquals(raw, texts(drive), "changed by the recovery");
      assertTrue(drive.list(ORG).stream().noneMatch(TempFileName::matches), "a temp file is left");

      List<Journal.Transaction> done = replay(drive, found);
      assertEquals(state, done.size() - committed, "writes on record");
      if (!way.creates()) {
        for (Journal.Transaction one : done.reversed().subList(0, state)) {
          UndoToken token = new UndoToken(one.begin().transaction(), one.begin().file());
          token(await(next.coordinator.undo(token)));
        }
        assertEquals(way.states.getFirst(), texts(drive), "undone");
      }
    }

    /** Follows the journal from the texts of the start to those found. Returns what was written. */
    private static List<Journal.Transaction> replay(MemoryFileOps drive, Map<Path, String> found)
        throws FileOpsException {
      WriteSequence reader = new WriteSequence(drive.copy(), APPLICATION);
      Map<Path, String> reached = new TreeMap<>(START);
      List<Journal.Transaction> done = new ArrayList<>();
      for (Journal.Transaction one : reader.journal.read().transactions()) {
        assertTrue(one.completion().isPresent(), "without conclusion");
        if (!one.committed()) {
          continue;
        }
        JournalRecord.Begin begin = one.begin();
        String before = reached.getOrDefault(begin.file(), "");
        Backup backup = reader.vault.find(begin.file(), begin.before()).orElseThrow();
        assertEquals(before, new String(reader.vault.read(backup), StandardCharsets.UTF_8));
        done.add(one);
        // The next content is known from the next backup of the file, or is the one found.
        reached.put(begin.file(), after(reader, begin, found));
      }
      assertEquals(new TreeMap<>(found), reached, "the journal leads elsewhere");
      return done;
    }

    private static String after(
        WriteSequence reader, JournalRecord.Begin begin, Map<Path, String> found)
        throws FileOpsException {
      Optional<Backup> later = reader.vault.find(begin.file(), begin.after());
      byte[] content =
          Fingerprint.of(bytes(found.getOrDefault(begin.file(), ""))).equals(begin.after())
              ? bytes(found.getOrDefault(begin.file(), ""))
              : reader.vault.read(later.orElseThrow());
      return new String(content, StandardCharsets.UTF_8);
    }
  }

  private static Map<Path, String> texts(FileOps ops) throws FileOpsException {
    Map<Path, String> texts = new TreeMap<>();
    for (Path path : ops.list(ORG)) {
      if (!TempFileName.matches(path)) {
        texts.put(path, text(ops, path));
      }
    }
    return texts;
  }

  /** The calls of a way that nothing disturbs. */
  private static List<Call> undisturbed(Way way) throws FileOpsException {
    Stage stage = new Stage(way);
    FaultyFileOps ops = new FaultyFileOps(stage.create(), _ -> Action.PASS);
    assertEquals(new Told(way.writes(), End.CONFIRMED), stage.act(ops));
    return ops.calls();
  }

  // --- The steps -------------------------------------------------------------

  /** Steps 9 to 14 of each write, without what only looks at names. */
  private static List<String> steps(boolean creates) {
    List<String> steps =
        new ArrayList<>(
            List.of(
                "BACKUP: CREATE temp",
                "BACKUP: APPEND temp",
                "BACKUP: FORCE temp",
                "BACKUP: MOVE temp",
                "BACKUP: FORCE_DIRECTORY",
                "JOURNAL: APPEND",
                "JOURNAL: FORCE",
                "ORG: CREATE temp",
                "ORG: APPEND temp",
                "ORG: SET_PERMISSIONS temp",
                "ORG: FORCE temp",
                "ORG: SET_CREATED temp",
                "ORG: READ file",
                "ORG: MOVE temp",
                "ORG: FORCE_DIRECTORY",
                "ORG: READ file",
                "JOURNAL: APPEND",
                "JOURNAL: FORCE"));
    if (creates) {
      steps.add(7, "ORG: CREATE file");
      // There is no file yet whose time could be kept.
      steps.remove("ORG: SET_CREATED temp");
    }
    return steps;
  }

  private static Optional<String> step(Call call) {
    Path path = call.path();
    if (Set.of(Kind.REAL_PATH, Kind.STAT, Kind.IS_WRITABLE, Kind.LIST).contains(call.kind())) {
      return Optional.empty();
    }
    String part;
    if (path.startsWith(ORG)) {
      part = "ORG: ";
    } else if (path.startsWith(APPLICATION.resolve("backups"))) {
      part = "BACKUP: ";
    } else if (path.startsWith(APPLICATION.resolve("journal"))) {
      part = "JOURNAL: ";
    } else {
      return Optional.empty();
    }
    String name = "";
    if (!part.equals("JOURNAL: ") && call.kind() != Kind.FORCE_DIRECTORY) {
      name = TempFileName.matches(path) ? " temp" : " file";
    }
    return Optional.of(part + call.kind() + name);
  }

  @ParameterizedTest
  @EnumSource
  void eachWriteTakesEveryStepInOrder(Way way) throws FileOpsException {
    List<List<String>> writes = new ArrayList<>();
    // A new segment or a new directory of backups is made durable with its first use.
    Set<String> preparing = Set.of("JOURNAL: CREATE", "JOURNAL: FORCE_DIRECTORY");
    int records = 0;
    for (Call call : undisturbed(way)) {
      String step = step(call).orElse("");
      if (step.equals("BACKUP: CREATE temp")) {
        writes.add(new ArrayList<>());
        records = 0;
      }
      if (!writes.isEmpty() && records < 2 && !step.isEmpty() && !preparing.contains(step)) {
        writes.getLast().add(step);
        records += step.equals("JOURNAL: FORCE") ? 1 : 0;
      }
    }

    assertEquals(way.writes(), writes.size());
    for (int i = 0; i < writes.size(); i++) {
      assertEquals(steps(way.creates() && i == 0), writes.get(i), "write " + i);
    }
  }

  /** Every call of the session, whatever it is for, stopped and failed in every way it can be. */
  @ParameterizedTest
  @EnumSource
  void anyFaultAtAnyStepLeavesAStateOnTheWayAndAJournalThatTellsIt(Way way)
      throws FileOpsException {
    List<Call> calls = undisturbed(way);
    Map<Integer, Set<Action>> tried = new HashMap<>();
    Stage stage = new Stage(way);

    Counts counts =
        CrashMatrix.check(
            stage::create,
            stage::act,
            (run, drive, _) -> {
              if (run.faults().size() == 1) {
                run.faults()
                    .forEach((index, action) ->
                        tried
                            .computeIfAbsent(index, _ -> EnumSet.noneOf(Action.class))
                            .add(action));
                int only = run.faults().keySet().iterator().next();
                if (run.calls().get(only).kind() == Kind.SET_CREATED && run.result().isPresent()) {
                  assertEquals(new Told(way.writes(), End.CONFIRMED), run.result().get());
                }
              }
              stage.check(run.result(), drive);
            },
            1);

    for (Call call : calls) {
      Set<Action> expected = EnumSet.of(Action.STOP_BEFORE, Action.FAIL_WITHOUT_EFFECT);
      if (step(call).isPresent() && call.kind() != Kind.READ) {
        expected.add(Action.FAIL_AFTER_EFFECT);
      }
      if (call.kind() == Kind.APPEND) {
        expected.addAll(Set.of(Action.STOP_HALFWAY, Action.FAIL_HALFWAY));
      }
      assertTrue(
          tried.getOrDefault(call.index(), Set.of()).containsAll(expected),
          () -> "a step without fault: " + call);
    }
    assertTrue(counts.states() > 500 * way.writes(), counts::toString);
  }

  // --- A drive that does not recover -----------------------------------------

  /** What is wrong with the drive from some call on, until the end of the session. */
  private enum Trouble {
    /** Nothing more can be stored. What is there can be read, renamed and deleted. */
    FULL {
      @Override
      Action at(Kind kind) {
        return switch (kind) {
          case APPEND -> Action.FAIL_HALFWAY;
          case CREATE, CREATE_DIRECTORY -> Action.FAIL_WITHOUT_EFFECT;
          default -> Action.PASS;
        };
      }
    },
    READ_ONLY {
      @Override
      Action at(Kind kind) {
        return kind.mutates() ? Action.FAIL_WITHOUT_EFFECT : Action.PASS;
      }
    },
    NOTHING_IS_FLUSHED {
      @Override
      Action at(Kind kind) {
        return kind == Kind.FORCE || kind == Kind.FORCE_DIRECTORY
            ? Action.FAIL_WITHOUT_EFFECT
            : Action.PASS;
      }
    },
    GONE {
      @Override
      Action at(Kind kind) {
        return Action.FAIL_WITHOUT_EFFECT;
      }
    };

    abstract Action at(Kind kind);
  }

  @ParameterizedTest
  @EnumSource
  void aDriveThatStaysInTroubleLeavesTheSame(Way way) throws FileOpsException {
    int count = undisturbed(way).size();
    for (Trouble trouble : Trouble.values()) {
      for (int from = 0; from < count; from++) {
        int start = from;
        Stage stage = new Stage(way);
        MemoryFileOps drive = stage.create();
        Told told =
            stage.act(
                new FaultyFileOps(
                    drive, call -> call.index() < start ? Action.PASS : trouble.at(call.kind())));
        List<MemoryFileOps> drives = new ArrayList<>(drive.afterPowerLoss());
        drives.add(drive);
        for (MemoryFileOps one : drives) {
          try {
            stage.check(Optional.of(told), one);
          } catch (AssertionError | RuntimeException e) {
            throw new AssertionError(trouble + " from call " + start + ": " + e.getMessage(), e);
          }
        }
      }
    }
  }

  // --- Another program -------------------------------------------------------

  /** Before every call in turn, another program adds an entry to one of the files, or makes it. */
  @ParameterizedTest
  @EnumSource
  void noInterleavingLosesTheChangeOfAnotherProgram(Way way) throws FileOpsException {
    List<Call> calls = undisturbed(way);
    Set<Path> files = new TreeSet<>(way.states.getFirst().keySet());
    files.addAll(way.states.getLast().keySet());
    for (Path file : files) {
      Predicate<Call> replaces =
          call -> call.kind() == Kind.MOVE && call.paths().getLast().equals(file);
      for (int at = 0; at < calls.size(); at++) {
        int moment = at;
        Stage stage = new Stage(way);
        MemoryFileOps drive = stage.create();
        FaultyFileOps ops =
            new FaultyFileOps(
                drive,
                call -> {
                  if (call.index() == moment) {
                    drive.putFile(file, bytes(current(drive, file) + FOREIGN));
                  }
                  return Action.PASS;
                });
        stage.act(ops);

        String story = file.getFileName() + " changed before " + calls.get(at);
        Map<Path, String> found = texts(drive);
        // Between the last look and the replace, the window of plan/SAFETY.md §3 stays open.
        if (!replaces.test(calls.get(at)) && !found.getOrDefault(file, "").contains(FOREIGN)) {
          // A backup may be put in place of what the comparison has shown, which it keeps.
          assertEquals(Way.RESTORATION, way, story);
          assertTrue(isKept(drive, file, THIRD_OLD + "added\n" + FOREIGN), story);
        }
        if (way.states.getFirst().values().stream().anyMatch(text -> text.contains(MOVED))) {
          assertTrue(found.values().stream().anyMatch(text -> text.contains(MOVED)), story);
        }
        assertTrue(drive.list(ORG).stream().noneMatch(TempFileName::matches), story);
        await(new Desk(drive, 3).coordinator.started());
        assertEquals(found, texts(drive), story);
      }
    }
  }

  private static boolean isKept(FileOps ops, Path file, String text) throws FileOpsException {
    return new WriteSequence(ops, APPLICATION)
        .vault
        .find(file, Fingerprint.of(bytes(text)))
        .isPresent();
  }

  private static String current(FileOps ops, Path file) {
    try {
      return text(ops, file);
    } catch (FileOpsException e) {
      return "";
    }
  }

  // --- The start after a stop ------------------------------------------------

  /**
   * A start that is stopped or fails in turn, after a stop at each of the two replaces of a pair
   * and at their flushes. It writes no Org file, and reports a half-done pair until it is settled.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aStartCompletesNothingWhateverStopsIt(boolean settling) throws FileOpsException {
    for (int replaced = 0; replaced < 4; replaced++) {
      Path file = replaced < 2 ? OTHER : FILE;
      Kind next = replaced % 2 == 0 ? Kind.MOVE : Kind.FORCE_DIRECTORY;
      int state = (replaced + 1) / 2;
      Counts counts =
          CrashMatrix.check(
              () -> stoppedPair(file, next),
              ops -> {
                Desk desk = new Desk(WriteSequence.guarded(ops, APPLICATION), 2);
                StartUp report = await(desk.coordinator.started());
                return settling
                    && !report.halfPairs().isEmpty()
                    && await(desk.coordinator.settle(report.halfPairs().getFirst().pair()))
                        == Settled.RECORDED;
              },
              (run, drive, powerLost) -> {
                Map<Path, String> found = texts(drive);
                int now = Way.PAIR.states.indexOf(found);
                assertTrue(
                    now == state || powerLost && next == Kind.FORCE_DIRECTORY && now == state - 1,
                    "a start wrote an Org file");
                StartUp report = await(new Desk(drive, 3).coordinator.started());
                assertEquals(Optional.empty(), report.obstacle());
                assertEquals(found, texts(drive), "a start wrote an Org file");
                if (run.result().orElse(false)) {
                  assertEquals(List.of(), report.halfPairs(), "settled");
                } else if (!settling) {
                  assertEquals(Way.PAIR.isHalf(now) ? 1 : 0, report.halfPairs().size());
                }
              },
              1);
      assertTrue(counts.stopped() > 20, counts::toString);
    }
  }

  /** A session that ended just before a call of a pair, on the way to a file. */
  private static MemoryFileOps stoppedPair(Path file, Kind before) throws FileOpsException {
    MemoryFileOps drive = Desk.drive();
    drive.putFile(THIRD, bytes(THIRD_OLD));
    boolean[] replacing = {false};
    FaultyFileOps ops =
        new FaultyFileOps(
            drive,
            call -> {
              replacing[0] |= call.kind() == Kind.MOVE && call.paths().getLast().equals(file);
              return replacing[0] && call.kind() == before ? Action.STOP_BEFORE : Action.PASS;
            });
    assertThrows(FaultyFileOps.Stopped.class, () -> Way.PAIR.act(new Desk(ops, 1), List.of()));
    return drive;
  }
}
