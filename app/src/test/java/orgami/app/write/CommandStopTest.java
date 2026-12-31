package orgami.app.write;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.testing.HeadlessFx;
import orgami.app.write.StructureChanges.Order;
import orgami.engine.operations.ClockIn;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.RefileRules;
import orgami.engine.operations.SetTags;
import orgami.engine.operations.ToggleArchiveTag;
import orgami.engine.preferences.Preferences;
import orgami.store.FaultyDrive;
import orgami.store.StartUp;
import orgami.store.StartUp.State;
import orgami.store.WriteCoordinator.Course;

/**
 * A stop of the program at any call of a command of several writes, and what the next start says of
 * it. The texts of the files are what it is compared with.
 */
@ExtendWith(HeadlessFx.class)
@Timeout(value = 300, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class CommandStopTest {
  private static final Map<String, String> START =
      Map.of("a.org", "* A1\n* A2\n", "b.org", "* B1\n* B2\n", "c.org", "* C1\n* C2\n");

  private enum Command {
    TAG("toggle-archive-tag", Course.CHANGE) {
      @Override
      void act(WriterDesk desk) {
        parts(
            desk,
            StructureChanges.each(
                desk.entries("A1", "B1"), _ -> new ToggleArchiveTag(), Order.FROM_THE_START));
      }
    },
    TAG_EACH("set-tags", Course.CHANGE) {
      @Override
      void act(WriterDesk desk) {
        List<EachEntry.Answered> steps =
            desk.entries("A1", "B1").stream()
                .map(entry -> new EachEntry.Answered(entry, new SetTags(List.of("new"))))
                .toList();
        desk.<EachEntry.Done>ask(done -> desk.writer.submitEach(steps, false, done));
      }
    },
    REFILE("refile-remove", Course.CHANGE) {
      @Override
      void act(WriterDesk desk) {
        refile(desk, "A1");
      }
    },
    REFILE_TWO("refile-remove", Course.CHANGE) {
      @Override
      void act(WriterDesk desk) {
        refile(desk, "A1", "B1");
      }
    },
    CLOCKS("clock-in", Course.CHANGE) {
      @Override
      void act(WriterDesk desk) {
        SelectedEntry running = desk.entries("A1").getFirst();
        SelectedEntry next = desk.entries("B1").getFirst();
        desk.<PairOutcome>ask(done ->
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
      }
    },
    UNDO_REFILE("refile-remove", Course.UNDO) {
      @Override
      void prepare(WriterDesk desk) {
        REFILE.act(desk);
      }

      @Override
      void act(WriterDesk desk) {
        desk.undo();
      }
    },
    REDO_REFILE("refile-remove", Course.REDO) {
      @Override
      void prepare(WriterDesk desk) {
        REFILE.act(desk);
        desk.undo();
      }

      @Override
      void act(WriterDesk desk) {
        desk.redo();
      }
    },
    UNDO_TAG("toggle-archive-tag", Course.UNDO) {
      @Override
      void prepare(WriterDesk desk) {
        TAG.act(desk);
      }

      @Override
      void act(WriterDesk desk) {
        desk.undo();
      }
    };

    private final String operation;
    private final Course course;

    Command(String operation, Course course) {
      this.operation = operation;
      this.course = course;
    }

    void prepare(WriterDesk desk) {}

    abstract void act(WriterDesk desk);

    Map<String, String> files() {
      return this == CLOCKS
          ? Map.of("a.org", "* A1\nCLOCK: [2024-02-29 Thu 13:00]\n", "b.org", "* B1\n")
          : START;
    }

    private static void refile(WriterDesk desk, String... titles) {
      parts(
          desk,
          StructureChanges.refile(
              desk.entries(titles),
              StructureChanges.Destination.under(desk.entries("C1").getFirst()),
              RefileRules.of(Preferences.DEFAULTS),
              new NoteInput.Unasked()));
    }

    private static void parts(WriterDesk desk, List<Part> parts) {
      desk.<PartsOutcome>ask(done -> desk.writer.submitParts(parts, false, done));
    }
  }

  /** Every state of the drive on the way, as the next start finds it. */
  private static List<FaultyDrive> stops(WriterDesk desk, Consumer<WriterDesk> act) {
    List<FaultyDrive> stops = new ArrayList<>();
    desk.drive.beforeEachCall(_ -> stops.add(desk.drive.afterAStop()));
    act.accept(desk);
    desk.drive.beforeEachCall(_ -> {});
    return stops;
  }

  private static State state(String now, String before, String after) {
    return now.equals(before)
        ? State.NOT_WRITTEN
        : now.equals(after) ? State.WRITTEN : State.PARTLY_WRITTEN;
  }

  @ParameterizedTest
  @EnumSource
  void theNextStartSaysWhatWasWritten(Command command) {
    WriterDesk desk = new WriterDesk(FaultyDrive.of(command.files()));
    command.prepare(desk);
    Map<String, String> before = desk.drive.texts();
    List<FaultyDrive> stops = stops(desk, command::act);
    Map<String, String> after = desk.drive.texts();
    assertEquals(List.of(), new WriterDesk(desk.drive.afterAStop()).found.stopped());

    Set<Map<String, String>> told = new HashSet<>();
    Set<Map<String, String>> partial = new HashSet<>();
    for (FaultyDrive stop : stops) {
      Map<String, String> texts = stop.texts();
      if (!texts.equals(before) && !texts.equals(after)) {
        partial.add(texts);
      }
      StartUp found = new WriterDesk(stop).found;
      assertEquals(texts, stop.texts(), "a start writes no Org file");
      assertEquals(Optional.empty(), found.lostRecord());
      assertEquals(List.of(), new WriterDesk(stop.afterAStop()).found.stopped(), "told once");
      if (found.stopped().isEmpty()) {
        assertTrue(texts.equals(before) || texts.equals(after), "partly made, and not told");
        continue;
      }
      StartUp.Stopped one = found.stopped().getFirst();
      assertEquals(1, found.stopped().size());
      assertEquals(command.operation, one.operation());
      assertEquals(command.course, one.course());
      assertEquals(found.halfPairs(), one.halfPairs());
      for (StartUp.FileState file : one.files()) {
        String name = file.file().getFileName().toString();
        assertEquals(state(texts.get(name), before.get(name), after.get(name)), file.state(), name);
      }
      told.add(texts);
    }
    assertTrue(!partial.isEmpty() && told.containsAll(partial));
  }

  /** The user was told by the window of a command that was refused, or half made. */
  @Test
  void aCommandThatEndsBeforeItsLastPartIsNotToldAgain() {
    for (Command command : List.of(Command.TAG, Command.TAG_EACH, Command.REFILE)) {
      for (String kept : List.of("a.org", "b.org", "c.org")) {
        WriterDesk desk = new WriterDesk(FaultyDrive.of(START));
        desk.drive.keep(kept);
        command.act(desk);
        assertEquals(List.of(), new WriterDesk(desk.drive.afterAStop()).found.stopped());
      }
    }
  }

  /** The record is only for telling: without it the command is made as it always was. */
  @Test
  void aCommandIsMadeWithoutItsRecord() {
    WriterDesk calm = new WriterDesk(FaultyDrive.of(START));
    int from = calm.drive.calls();
    Command.TAG.act(calm);
    int runs = 0;
    for (int call = from; call < calm.drive.calls(); call++) {
      if (!calm.drive.describe(call).replace('\\', '/').contains("/app/commands")) {
        continue;
      }
      for (FaultyDrive.Fault fault : calm.drive.faults(call)) {
        WriterDesk desk = new WriterDesk(FaultyDrive.of(START));
        desk.drive.fail(call, fault);
        Command.TAG.act(desk);
        String story = fault + " " + desk.drive.describe(call);
        assertEquals(calm.drive.texts(), desk.drive.texts(), story);
        assertTrue(desk.canUndo(), story);
        desk.drive.heal();
        StartUp found = new WriterDesk(desk.drive.afterAStop()).found;
        assertEquals(List.of(), found.stopped(), story);
        assertEquals(Optional.empty(), found.lostRecord(), story);
        runs++;
      }
    }
    assertTrue(runs > 10, runs + " runs");
  }

  /** The folder is opened again in the middle of a command: the writer tells what became of it. */
  @Test
  void theWriterKnowsTheCommandsOfThisRun() {
    WriterDesk desk = new WriterDesk(FaultyDrive.of(START));
    List<StartUp> found = new ArrayList<>();
    int from = desk.drive.calls();
    int[] left = {0};
    desk.drive.beforeEachCall(call -> {
      // Once the first of the two files was replaced.
      if (left[0] == 0 && !desk.drive.texts().equals(START)) {
        left[0] = call;
        desk.next(() -> found.add(desk.openAgain()));
      }
    });
    Command.TAG.act(desk);
    assertTrue(left[0] > from);
    List<StartUp.Stopped> stopped = found.getFirst().stopped();
    assertEquals(1, stopped.size());
    assertTrue(desk.writer.hasBegun(stopped.getFirst().command()));
  }
}
