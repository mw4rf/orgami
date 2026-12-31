package orgami.app.write;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.app.testing.HeadlessFx;
import orgami.app.write.StructureChanges.Order;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.RefileRules;
import orgami.engine.operations.ToggleArchiveTag;
import orgami.engine.preferences.Preferences;
import orgami.engine.write.OperationRequests;
import orgami.store.FaultyDrive;
import orgami.store.FaultyDrive.Fault;
import orgami.store.StartUp;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;
import orgami.store.WriteResult.Holds;

/** What is left of a command of several writes that is not certain, half done, or cut short. */
@ExtendWith(HeadlessFx.class)
@Timeout(value = 300, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class PartsStopTest {
  private static final Map<String, String> START =
      Map.of("a.org", "* A1\n* A2\n", "b.org", "* B1\n* B2\n", "c.org", "* C1\n* C2\n");

  private static List<Part> refile(WriterDesk desk, String... titles) {
    return StructureChanges.refile(
        desk.entries(titles),
        StructureChanges.Destination.under(desk.entries("C1").getFirst()),
        RefileRules.of(Preferences.DEFAULTS),
        new NoteInput.Unasked());
  }

  private static PartsOutcome submit(WriterDesk desk, List<Part> parts) {
    return desk.ask(done -> desk.writer.submitParts(parts, false, done));
  }

  private static Map<String, String> with(String name, String text, String... more) {
    Map<String, String> texts = new TreeMap<>(START);
    texts.put(name, text);
    for (int i = 0; i < more.length; i += 2) {
      texts.put(more[i], more[i + 1]);
    }
    return texts;
  }

  private static Holds holds(Outcome outcome) {
    return assertInstanceOf(
            WriteResult.ReplacedNotConfirmed.class, ((Outcome.Finished) outcome).result())
        .holds();
  }

  // --- Not certain -----------------------------------------------------------

  /** The entry has gone: to undo only that it was added would leave it in no file. */
  @Test
  void aMoveWhoseSecondHalfIsNotCertainIsUndoneAsAWhole() {
    WriterDesk desk = new WriterDesk(FaultyDrive.of(START));
    desk.drive.doNotFlush("a.org");
    PartsOutcome.PartlyMade partly =
        assertInstanceOf(PartsOutcome.PartlyMade.class, submit(desk, refile(desk, "A1")));
    desk.drive.heal();
    Map<String, String> moved = with("a.org", "* A2\n", "c.org", "* C1\n** A1\n* C2\n");
    assertEquals(moved, desk.drive.texts());
    // It is not told as an entry that is in two files.
    assertEquals(
        Holds.NEW_CONTENT,
        holds(assertInstanceOf(PairOutcome.NotMade.class, partly.stopped()).cause()));
    assertEquals(List.of(FaultyDrive.ORG.resolve("c.org")), partly.done());
    assertTrue(partly.undoable());

    desk.undo();
    assertEquals(START, desk.drive.texts());
    assertFalse(desk.canUndo());
    desk.redo();
    assertEquals(moved, desk.drive.texts());
  }

  /** As long as it may not last where it was, it stays where it went. */
  @Test
  void anUndoWhoseFirstHalfIsNotCertainLeavesTheOther() {
    WriterDesk desk = new WriterDesk(FaultyDrive.of(START));
    submit(desk, refile(desk, "A1"));
    Map<String, String> moved = desk.drive.texts();
    desk.drive.doNotFlush("a.org");
    desk.undo();
    desk.drive.heal();
    Map<String, String> both = with("c.org", "* C1\n** A1\n* C2\n");
    assertEquals(both, desk.drive.texts());
    PairOutcome.HalfMade half = desk.halfUndone.getFirst();
    assertEquals(Holds.NEW_CONTENT, holds(half.first()));
    assertTrue(half.second().isEmpty());

    assertFalse(desk.canUndo());
    desk.redo();
    assertEquals(moved, desk.drive.texts());
  }

  @Test
  void aWriteThatIsNotCertainEndsACommandAndIsUndoneWithIt() {
    WriterDesk desk = new WriterDesk(FaultyDrive.of(START));
    desk.drive.doNotFlush("b.org");
    List<Part> parts =
        StructureChanges.each(
            desk.entries("A1", "B1", "C1"), _ -> new ToggleArchiveTag(), Order.FROM_THE_START);
    PartsOutcome.PartlyMade partly =
        assertInstanceOf(PartsOutcome.PartlyMade.class, submit(desk, parts));
    desk.drive.heal();
    assertEquals(1, partly.made());
    assertEquals(2, partly.left().size());
    assertEquals(Holds.NEW_CONTENT, holds(partly.cause()));
    Map<String, String> after = desk.drive.texts();
    assertEquals(START.get("c.org"), after.get("c.org"));

    // Asked for again, it concludes on the write that was not certain, and goes on.
    desk.undo();
    assertEquals(START, desk.drive.texts());
    assertFalse(desk.canUndo());
    desk.redo();
    assertEquals(after, desk.drive.texts());
  }

  /** What was undone is not certain: the rest waits, and is undone by the next Undo. */
  @Test
  void anUndoThatIsNotCertainEndsThereAndCanGoOn() {
    WriterDesk desk = new WriterDesk(FaultyDrive.of(START));
    submit(
        desk,
        StructureChanges.each(
            desk.entries("A1", "B1", "C1"), _ -> new ToggleArchiveTag(), Order.FROM_THE_START));
    Map<String, String> after = desk.drive.texts();
    desk.drive.doNotFlush("b.org");
    desk.undo();
    desk.drive.heal();
    assertEquals(with("a.org", after.get("a.org")), desk.drive.texts());
    assertEquals(1, desk.partlyUndone.size());
    assertEquals(Holds.NEW_CONTENT, holds(desk.partlyUndone.getFirst().cause()));

    desk.undo();
    assertEquals(START, desk.drive.texts());
    assertFalse(desk.canUndo());
    desk.redo();
    desk.redo();
    assertEquals(after, desk.drive.texts());
  }

  // --- Half done, until the user has looked at it ----------------------------------

  /** The four ways to a pair of which one half is refused. */
  private enum Half {
    PAIR("a.org") {
      @Override
      void act(WriterDesk desk) {
        SelectedEntry entry = desk.entries("A1").getFirst();
        List<WriteRequest> requests = new ArrayList<>();
        PairOutcome outcome =
            desk.ask(done ->
                desk.writer.submitPair(
                    entry.path(),
                    made -> {
                      requests.addAll(refile(desk, "A1").getFirst().maker().make(made, Map.of()));
                      return new OperationRequests.Pair(requests.getFirst(), requests.getLast());
                    },
                    done));
        assertInstanceOf(PairOutcome.HalfMade.class, outcome);
      }
    },
    PART("b.org") {
      @Override
      void act(WriterDesk desk) {
        PartsOutcome.PartlyMade partly =
            assertInstanceOf(PartsOutcome.PartlyMade.class, submit(desk, refile(desk, "A1", "B1")));
        assertInstanceOf(PairOutcome.HalfMade.class, partly.stopped());
      }
    },
    UNDO_OF_A_PAIR("c.org") {
      @Override
      void prepare(WriterDesk desk) {
        submit(desk, refile(desk, "A1"));
      }

      @Override
      void act(WriterDesk desk) {
        desk.undo();
        assertEquals(1, desk.halfUndone.size());
      }
    },
    UNDO_OF_PARTS("c.org") {
      @Override
      void prepare(WriterDesk desk) {
        submit(desk, refile(desk, "A1", "B1"));
      }

      @Override
      void act(WriterDesk desk) {
        desk.undo();
        assertInstanceOf(PairOutcome.HalfMade.class, desk.partlyUndone.getFirst().stopped());
      }
    };

    /** The file of the second write. */
    private final String kept;

    Half(String kept) {
      this.kept = kept;
    }

    void prepare(WriterDesk desk) {}

    abstract void act(WriterDesk desk);
  }

  /** The next start tells it again, unless the word of the user is on record. */
  @ParameterizedTest
  @EnumSource
  void aHalfDonePairIsReportedAgainUntilItIsSettled(Half half) {
    WriterDesk plain = new WriterDesk(FaultyDrive.of(START));
    half.prepare(plain);
    int from = plain.drive.calls();
    plain.drive.keep(half.kept);
    half.act(plain);
    assertEquals(1, new WriterDesk(plain.drive.afterAStop()).found.halfPairs().size());
    plain.settleHalfPair();
    int to = plain.drive.calls();
    Map<String, String> expected = plain.drive.texts();
    assertEquals(List.of(), new WriterDesk(plain.drive.afterAStop()).found.halfPairs());

    int reported = 0;
    for (int call = plain.drive.replacing(half.kept, from) + 1; call < to; call++) {
      for (Fault fault : plain.drive.faults(call)) {
        WriterDesk desk = new WriterDesk(FaultyDrive.of(START));
        half.prepare(desk);
        desk.drive.keep(half.kept, call, fault);
        half.act(desk);
        desk.settleHalfPair();
        desk.drive.heal();
        String story = fault + " " + desk.drive.describe(call);
        List<FaultyDrive> starts = new ArrayList<>(desk.drive.afterAPowerCut());
        starts.add(desk.drive.afterAStop());
        for (FaultyDrive start : starts) {
          StartUp found = new WriterDesk(start).found;
          assertEquals(List.of(), found.problems(), story);
          assertEquals(expected, start.texts(), story);
          // A record that could only not be flushed is there all the same, or lost with the power.
          if (story.contains("APPEND") && fault != Fault.AFTER_EFFECT) {
            assertEquals(1, found.halfPairs().size(), story);
          }
          reported += found.halfPairs().size();
        }
      }
    }
    assertTrue(reported > 3, reported + " reported");
  }

  // --- Cut short -------------------------------------------------------------

  /**
   * A command on entries of two files.
   *
   * @param left what a stop leaves on the way, from the beginning to the end
   */
  private record Cut(String name, Map<String, String> files, Maker maker, List<String> left) {
    @Override
    public String toString() {
      return name;
    }
  }

  private interface Maker {
    List<Part> parts(WriterDesk desk);
  }

  private static Stream<Cut> cuts() {
    Map<String, String> inFile =
        Map.of(
            "a.org",
            "#+ARCHIVE: ::* Finished\n* A1\n* A2\n",
            "b.org",
            "#+ARCHIVE: ::* Finished\n* B1\n* B2\n");
    return Stream.of(
        new Cut(
            "delete",
            START,
            desk -> StructureChanges.delete(desk.entries("A1", "B1")),
            List.of(
                "a.org: A1 A2; b.org: B1 B2; c.org: C1 C2",
                "a.org: A2; b.org: B1 B2; c.org: C1 C2",
                "a.org: A2; b.org: B2; c.org: C1 C2")),
        new Cut(
            "tag",
            START,
            desk ->
                StructureChanges.each(
                    desk.entries("A1", "B1"), _ -> new ToggleArchiveTag(), Order.FROM_THE_START),
            List.of(
                "a.org: A1 A2; b.org: B1 B2; c.org: C1 C2",
                "a.org: A1+ A2; b.org: B1 B2; c.org: C1 C2",
                "a.org: A1+ A2; b.org: B1+ B2; c.org: C1 C2")),
        new Cut(
            "refile",
            START,
            desk -> refile(desk, "A1", "B1", "C2"),
            List.of(
                "a.org: A1 A2; b.org: B1 B2; c.org: C1 C2",
                "a.org: A1 A2; b.org: B1 B2; c.org: C1 >A1 C2, reported",
                "a.org: A2; b.org: B1 B2; c.org: C1 >A1 C2",
                "a.org: A2; b.org: B1 B2; c.org: C1 >A1 >B1 C2, reported",
                "a.org: A2; b.org: B2; c.org: C1 >A1 >B1 C2",
                "a.org: A2; b.org: B2; c.org: C1 >A1 >B1 >C2")),
        new Cut(
            "archive in new files",
            START,
            desk ->
                StructureChanges.archive(desk.entries("A1", "B1"), WriterDesk.HOME, _ -> false)
                    .parts(),
            List.of(
                "a.org: A1 A2; b.org: B1 B2; c.org: C1 C2",
                "a.org: A1 A2; a.org_archive: A1; b.org: B1 B2; c.org: C1 C2, reported",
                "a.org: A2; a.org_archive: A1; b.org: B1 B2; c.org: C1 C2",
                "a.org: A2; a.org_archive: A1; b.org: B1 B2; b.org_archive: B1; c.org: C1 C2, reported",
                "a.org: A2; a.org_archive: A1; b.org: B2; b.org_archive: B1; c.org: C1 C2")),
        new Cut(
            "archive in the file",
            inFile,
            desk ->
                StructureChanges.archive(desk.entries("A1", "B1"), WriterDesk.HOME, _ -> false)
                    .parts(),
            List.of(
                "a.org: A1 A2; b.org: B1 B2",
                "a.org: A2 Finished >A1; b.org: B1 B2",
                "a.org: A2 Finished >A1; b.org: B2 Finished >B1")));
  }

  /**
   * A stop before each call of the command: whatever is done of it, no entry is lost, and the next
   * start changes nothing. It reports an entry that is in two files, and nothing else.
   */
  @ParameterizedTest
  @MethodSource("cuts")
  void aStopLeavesAPartOfTheCommand(Cut cut) {
    WriterDesk desk = new WriterDesk(FaultyDrive.of(cut.files));
    List<Part> parts = cut.maker.parts(desk);
    List<FaultyDrive> stops = new ArrayList<>();
    desk.drive.beforeEachCall(_ -> stops.add(desk.drive.afterAStop()));
    assertInstanceOf(PartsOutcome.Made.class, submit(desk, parts));
    desk.drive.beforeEachCall(_ -> {});
    stops.add(desk.drive.afterAStop());

    List<String> left = new ArrayList<>();
    for (FaultyDrive stop : stops) {
      Map<String, String> texts = stop.texts();
      StartUp found = new WriterDesk(stop).found;
      assertEquals(texts, stop.texts(), "a start writes no Org file");
      String state = describe(texts) + (found.halfPairs().isEmpty() ? "" : ", reported");
      if (left.isEmpty() || !left.getLast().equals(state)) {
        left.add(state);
      }
    }
    assertEquals(cut.left, left);
  }

  /** The entries of each file, without the empty file that a creation starts with. */
  private static String describe(Map<String, String> texts) {
    List<String> files = new ArrayList<>();
    new TreeMap<>(texts)
        .forEach((name, text) -> {
          if (!text.isEmpty()) {
            files.add(
                name
                    + ": "
                    + String.join(
                        " ",
                        text.lines()
                            .filter(line -> line.startsWith("*"))
                            .map(line -> line.replaceAll("^\\* ", "").replaceAll("^\\*\\* ", ">"))
                            .map(line -> line.replaceAll(" +:ARCHIVE:", "+"))
                            .toList()));
          }
        });
    return String.join("; ", files);
  }
}
