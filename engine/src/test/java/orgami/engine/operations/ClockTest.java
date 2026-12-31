package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.clock.RunningClocks;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.operations.ClockIn.Answer;
import orgami.engine.preferences.Preferences;
import orgami.engine.write.OperationRequests;
import orgami.store.EntryRef;
import orgami.store.PairResult;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/** What the cases of F16 do not show of clocks. */
class ClockTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5, 40);
  private static final String BODY = "log.clock_into_drawer = false";
  private static final String OLD = "CLOCK: [2024-02-29 Thu 10:00]\n";
  private static final String CLOSED =
      "CLOCK: [2024-02-29 Thu 10:00]--[2024-02-29 Thu 14:05] =>  4:05\n";
  private static final String NEW = "CLOCK: [2024-02-29 Thu 14:05]\n";
  private static final ClockIn START = new ClockIn(new Answer.Unasked());
  private static final ClockOut STOP = new ClockOut(new NoteInput.Unasked());
  private static final ClockCancel CANCEL = new ClockCancel();

  @TempDir Path directory;

  private static Harness.Result run(Operation operation, String preferences, String text) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    return Harness.run(operation, Harness.file(read, text), 0, read, NOW);
  }

  private static String written(Operation operation, String preferences, String text) {
    Harness.Result result = run(operation, preferences, text);
    return assertInstanceOf(Harness.Result.Written.class, result, result::toString).after().text();
  }

  private static void refuses(Refusal reason, int offset, Operation operation, String text) {
    assertEquals(
        new Harness.Result.Unwritten(new Outcome.Refused(reason, offset)),
        run(operation, BODY, text));
  }

  private static ClockOut until(int hour, int minute) {
    return new ClockOut(
        Optional.of(LocalDateTime.of(2024, 2, 29, hour, minute)), new NoteInput.Unasked());
  }

  private static ClockOut noted(String note) {
    return new ClockOut(new NoteInput.Text(note));
  }

  @Test
  void aSecondClockIsAskedAboutAnywhereInTheFile() {
    for (String text : List.of("* a\n" + OLD, "* a\n** b\n" + OLD, "* a\n* b\n- x\n  " + OLD)) {
      assertEquals(
          new Harness.Result.Unwritten(new Outcome.NeedsInput(Outcome.Question.RUNNING_CLOCK)),
          run(START, "", text));
    }
  }

  @Test
  void theClockOfTheEntryGoesOnUnlessItEndsEarlier() {
    String text = "* a\n:LOGBOOK:\n" + OLD + ":END:\n";
    assertEquals(
        new Harness.Result.Unwritten(new Outcome.NoChange()),
        run(new ClockIn(new Answer.Close()), "", text));
    assertEquals(
        "* a\n:LOGBOOK:\n"
            + NEW
            + "CLOCK: [2024-02-29 Thu 10:00]--[2024-02-29 Thu 11:30] =>  1:30\n:END:\n",
        written(new ClockIn(new Answer.Close(until(11, 30))), "", text));
  }

  /** The line that goes away and the one that comes are the same. */
  @Test
  void startingAgainInTheSameMinuteChangesNothing() {
    assertEquals(
        new Harness.Result.Unwritten(new Outcome.NoChange()),
        run(new ClockIn(new Answer.Cancel()), BODY, "* a\n" + NEW));
  }

  @Test
  void switchingWritesTheSameMinuteTwice() {
    assertEquals(
        "* a\n" + NEW + "* b\n" + CLOSED,
        written(new ClockIn(new Answer.Close()), BODY, "* a\n* b\n" + OLD));
    assertEquals(
        "* a\n" + NEW + "* b\n",
        written(new ClockIn(new Answer.Cancel()), BODY, "* a\n* b\n" + OLD));
  }

  /** The note of the clock that stops is asked for, and written with it. */
  @Test
  void switchingAsksForTheNote() {
    String text = "#+STARTUP: lognoteclock-out\n* a\n* b\n" + OLD;
    assertEquals(
        new Harness.Result.Unwritten(new Outcome.NeedsInput(Outcome.Question.CLOCK_NOTE)),
        run(new ClockIn(new Answer.Close()), BODY, text));
    assertEquals(
        "#+STARTUP: lognoteclock-out\n* a\n" + NEW + "* b\n" + CLOSED + "- x\n",
        written(new ClockIn(new Answer.Close(noted("x"))), BODY, text));
    assertEquals(
        new Harness.Result.Unwritten(new Outcome.NeedsInput(Outcome.Question.CLOCK_NOTE)),
        run(STOP, BODY, "#+STARTUP: LogNoteClock-Out\n* b\n" + OLD));
    assertEquals(
        "#+STARTUP: lognoteclock-out nolognoteclock-out\n* b\n" + CLOSED,
        written(STOP, BODY, "#+STARTUP: lognoteclock-out nolognoteclock-out\n* b\n" + OLD));
  }

  @Test
  void refusesToChooseBetweenClocks() {
    refuses(Refusal.SEVERAL_RUNNING_CLOCKS, 41, STOP, "* a\n" + OLD + OLD);
    refuses(Refusal.SEVERAL_RUNNING_CLOCKS, 41, CANCEL, "* a\n" + OLD + OLD);
    refuses(Refusal.SEVERAL_RUNNING_CLOCKS, 45, START, "* a\n" + OLD + "* b\n" + OLD);
  }

  /** Emacs does not stop them, or would write something else. */
  @Test
  void refusesLinesThatNoCommandWrites() {
    for (String line :
        List.of(
            "clock: [2024-02-29 Thu 10:00]",
            "CLOCK: [2024-02-29 Thu]",
            "CLOCK: [2024-02-30 Fri 10:00]",
            "CLOCK: [2024-02-28 Wed 25:00]",
            "CLOCK: [2024-02-28 Wed 10:00-11:00]",
            "CLOCK: [2024-02-28 Wed 10:00 +1d]",
            "CLOCK: <2024-02-28 Wed 10:00>",
            "CLOCK: =>  1:00",
            "#+begin_example\nCLOCK: [2024-02-29 Thu 10:00]\n#+end_example")) {
      refuses(Refusal.NO_RUNNING_CLOCK, 0, STOP, "* a\n" + line + "\n");
      refuses(Refusal.NO_RUNNING_CLOCK, 0, CANCEL, "* a\n" + line + "\n");
    }
    refuses(Refusal.NO_RUNNING_CLOCK, 0, STOP, "* a\n** b\n" + OLD);
  }

  @Test
  void refusesImpossibleEnds() {
    refuses(Refusal.CLOCK_ENDS_BEFORE_START, 11, until(9, 59), "* a\n" + OLD);
    refuses(Refusal.INVALID_TIME, 11, until(14, 6), "* a\n" + OLD);
    assertEquals("* a\n" + CLOSED, written(until(14, 5), BODY, "* a\n" + OLD));
  }

  @Test
  void stoppingTwiceIsRefused() {
    refuses(Refusal.NO_RUNNING_CLOCK, 0, STOP, written(STOP, BODY, "* a\n" + OLD));
  }

  @Test
  void refusesDayNamesThatCannotBeWritten() {
    String names = "format.day_names = \"tlh\"";
    for (Operation operation : List.of(START, STOP)) {
      Harness.Result result = run(operation, names, operation == START ? "* a\n" : "* a\n" + OLD);
      assertEquals(
          Refusal.DAY_NAMES_MISSING,
          assertInstanceOf(
                  Outcome.Refused.class,
                  assertInstanceOf(Harness.Result.Unwritten.class, result).outcome())
              .reason());
    }
    assertEquals("* a\n", written(CANCEL, names, "* a\n" + OLD));
  }

  /** A clock line in the note would run. */
  @Test
  void refusesANoteThatIsStructure() {
    String text = "* a\n:LOGBOOK:\n" + OLD + ":END:\n";
    refuses(Refusal.NOTE_READ_AS_STRUCTURE, 0, noted("x\n:END:"), text);
    refuses(Refusal.NOTE_READ_AS_STRUCTURE, 0, noted("x\n" + OLD), text);
    refuses(Refusal.NOTE_NOT_ENCODABLE, 0, noted("\uD83D"), text);
    assertEquals("ClockOut[end=Optional.empty, note=Text[length=6]]", noted("secret").toString());
  }

  @Test
  void refusesDrawerNamesWithAMeaning() {
    for (String name : List.of("END", "Properties", "a b")) {
      refuses(
          Refusal.INVALID_DRAWER_NAME,
          0,
          START,
          "* a\n:PROPERTIES:\n:CLOCK_INTO_DRAWER: " + name + "\n:END:\n");
    }
  }

  /** What Org does there is shown by no case. */
  @Test
  void refusesPlacesWithoutKnownIndentation() {
    for (String above :
        List.of(
            "* a\n- b\n  ", "* a\n#+x: y\n", "* a\n#+begin_quote\n", "* a\n#+name: x\n  | t |\n")) {
      String below = above.contains("quote") ? "#+end_quote\n" : "";
      int line = above.lastIndexOf('\n') + 1;
      refuses(Refusal.UNUSUAL_INDENTATION, line, START, above + CLOSED + below);
    }
  }

  /** The text below the line would date the entry, or be its properties. */
  @Test
  void cancellingLeavesTheMeaningOfTheTextBelow() {
    refuses(
        Refusal.TEXT_BECOMES_PLANNING, 4, CANCEL, "* a\n" + OLD + "SCHEDULED: <2024-01-02 Tue>\n");
    refuses(
        Refusal.TEXT_BECOMES_PROPERTIES,
        4,
        CANCEL,
        "* a\n:X:\n" + OLD + ":END:\n:PROPERTIES:\n:ID: x\n:END:\n");
    refuses(Refusal.LOG_READ_DIFFERENTLY, 9, CANCEL, "* a\n#+x:\n:X:\n" + OLD + ":END:\n");
  }

  @Test
  void cancellingKeepsTheOtherLines() {
    for (String rest : List.of("text\n", CLOSED, "\n\n- a\n")) {
      assertEquals(
          "* a\n:X:\n" + rest + ":END:\n",
          written(CANCEL, "", "* a\n:X:\n" + OLD + rest + ":END:\n"));
    }
    assertEquals("* a\n", written(CANCEL, "", "* a\n" + OLD.strip()));
    assertEquals("* a\r\n", written(CANCEL, "", "* a\r\n:X:\r\n" + OLD.strip() + "\r\n:END:"));
  }

  @Test
  void keepsLineEndingsAndIndentation() {
    assertEquals(
        ("* a\n\t  " + CLOSED + "\t  - x\n\t    y\n").replace("\n", "\r\n"),
        written(noted("x\ny"), BODY, ("* a\n\t  " + OLD).stripTrailing().replace("\n", "\r\n")));
    assertEquals(
        "* a\n" + CLOSED + "- x\n", written(noted("x"), BODY, ("* a\n" + OLD).stripTrailing()));
    // There the carriage return is a character of the line, which then is not one of a clock.
    refuses(Refusal.NO_RUNNING_CLOCK, 0, STOP, "* a\r\n" + OLD.strip() + "\r\n* b\n");
  }

  /** The state is what the user asks for: its clock never prevents it. */
  @Test
  void aDoneStateLeavesClocksInDoubt() {
    SetState done = new SetState(Optional.of("DONE"), new NoteInput.Unasked());
    assertEquals("* DONE a\n" + CLOSED, written(done, "", "* TODO a\n" + OLD));
    assertEquals("* DONE a\n" + OLD + OLD, written(done, "", "* TODO a\n" + OLD + OLD));
    String future = "CLOCK: [2024-02-29 Thu 15:00]\n";
    assertEquals("* DONE a\n" + future, written(done, "", "* TODO a\n" + future));
    assertEquals(
        "* DONE a\n" + CLOSED,
        written(done, "", "#+STARTUP: lognoteclock-out\n* TODO a\n" + OLD)
            .replace("#+STARTUP: lognoteclock-out\n", ""));
  }

  private static final Map<String, String> TWO_FILES =
      Map.of(OperationCase.INPUT, "* Walk\nText.\n", "target.org", "* Run\n" + OLD);

  private Session session(WritePolicy policy) {
    return new Session(directory, orgami.engine.Files.preferences(BODY), TWO_FILES, policy);
  }

  private static EntryRef first(Session session, Path file) {
    return EntryRef.capture(session.displayed(file).document(), 0);
  }

  private static OperationRequests.Pair pair(Session session, Answer answer) {
    Path other = session.org.resolve("target.org");
    return session
        .requests(NOW)
        .switchingClock(
            answer, other, first(session, other), session.file, first(session, session.file));
  }

  // --- The state that goes with a clock ------------------------------------------

  private static final String STATES =
      """
      clock.in_state = "DOING"
      clock.out_state = "WAIT"
      log.clock_into_drawer = false
      [[todo.sequence]]
      active = ["TODO", "DOING", "WAIT"]
      done = ["DONE"]
      [todo.keyword.WAIT]
      log_enter = "note"
      """;

  private static void asks(Outcome.Question question, Operation operation, String p, String text) {
    assertEquals(
        new Harness.Result.Unwritten(new Outcome.NeedsInput(question)), run(operation, p, text));
  }

  /** One note is asked for: that of the clock if the preferences want both. */
  @Test
  void theNoteOfTheStateIsAskedForAndWritten() {
    String text = "* DOING a\n" + OLD;
    String record = "- State \"WAIT\"       from \"DOING\"      [2024-02-29 Thu 14:05]";
    asks(Outcome.Question.STATE_NOTE, STOP, STATES, text);
    assertEquals(
        "* WAIT a\n" + record + " \\\\\n  Rain.\n" + CLOSED, written(noted("Rain."), STATES, text));
    assertEquals(
        "* WAIT a\n" + CLOSED, written(new ClockOut(new NoteInput.Cancelled()), STATES, text));
    String both = "log.clock_out_note = true\n" + STATES;
    asks(Outcome.Question.CLOCK_NOTE, STOP, both, text);
    assertEquals(
        "* WAIT a\n" + record + "\n" + CLOSED + "- Rain.\n", written(noted("Rain."), both, text));
  }

  /** The note of the entry whose clock stops comes first, then that of the other one. */
  @Test
  void theStateOfAClockThatStartsMayWantANoteOfItsOwn() {
    String notes = STATES + "[todo.keyword.DOING]\nlog_enter = \"note\"\n";
    String text = "* TODO b\n* DOING a\n" + OLD;
    asks(Outcome.Question.STATE_NOTE, new ClockIn(new Answer.Close()), notes, text);
    Answer stop = new Answer.Close(noted("Why."));
    asks(Outcome.Question.STATE_NOTE, new ClockIn(stop), notes, text);
    String after = written(new ClockIn(stop, new NoteInput.Text("Go.")), notes, text);
    assertTrue(after.startsWith("* DOING b\n- State \"DOING\""), after);
    assertTrue(after.indexOf("Go.") < after.indexOf("* WAIT a"), after);
    assertTrue(after.indexOf("* WAIT a") < after.indexOf("Why."), after);
  }

  /** A note that would be lost is refused. */
  @Test
  void aNoteThatNothingAsksForStartsNoClock() {
    refuses(
        Refusal.NOTE_NOT_EXPECTED,
        0,
        new ClockIn(new Answer.Unasked(), new NoteInput.Text("x")),
        "* TODO a\n");
  }

  /** An entry that repeats goes on by itself, however old its date is. */
  @Test
  void theStateOfAClockAsksNothingAboutRepetitions() {
    String text = "* TODO a\nSCHEDULED: <2020-01-01 Wed ++1d>\n" + OLD;
    assertTrue(
        written(STOP, "clock.out_state = \"DONE\"", text)
            .startsWith("* TODO a\nSCHEDULED: <2024-03-01 Fri ++1d>\n"));
  }

  private static PairResult submit(Session session, OperationRequests.Pair pair) {
    return session.coordinator.submitPair(pair.first(), pair.second()).join();
  }

  private static long running(Session session) {
    WorkspaceIndex index =
        WorkspaceIndex.of(
            OperationCase.texts(session.org).keySet().stream()
                .map(name -> FileIndex.of(session.displayed(session.org.resolve(name))))
                .toList());
    return RunningClocks.of(index).size();
  }

  @Test
  void oneClockRunsInTwoFiles() {
    try (Session session = session(WritePolicy.ALWAYS)) {
      assertInstanceOf(PairResult.Done.class, submit(session, pair(session, new Answer.Close())));
      assertEquals(
          Map.of(
              OperationCase.INPUT, "* Walk\n" + NEW + "Text.\n", "target.org", "* Run\n" + CLOSED),
          OperationCase.texts(session.org));
      assertEquals(1, running(session));
    }
  }

  @Test
  void aClockInAnotherFileCanBeCancelled() {
    try (Session session = session(WritePolicy.ALWAYS)) {
      assertInstanceOf(PairResult.Done.class, submit(session, pair(session, new Answer.Cancel())));
      assertEquals("* Run\n", OperationCase.texts(session.org).get("target.org"));
      assertEquals(1, running(session));
    }
  }

  /** A clock that was started in the target since it was displayed: neither file changes. */
  @Test
  void aSecondClockInTheTargetStopsBoth() throws Exception {
    try (Session session = session(WritePolicy.ALWAYS)) {
      OperationRequests.Pair pair = pair(session, new Answer.Close());
      Files.writeString(session.file, "* Walk\nText.\n* Other\n" + OLD);
      Map<String, String> before = OperationCase.texts(session.org);
      PairResult.NothingDone nothing =
          assertInstanceOf(PairResult.NothingDone.class, submit(session, pair));
      assertInstanceOf(WriteResult.Refused.class, nothing.result());
      assertEquals(before, OperationCase.texts(session.org));
    }
  }

  /** The clock has stopped and no other runs; the next start says what was not made. */
  @Test
  void aFailureBetweenTheTwoFilesNeverLeavesTwoClocks() {
    WritePolicy onlyTheFirst =
        (file, _) ->
            file.endsWith(OperationCase.INPUT)
                    && Session.read(file.resolveSibling("target.org")).contains("--")
                ? new WritePolicy.Answer.Refuse(new WritePolicy.Reason("test.interrupted", ""))
                : new WritePolicy.Answer.Allow();
    Map<String, String> half =
        Map.of(OperationCase.INPUT, "* Walk\nText.\n", "target.org", "* Run\n" + CLOSED);
    try (Session session = session(onlyTheFirst)) {
      assertInstanceOf(
          PairResult.HalfDone.class, submit(session, pair(session, new Answer.Close())));
      assertEquals(half, OperationCase.texts(session.org));
      assertEquals(0, running(session));
    }
    try (Session next =
        new Session(directory, Preferences.DEFAULTS, Map.of(), WritePolicy.ALWAYS)) {
      assertEquals(1, next.coordinator.started().join().halfPairs().size());
      assertEquals(half, OperationCase.texts(next.org));
    }
  }

  @Test
  void aPairIsOfTwoFilesAndNeedsAnAnswer() {
    try (Session session = session(WritePolicy.ALWAYS)) {
      EntryRef entry = first(session, session.file);
      OperationRequests requests = session.requests(NOW);
      assertThrows(
          IllegalArgumentException.class,
          () ->
              requests.switchingClock(
                  new Answer.Close(), session.file, entry, session.file, entry));
      assertThrows(IllegalArgumentException.class, () -> pair(session, new Answer.Unasked()));
    }
  }
}
