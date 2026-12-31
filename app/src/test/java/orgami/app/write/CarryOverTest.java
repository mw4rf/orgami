package orgami.app.write;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.testing.HeadlessFx;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.journal.CarryOver;
import orgami.engine.journal.EarlierNotes;
import orgami.engine.notes.NoteWriter;
import orgami.engine.operations.NoteInput;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;
import orgami.store.FaultyDrive;
import orgami.store.FaultyDrive.Fault;
import orgami.store.FaultyDrive.Trouble;
import orgami.store.Refusal;
import orgami.store.StartUp;
import orgami.store.WriteResult;
import orgami.store.WriteResult.Holds;

/** Carry Over as one command of the window: its undo, its refusal, and what a fault leaves. */
@ExtendWith(HeadlessFx.class)
@Timeout(value = 300, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class CarryOverTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);
  private static final String CREATED = "#+title: Today\n* Day\n";

  /** Where the notes are, and what each write leaves. */
  private enum Notes {
    FILES(
        "",
        Map.of(
            "2024-02-27.org", "* TODO A\nText.\n** TODO B\n* Rest\n",
            "2024-02-28.org", "* TODO C\n* DONE D\n* TODO E",
            "2024-02-29.org", "#+title: x\n* Morning\n"),
        Map.of(
            "2024-02-27.org", "* Rest\n",
            "2024-02-28.org", "* DONE D\n",
            "2024-02-29.org",
                "#+title: x\n* Morning\n* TODO A\nText.\n** TODO B\n* TODO C\n* TODO E\n"),
        4),
    NEW_FILE(
        "entry_under = \"first-heading\"\ntemplate = [\"#+title: Today\", \"* Day\"]\n",
        Map.of("2024-02-27.org", "* TODO A\n", "2024-02-28.org", "* C\n** TODO E\n"),
        Map.of(
            "2024-02-27.org", "",
            "2024-02-28.org", "* C\n",
            "2024-02-29.org", CREATED + "** TODO A\n** TODO E\n"),
        5),
    TREE(
        "mode = \"datetree\"\ndatetree_file = \"tree.org\"\n",
        Map.of(
            "tree.org",
            "* 2024\n** 2024-02 February\n*** 2024-02-27 Tuesday\n**** TODO A\n"
                + "*** 2024-02-28 Wednesday\n**** TODO E\nText.\n"),
        Map.of(
            "tree.org",
            "* 2024\n** 2024-02 February\n*** 2024-02-27 Tuesday\n*** 2024-02-28 Wednesday\n"
                + "*** 2024-02-29 Thursday\n**** TODO A\n**** TODO E\nText.\n"),
        1);

    private final Preferences preferences;
    private final Map<String, String> before;
    private final Map<String, String> after;
    private final int writes;

    Notes(String daily, Map<String, String> before, Map<String, String> after, int writes) {
      this.preferences =
          new PreferencesReader()
              .read("[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"\"\n" + daily)
              .preferences();
      this.before = new TreeMap<>(before);
      this.after = new TreeMap<>(after);
      this.writes = writes;
    }

    /** What an undo leaves: the note that the command has created is there, as it was created. */
    Map<String, String> undone() {
      Map<String, String> texts = new TreeMap<>(before);
      if (this == NEW_FILE) {
        texts.put("2024-02-29.org", CREATED);
      }
      return texts;
    }

    List<Part> parts(WriterDesk desk) {
      SettingsReader reader = new SettingsReader(preferences);
      WorkspaceIndex index =
          WorkspaceIndex.of(
              desk.drive.texts().entrySet().stream()
                  .map(file ->
                      FileIndex.of(
                          reader.read(
                              FaultyDrive.ORG.resolve(file.getKey()),
                              SourceText.of(file.getValue()))))
                  .toList());
      List<FileOutline> files = index.files().stream().map(FileIndex::outline).toList();
      List<EarlierNotes.OpenTask> tasks =
          EarlierNotes.of(preferences.notes(), List.of(FaultyDrive.ORG), files, TODAY, 30);
      CarryOver.Planned planned =
          CarryOver.of(
              preferences,
              new NoteWriter(preferences, () -> "none", TODAY.atStartOfDay(), DateNames.ENGLISH),
              index,
              List.of(FaultyDrive.ORG),
              TODAY,
              tasks,
              new NoteInput.Unasked());
      return StructureChanges.carryOver(
          assertInstanceOf(CarryOver.Planned.Ready.class, planned).command());
    }
  }

  private static PartsOutcome run(WriterDesk desk, Notes notes) {
    return submit(desk, notes.parts(desk));
  }

  private static PartsOutcome submit(WriterDesk desk, List<Part> parts) {
    return desk.ask(done -> desk.writer.submitParts(parts, false, done));
  }

  private static WriterDesk desk(Notes notes) {
    return new WriterDesk(FaultyDrive.of(notes.before));
  }

  // --- One step --------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void oneUndoTakesAllOfItBack(Notes notes) {
    WriterDesk desk = desk(notes);
    PartsOutcome.Made made = assertInstanceOf(PartsOutcome.Made.class, run(desk, notes));
    assertEquals(notes.writes, made.writes().size());
    assertEquals(notes.after, desk.drive.texts());
    assertEquals(notes.after, desk.shown());
    String name = HeadlessFx.call(() -> desk.writer.undoableProperty().get().orElseThrow());
    assertEquals(notes == Notes.TREE ? "refile-entry" : "refile-remove", name);

    desk.undo();
    assertEquals(notes.undone(), desk.drive.texts());
    assertFalse(desk.canUndo());
    assertEquals(List.of(), desk.partlyUndone);
    desk.redo();
    assertEquals(notes.after, desk.drive.texts());
    desk.undo();
    assertEquals(notes.undone(), desk.drive.texts());
  }

  // --- Refused as a whole ----------------------------------------------------

  /** Found before the first write: not even the note of today is created. */
  @Test
  void oneTaskThatHasChangedStopsAll() {
    WriterDesk desk = desk(Notes.NEW_FILE);
    List<Part> parts = Notes.NEW_FILE.parts(desk);
    Map<String, String> since = new TreeMap<>(Notes.NEW_FILE.before);
    since.put("2024-02-28.org", "* C\n** TODO E\nSince.\n");
    WriterDesk other = new WriterDesk(FaultyDrive.of(since));
    PartsOutcome.NotMade refused =
        assertInstanceOf(PartsOutcome.NotMade.class, submit(other, parts));
    Outcome.Finished cause = assertInstanceOf(Outcome.Finished.class, refused.causes().getFirst());
    assertEquals(1, refused.causes().size());
    assertEquals(FaultyDrive.ORG.resolve("2024-02-28.org"), cause.file());
    Refusal reason =
        assertInstanceOf(WriteResult.Refused.class, cause.result()).reasons().getFirst();
    assertInstanceOf(Refusal.EntryNotResolved.class, reason);
    assertEquals(since, other.drive.texts());
    assertFalse(other.canUndo());
  }

  /** The note of today that somebody has made since is not overwritten, and gets nothing. */
  @Test
  void aNoteThatIsThereSinceStopsAll() {
    WriterDesk desk = desk(Notes.NEW_FILE);
    List<Part> parts = Notes.NEW_FILE.parts(desk);
    Map<String, String> since = new TreeMap<>(Notes.NEW_FILE.before);
    since.put("2024-02-29.org", "* Mine\n");
    WriterDesk other = new WriterDesk(FaultyDrive.of(since));
    PartsOutcome.NotMade refused =
        assertInstanceOf(PartsOutcome.NotMade.class, submit(other, parts));
    for (Outcome cause : refused.causes()) {
      Outcome.Finished finished = assertInstanceOf(Outcome.Finished.class, cause);
      assertEquals(FaultyDrive.ORG.resolve("2024-02-29.org"), finished.file());
      assertEquals(new WriteResult.Refused(List.of(Refusal.Plain.FILE_EXISTS)), finished.result());
    }
    assertEquals(since, other.drive.texts());
  }

  // --- Faults ----------------------------------------------------------------

  /** What is on the drive on the way, from write to write; a creation starts with no text. */
  private static List<Map<String, String>> states(FaultyDrive drive, Runnable act) {
    List<Map<String, String>> states = new ArrayList<>(List.of(filled(drive)));
    drive.beforeEachCall(_ -> add(states, filled(drive)));
    act.run();
    drive.beforeEachCall(_ -> {});
    add(states, filled(drive));
    return states;
  }

  private static void add(List<Map<String, String>> states, Map<String, String> now) {
    if (!states.getLast().equals(now)) {
      states.add(now);
    }
  }

  /** Without the empty file of a creation; an earlier note may have become empty too. */
  private static Map<String, String> filled(FaultyDrive drive) {
    return filled(drive.texts());
  }

  private static Map<String, String> filled(Map<String, String> all) {
    Map<String, String> texts = new TreeMap<>(all);
    texts.values().removeIf(String::isEmpty);
    return texts;
  }

  private static void assertNothingIsLost(FaultyDrive drive, String story) {
    List<FaultyDrive> drives = new ArrayList<>(drive.afterAPowerCut());
    drives.add(drive);
    for (FaultyDrive one : drives) {
      for (String task : List.of("TODO A\n", "TODO E")) {
        assertTrue(
            one.texts().values().stream().anyMatch(text -> text.contains(task)),
            story + ": a task is in no file");
      }
    }
  }

  /**
   * One call fails, or every one from there on: the files are as after one of the writes of the
   * command, no task is lost, the next start changes nothing, and Undo takes back what was made.
   */
  @ParameterizedTest
  @EnumSource
  void aFaultAtAnyCallLeavesWhatTheJournalSays(Notes notes) {
    for (boolean undoing : new boolean[] {false, true}) {
      WriterDesk calm = desk(notes);
      if (undoing) {
        run(calm, notes);
      }
      int from = calm.drive.calls();
      List<Map<String, String>> states =
          states(calm.drive, undoing ? calm::undo : () -> run(calm, notes));
      int to = calm.drive.calls();
      assertEquals(notes.writes - (undoing && notes == Notes.NEW_FILE ? 1 : 0), states.size() - 1);
      int runs = 0;
      for (int call = from; call < to; call++) {
        for (Fault fault : calm.drive.faults(call)) {
          WriterDesk desk = desk(notes);
          if (undoing) {
            run(desk, notes);
          }
          desk.drive.fail(call, fault);
          check(desk, notes, undoing, states, fault + " " + calm.drive.describe(call));
          runs++;
        }
        for (Trouble trouble : Trouble.values()) {
          WriterDesk desk = desk(notes);
          if (undoing) {
            run(desk, notes);
          }
          desk.drive.trouble(call, trouble);
          check(desk, notes, undoing, states, trouble + " " + calm.drive.describe(call));
          runs++;
        }
      }
      assertTrue(runs > 50, runs + " runs");
    }
  }

  private static void check(
      WriterDesk desk,
      Notes notes,
      boolean undoing,
      List<Map<String, String>> states,
      String story) {
    Optional<PartsOutcome> outcome = Optional.empty();
    if (undoing) {
      desk.undo();
    } else {
      outcome = Optional.of(run(desk, notes));
    }
    desk.drive.heal();
    Map<String, String> left = filled(desk.drive);
    assertTrue(states.contains(left), story);
    assertNothingIsLost(desk.drive, story);

    FaultyDrive stopped = desk.drive.afterAStop();
    Map<String, String> texts = stopped.texts();
    new WriterDesk(stopped);
    assertEquals(texts, stopped.texts(), story + ": a start writes no Org file");

    if (outcome.isPresent()) {
      if (outcome.get() instanceof PartsOutcome.NotMade) {
        // A write that is not certain may have been made.
        assertTrue(states.indexOf(left) <= 1, story);
      } else if (outcome.get() instanceof PartsOutcome.Made) {
        assertEquals(states.getLast(), left, story);
      }
      // The step is taken back whole, unless nobody knows what the last write has left: then each
      // file is as one of the writes left it, as after every command (WriterFaultsTest).
      boolean known =
          stop(outcome.get()).stream()
              .noneMatch(result ->
                  result instanceof WriteResult.ReplacedNotConfirmed open
                      && open.holds() != Holds.NEW_CONTENT);
      desk.openAgain();
      if (desk.canUndo() && desk.partlyUndone.isEmpty()) {
        desk.undo();
        Map<String, String> undone = filled(desk.drive);
        if (known) {
          assertTrue(undone.equals(notes.before) || undone.equals(filled(notes.undone())), story);
        }
        undone.forEach((name, text) ->
            assertTrue(
                states.stream().anyMatch(state -> text.equals(state.get(name))), story + name));
        assertNothingIsLost(desk.drive, story);
      }
    }
  }

  /** Returns how the write ended that the command stopped at. */
  private static Optional<WriteResult> stop(PartsOutcome outcome) {
    Outcome last =
        switch (outcome) {
          case PartsOutcome.Made _, PartsOutcome.Rehearsed _ -> null;
          case PartsOutcome.NotMade(List<Outcome> causes, _) -> causes.getFirst();
          case PartsOutcome.PartlyMade partly ->
              switch (partly.stopped()) {
                case PairOutcome.Made _ -> null;
                case PairOutcome.NotMade(Outcome cause, _) -> cause;
                case PairOutcome.HalfMade(_, var first, var second) -> second.orElse(first);
              };
        };
    return last instanceof Outcome.Finished finished
        ? Optional.of(finished.result())
        : Optional.empty();
  }

  /** A stop before any call: a task may be in two files, and then it is told. */
  @ParameterizedTest
  @EnumSource
  void aStopAtAnyCallIsToldIfATaskIsTwiceThere(Notes notes) {
    WriterDesk calm = desk(notes);
    List<Map<String, String>> states = states(calm.drive, () -> run(calm, notes));
    WriterDesk desk = desk(notes);
    List<FaultyDrive> stops = new ArrayList<>();
    desk.drive.beforeEachCall(_ -> stops.add(desk.drive.afterAStop()));
    run(desk, notes);
    desk.drive.beforeEachCall(_ -> {});
    for (FaultyDrive stop : stops) {
      Map<String, String> texts = stop.texts();
      StartUp found = new WriterDesk(stop).found;
      assertEquals(texts, stop.texts(), "a start writes no Org file");
      int state = states.indexOf(filled(stop));
      assertTrue(state >= 0);
      boolean twice =
          texts.values().stream().mapToLong(CarryOverTest::tasks).sum()
              > notes.before.values().stream().mapToLong(CarryOverTest::tasks).sum();
      assertEquals(twice, !found.halfPairs().isEmpty(), "write " + state);
      if (state > 0 && state < states.size() - 1) {
        assertFalse(found.stopped().isEmpty(), "write " + state);
      }
    }
  }

  private static long tasks(String text) {
    return text.lines().filter(line -> line.contains("* TODO")).count();
  }
}
