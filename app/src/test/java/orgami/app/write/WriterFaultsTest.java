package orgami.app.write;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.testing.HeadlessFx;
import orgami.app.views.WriteBanners;
import orgami.app.write.StructureChanges.Order;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.ClockIn;
import orgami.engine.operations.NewEntry;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.RefileRules;
import orgami.engine.operations.SetTags;
import orgami.engine.operations.ToggleArchiveTag;
import orgami.engine.preferences.Preferences;
import orgami.store.FaultyDrive;
import orgami.store.FaultyDrive.Fault;
import orgami.store.FaultyDrive.Trouble;
import orgami.store.FileSnapshot;
import orgami.store.Refusal;
import orgami.store.VersionRequests;
import orgami.store.WriteCoordinator;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;
import orgami.store.WriteResult.Holds;

/**
 * What the window makes of a drive that fails: each way it has of writing, undone and made again,
 * with a fault at each call, and with a drive in trouble from each call on. The program goes on;
 * what a stop leaves is for the tests of the store, and for {@link PartsStopTest}.
 */
@ExtendWith(HeadlessFx.class)
@Timeout(value = 300, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class WriterFaultsTest {
  private static final Messages MESSAGES = Messages.load(Language.ENGLISH);

  private static final Map<String, String> START =
      Map.of(
          "a.org",
          "* Keep\n* A1\n:LOGBOOK:\nCLOCK: [2024-02-29 Thu 13:00]\n:END:\nText.\n* A2\n",
          "b.org",
          "* B1\n* B2\n",
          "c.org",
          "* C1\n* C2\n");

  /** What the user asks for. */
  private enum Command {
    CHANGE {
      @Override
      Told run(WriterDesk desk) {
        Change change = Change.tags(desk.entries("A2").getFirst(), List.of("new"));
        return Told.of(desk.<Outcome>ask(done -> desk.writer.submit(change, done)));
      }
    },
    CAPTURE {
      @Override
      Told run(WriterDesk desk) {
        Capture capture =
            new Capture(
                FaultyDrive.ORG.resolve("new.org"),
                Optional.empty(),
                true,
                new CaptureEntry(
                    new CaptureEntry.Target.TopLevel(),
                    CaptureEntry.Position.LAST,
                    NewEntry.titled("New")));
        Capture.Rehearsal rehearsal = desk.ask(done -> desk.writer.rehearse(capture, done));
        if (!rehearsal.outcome().goesOn()) {
          return Told.of(rehearsal.outcome());
        }
        Capture.Ready ready = rehearsal.ready().orElseThrow();
        return Told.of(desk.<Outcome>ask(done -> desk.writer.write(ready, done)));
      }
    },
    RESTORE_VERSION {
      @Override
      Told run(WriterDesk desk) {
        FileSnapshot shown = desk.current(FaultyDrive.ORG.resolve("a.org"));
        WriteRequest request =
            VersionRequests.wholeFile(
                shown.path(),
                "intro\n* Keep\n* A2\nBefore.\n* A1\n".getBytes(StandardCharsets.UTF_8),
                shown.content().fingerprint().orElseThrow());
        return Told.of(desk.<Outcome>ask(done -> desk.writer.restore(shown.path(), request, done)));
      }
    },
    RESTORE_ENTRY {
      @Override
      Told run(WriterDesk desk) {
        WriteRequest request = desk.restoring("a.org", "* Keep\n* A2\nBefore.\n** Child\n", 1);
        return Told.of(
            desk.<Outcome>ask(done -> desk.writer.restore(request.file(), request, done)));
      }
    },
    /** A pair by itself. */
    CLOCKS {
      @Override
      Told run(WriterDesk desk) {
        SelectedEntry running = desk.entries("A1").getFirst();
        SelectedEntry next = desk.entries("B1").getFirst();
        PairOutcome outcome =
            desk.ask(done ->
                desk.writer.submitPair(
                    next.path(),
                    requests ->
                        requests.switchingClock(
                            new ClockIn.Answer.Close(),
                            running.path(),
                            running.reference(false),
                            next.path(),
                            next.reference(false)),
                    done));
        // The listener is told of what is certain, unless it is only half of it.
        Told told = Told.of(desk);
        return outcome instanceof PairOutcome.Made ? told : told.then(Told.of(outcome));
      }
    },
    REFILE {
      @Override
      Told run(WriterDesk desk) {
        return parts(desk, refile(desk, "A2"));
      }
    },
    ARCHIVE {
      @Override
      Told run(WriterDesk desk) {
        return parts(
            desk,
            StructureChanges.archive(desk.entries("A2"), WriterDesk.HOME, _ -> false).parts());
      }
    },
    TAG_TWO_FILES {
      @Override
      Told run(WriterDesk desk) {
        return parts(
            desk,
            StructureChanges.each(
                desk.entries("A2", "B1"), _ -> new ToggleArchiveTag(), Order.FROM_THE_START));
      }
    },
    /** A change of fields, which leaves out what it cannot change. */
    TAG_SEVERAL_ENTRIES {
      @Override
      Told run(WriterDesk desk) {
        return Told.of(each(desk, "A2", "A1"));
      }
    },
    REFILE_TWO_FILES {
      @Override
      Told run(WriterDesk desk) {
        return parts(desk, refile(desk, "A2", "B1"));
      }
    };

    abstract Told run(WriterDesk desk);

    boolean creates() {
      return this == CAPTURE || this == ARCHIVE;
    }

    private static EachEntry.Done each(WriterDesk desk, String... titles) {
      List<EachEntry.Answered> steps =
          desk.entries(titles).stream()
              .map(entry -> new EachEntry.Answered(entry, new SetTags(List.of("new"))))
              .toList();
      return desk.ask(done -> desk.writer.submitEach(steps, false, done));
    }

    private static List<Part> refile(WriterDesk desk, String... titles) {
      return StructureChanges.refile(
          desk.entries(titles),
          StructureChanges.Destination.under(desk.entries("C1").getFirst()),
          RefileRules.of(Preferences.DEFAULTS),
          new NoteInput.Unasked());
    }

    private static Told parts(WriterDesk desk, List<Part> parts) {
      return Told.of(desk.<PartsOutcome>ask(done -> desk.writer.submitParts(parts, false, done)));
    }
  }

  /** What becomes of the command. */
  private enum Turn {
    MADE,
    UNDONE,
    MADE_AGAIN
  }

  /**
   * What the user was told of some writes in a row.
   *
   * @param written how many were certain, one after the other
   * @param open the one after them, if it is not certain
   * @param complete whether nothing was in the way
   */
  private record Told(
      int written, Optional<WriteResult.ReplacedNotConfirmed> open, boolean complete) {
    static final Told NOTHING = new Told(0, Optional.empty(), false);

    static Told of(Outcome outcome) {
      return switch (outcome) {
        case Outcome.Finished finished ->
            switch (finished.result()) {
              case WriteResult.Written _ -> new Told(1, Optional.empty(), true);
              case WriteResult.ReplacedNotConfirmed open -> {
                assertBanner(finished, Banner.Tone.UNCONFIRMED);
                yield new Told(0, Optional.of(open), false);
              }
              case WriteResult.Refused _,
                  WriteResult.ChangedOnDisk _,
                  WriteResult.RecoveryPending _ -> {
                assertBanner(finished, Banner.Tone.REFUSAL);
                yield NOTHING;
              }
              case WriteResult.NoChange _ -> throw new AssertionError("no change");
            };
        case Outcome.Rehearsed rehearsed -> {
          assertBanner(rehearsed, Banner.Tone.REFUSAL);
          yield NOTHING;
        }
        case Outcome.Blocked _, Outcome.GivenUp _ -> throw new AssertionError(outcome);
      };
    }

    static Told of(PairOutcome outcome) {
      return switch (outcome) {
        case PairOutcome.Made _ -> throw new AssertionError("told otherwise");
        case PairOutcome.NotMade(Outcome cause, _) -> of(cause);
        case PairOutcome.HalfMade(_, Outcome.Finished first, Optional<Outcome.Finished> second) -> {
          Told told = of(first);
          assertEquals(told.complete, second.isPresent(), "tried after one that is not certain");
          yield second.map(ended -> told.then(of(ended))).orElse(told);
        }
      };
    }

    static Told of(PartsOutcome outcome) {
      return switch (outcome) {
        case PartsOutcome.Made(List<Outcome.Finished> writes) ->
            new Told(writes.size(), Optional.empty(), true);
        case PartsOutcome.Rehearsed _ -> throw new AssertionError("only rehearsed");
        case PartsOutcome.NotMade(List<Outcome> causes, _) -> {
          Told told = of(causes.getFirst());
          assertEquals(
              told.open.isPresent() ? Banner.Tone.UNCONFIRMED : Banner.Tone.REFUSAL,
              banners().notMade(causes, Concern.ofFile(""), false).orElseThrow().tone());
          yield told;
        }
        case PartsOutcome.PartlyMade partly ->
            new Told(partly.writes().size(), Optional.empty(), true).then(of(partly.stopped()));
      };
    }

    /** The entries of a file that was refused, or is not certain, have one reason. */
    static Told of(EachEntry.Done done) {
      Told told = new Told(done.writes().size(), Optional.empty(), true);
      for (Outcome why : done.left().stream().map(EachEntry.Left::why).distinct().toList()) {
        told = told.then(of(why));
      }
      return told;
    }

    /** What the listeners were told of an undo. */
    static Told of(WriterDesk desk) {
      assertTrue(desk.halfUndone.size() + desk.partlyUndone.size() < 2);
      Told told = new Told(0, Optional.empty(), true);
      for (Outcome outcome : desk.told) {
        told = told.then(of(outcome));
      }
      for (PairOutcome half : desk.halfUndone) {
        told = told.then(of(half));
      }
      for (PartsOutcome partly : desk.partlyUndone) {
        told = told.then(of(partly));
      }
      return told;
    }

    private Told then(Told next) {
      assertTrue(complete, "told more after what ended it");
      return new Told(written + next.written, next.open, next.complete);
    }

    private static WriteBanners banners() {
      return new WriteBanners(MESSAGES, Path::toString, (_, _) -> {});
    }

    private static void assertBanner(Outcome outcome, Banner.Tone tone) {
      assertEquals(tone, banners().of(outcome).orElseThrow().tone());
    }
  }

  // --- One run ---------------------------------------------------------------

  /** Leads to the moment when the turn begins. */
  private static WriterDesk prepare(Command command, Turn turn) {
    WriterDesk desk = new WriterDesk(FaultyDrive.of(START));
    if (turn != Turn.MADE) {
      assertTrue(command.run(desk).complete());
    }
    if (turn == Turn.MADE_AGAIN) {
      desk.undo();
      assertEquals(START, desk.drive.texts());
    }
    desk.told.clear();
    return desk;
  }

  private static Told act(WriterDesk desk, Command command, Turn turn) {
    switch (turn) {
      case MADE -> {
        return command.run(desk);
      }
      case UNDONE -> desk.undo();
      case MADE_AGAIN -> desk.redo();
    }
    return Told.of(desk);
  }

  /** The calls of a turn that nothing disturbs, and the texts that it leads through. */
  private record Course(
      int from, int to, List<List<Fault>> faults, List<Map<String, String>> states) {}

  private static Course course(Command command, Turn turn) {
    WriterDesk desk = prepare(command, turn);
    FaultyDrive drive = desk.drive;
    List<Map<String, String>> states = new ArrayList<>(List.of(drive.texts()));
    int from = drive.calls();
    drive.beforeEachCall(_ -> add(states, drive));
    Told told = act(desk, command, turn);
    int to = drive.calls();
    add(states, drive);
    drive.beforeEachCall(_ -> {});
    assertTrue(told.complete());
    assertEquals(told.written(), states.size() - 1);
    List<List<Fault>> faults = new ArrayList<>();
    for (int call = from; call < to; call++) {
      faults.add(drive.faults(call));
    }
    return new Course(from, to, faults, states);
  }

  /** An empty file is what a creation starts with. */
  private static void add(List<Map<String, String>> states, FaultyDrive drive) {
    Map<String, String> now = filled(drive);
    if (!states.getLast().equals(now)) {
      states.add(now);
    }
  }

  private static Map<String, String> filled(FaultyDrive drive) {
    Map<String, String> texts = new TreeMap<>(drive.texts());
    texts.values().removeIf(String::isEmpty);
    return texts;
  }

  // --- What must be true after it --------------------------------------------

  private static void check(
      WriterDesk desk, Command command, Turn turn, Course course, Told told, boolean lasting) {
    FaultyDrive drive = desk.drive;
    drive.heal();
    if (lasting) {
      desk.look();
      desk.settle();
    }
    assertEquals(drive.texts(), desk.shown(), "what the window shows");

    // What the user was told is what is on the drive.
    Map<String, String> now = filled(drive);
    int state = course.states().indexOf(now);
    boolean unknown = told.open().isPresent() && state == told.written() + 1;
    assertTrue(state == told.written() || unknown, () -> told + ", but " + state + " writes");

    assertNothingIsLost(desk);
    boolean forgotten = turn != Turn.MADE && isForgotten(desk);
    if (turn == Turn.MADE) {
      assertEquals(isStep(told), desk.canUndo(), "a step to undo");
    } else {
      boolean back = turn == Turn.UNDONE ? desk.canRedo() : desk.canUndo();
      assertEquals(isStep(told), back, "a step to take it back");
      if (told.equals(Told.NOTHING) && !forgotten) {
        assertTrue(turn == Turn.UNDONE ? desk.canUndo() : desk.canRedo(), "the step is gone");
      }
    }
    Refusal obstacle = nextChange(desk);
    if (obstacle != null) {
      assertTrue(obstacle instanceof Refusal.WorkspaceReadOnly, obstacle::toString);
      desk.openAgain();
      assertEquals(null, nextChange(desk));
    }
    assertFalse(drive.hasTemporaryFile() && !lasting && obstacle == null, "a temp file is left");

    if (command.creates()) {
      return;
    }
    boolean known =
        told.open().filter(open -> open.holds() != Holds.NEW_CONTENT).isEmpty()
            && !(turn == Turn.UNDONE && (forgotten || isHeldBack(desk)));
    // Everything can be taken back, unless nobody knows what a write has left.
    all(desk, true);
    Map<String, String> first =
        turn == Turn.UNDONE ? course.states().getLast() : course.states().getFirst();
    drive
        .texts()
        .forEach((name, text) -> {
          if (known) {
            assertEquals(first.get(name), text, name);
          } else {
            assertTrue(
                course.states().stream().anyMatch(texts -> texts.get(name).equals(text)), name);
          }
        });
  }

  /**
   * Whether the step was given up because the journal could not be read: whether it has the write
   * is then not known.
   */
  private static boolean isForgotten(WriterDesk desk) {
    WriteResult unknown =
        new WriteResult.Refused(
            List.of(new Refusal.ByOperation(WriteCoordinator.UndoRefusals.UNKNOWN)));
    return ended(desk)
        .anyMatch(outcome ->
            outcome instanceof Outcome.Finished finished && finished.result().equals(unknown));
  }

  /**
   * Whether the text is back where it was, but not for certain. It then stays where it had been
   * added, and no step takes it away from there.
   */
  private static boolean isHeldBack(WriterDesk desk) {
    return stops(desk)
        .anyMatch(stop -> stop instanceof PairOutcome.HalfMade half && half.second().isEmpty());
  }

  private static Stream<PairOutcome> stops(WriterDesk desk) {
    return Stream.concat(
        desk.halfUndone.stream(), desk.partlyUndone.stream().map(PartsOutcome.PartlyMade::stopped));
  }

  /** What an undo has ended with. */
  private static Stream<Outcome> ended(WriterDesk desk) {
    return Stream.concat(
        desk.told.stream(),
        stops(desk)
            .flatMap(stop ->
                switch (stop) {
                  case PairOutcome.Made _ -> Stream.<Outcome>empty();
                  case PairOutcome.NotMade(Outcome cause, _) -> Stream.of(cause);
                  case PairOutcome.HalfMade(_, var first, var second) ->
                      Stream.of(second.orElse(first));
                }));
  }

  private static boolean isStep(Told told) {
    return told.written() > 0
        || told.open().filter(open -> open.holds() == Holds.NEW_CONTENT).isPresent();
  }

  /** Presses Undo, or Redo, as long as there is something to press it for. */
  private static void all(WriterDesk desk, boolean undo) {
    for (int i = 0; undo ? desk.canUndo() : desk.canRedo(); i++) {
      assertTrue(i < 6, "no end");
      if (undo) {
        desk.undo();
      } else {
        desk.redo();
      }
      assertNothingIsLost(desk);
    }
  }

  /** No command here deletes anything; not even a power cut may. */
  private static void assertNothingIsLost(WriterDesk desk) {
    assertHasAll(desk.drive.texts());
    for (FaultyDrive left : desk.drive.afterAPowerCut()) {
      assertHasAll(left.texts());
    }
  }

  private static void assertHasAll(Map<String, String> texts) {
    for (String title : List.of("Keep", "A1", "A2", "B1", "B2", "C1", "C2")) {
      assertTrue(
          texts.values().stream().anyMatch(text -> text.contains("* " + title)),
          title + " is in no file");
    }
  }

  /** Makes a change of something else and takes it back. Returns why it is refused, if it is. */
  private static Refusal nextChange(WriterDesk desk) {
    Map<String, String> before = desk.drive.texts();
    Change change = Change.tags(desk.entries("Keep").getFirst(), List.of("next"));
    Outcome outcome = desk.ask(done -> desk.writer.submit(change, done));
    if (outcome instanceof Outcome.Finished finished
        && finished.result() instanceof WriteResult.Refused(List<Refusal> reasons)) {
      return reasons.getFirst();
    }
    assertTrue(outcome.goesOn(), "the next change");
    assertFalse(desk.canRedo(), "what was undone before a new change is not made again");
    assertEquals(desk.drive.texts(), desk.shown());
    desk.undo();
    assertEquals(before, desk.drive.texts());
    return null;
  }

  // --- The tests -------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void aFaultAtAnyCall(Command command) {
    List<String> wrong = new ArrayList<>();
    int runs = 0;
    for (Turn turn : Turn.values()) {
      if (turn != Turn.MADE && command.creates()) {
        continue;
      }
      Course course = course(command, turn);
      for (int call = course.from(); call < course.to(); call++) {
        for (Fault fault : course.faults().get(call - course.from())) {
          WriterDesk desk = prepare(command, turn);
          desk.drive.fail(call, fault);
          String story = turn + ", " + fault;
          try {
            Told told = act(desk, command, turn);
            check(desk, command, turn, course, told, false);
          } catch (AssertionError | RuntimeException e) {
            wrong.add(story + " " + desk.drive.describe(call) + ": " + e);
          }
          runs++;
        }
      }
    }
    assertEquals(List.of(), wrong);
    assertTrue(runs > 50, runs + " runs");
  }

  /**
   * Of two files each may be refused without the other; but nothing is written after what is not
   * certain, and it is said of each entry what became of it.
   */
  @Test
  void aFaultInAChangeOfSeveralFilesIsToldForItsEntries() {
    List<String> wrong = new ArrayList<>();
    WriterDesk calm = new WriterDesk(FaultyDrive.of(START));
    int from = calm.drive.calls();
    assertEquals(List.of(), Command.each(calm, "A2", "B1").left());
    Map<String, String> changed = calm.drive.texts();
    int open = 0;
    int refused = 0;
    for (int call = from; call < calm.drive.calls(); call++) {
      for (Fault fault : calm.drive.faults(call)) {
        WriterDesk desk = new WriterDesk(FaultyDrive.of(START));
        desk.drive.fail(call, fault);
        try {
          EachEntry.Done done = Command.each(desk, "A2", "B1");
          desk.drive.heal();
          assertEquals(desk.drive.texts(), desk.shown());
          assertNothingIsLost(desk);
          Map<String, EachEntry.Left> left = new TreeMap<>();
          done.left().forEach(one -> left.put(one.entry().path().getFileName().toString(), one));
          for (String file : List.of("a.org", "b.org")) {
            String text = desk.drive.texts().get(file);
            EachEntry.Left one = left.get(file);
            if (one == null) {
              assertEquals(changed.get(file), text);
            } else if (!one.isOpen()) {
              assertEquals(START.get(file), text);
              refused++;
            } else {
              assertTrue(text.equals(START.get(file)) || text.equals(changed.get(file)));
              open++;
            }
          }
          if (left.containsKey("a.org") && left.get("a.org").isOpen()) {
            assertEquals(START.get("b.org"), desk.drive.texts().get("b.org"));
            assertFalse(left.get("b.org").isOpen());
          }
          boolean known =
              left.values().stream()
                  .filter(EachEntry.Left::isOpen)
                  .map(one -> ((Outcome.Finished) one.why()).result())
                  .allMatch(result ->
                      ((WriteResult.ReplacedNotConfirmed) result).holds() == Holds.NEW_CONTENT);
          assertEquals(desk.canUndo(), done.undoable());
          // As above: a journal in trouble lets nothing through until the folder is opened again.
          if (nextChange(desk) instanceof Refusal obstacle) {
            assertTrue(obstacle instanceof Refusal.WorkspaceReadOnly, obstacle::toString);
            desk.openAgain();
          }
          if (known) {
            all(desk, true);
            assertEquals(START, desk.drive.texts());
          }
        } catch (AssertionError | RuntimeException e) {
          wrong.add(fault + " " + desk.drive.describe(call) + ": " + e);
        }
      }
    }
    assertEquals(List.of(), wrong);
    assertTrue(open > 0 && refused > 0, open + " not certain, " + refused + " refused");
  }

  @ParameterizedTest
  @EnumSource
  void aDriveInTroubleFromAnyCallOn(Command command) {
    List<String> wrong = new ArrayList<>();
    for (Turn turn : Turn.values()) {
      if (turn != Turn.MADE && command.creates()) {
        continue;
      }
      Course course = course(command, turn);
      for (Trouble trouble : Trouble.values()) {
        for (int call = course.from(); call < course.to(); call++) {
          WriterDesk desk = prepare(command, turn);
          desk.drive.trouble(call, trouble);
          try {
            Told told = act(desk, command, turn);
            check(desk, command, turn, course, told, true);
          } catch (AssertionError | RuntimeException e) {
            wrong.add(turn + ", " + trouble + " " + desk.drive.describe(call) + ": " + e);
          }
        }
      }
    }
    assertEquals(List.of(), wrong);
  }
}
