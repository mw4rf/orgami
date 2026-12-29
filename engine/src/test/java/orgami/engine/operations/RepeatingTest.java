package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/** What completing an entry that repeats asks and refuses, and what no case of the oracle has. */
class RepeatingTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final Outcome FAR = new Outcome.NeedsInput(Outcome.Question.MANY_REPETITIONS);

  private static SetState done(NoteInput note, Repetition repetition) {
    return new SetState(Optional.of("DONE"), note, repetition);
  }

  private static SetState done(Repetition repetition) {
    return done(new NoteInput.Unasked(), repetition);
  }

  private static Outcome outcome(SetState operation, String preferences, String text) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    return operation.plan(new Situation(Harness.file(read, text), OptionalInt.of(0), read, NOW));
  }

  private static Outcome outcome(String text) {
    return outcome(done(Repetition.CONTINUE), "", text);
  }

  private static String scheduled(String stamp) {
    return "* TODO a\nSCHEDULED: " + stamp + "\n";
  }

  private static String after(SetState operation, String preferences, String text, int entry) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    return Replay.after(operation, Harness.file(read, text), entry, read, NOW).text();
  }

  /** Returns the timestamp that takes the place of a scheduled one. */
  private static String moved(String stamp, LocalDateTime now) {
    OrgFile file = Harness.file(Preferences.DEFAULTS, scheduled(stamp));
    String text =
        Replay.after(done(Repetition.CONTINUE_FAR), file, 0, Preferences.DEFAULTS, now).text();
    return text.lines().skip(1).findFirst().orElseThrow().substring("SCHEDULED: ".length());
  }

  private static void assertRefused(Refusal reason, String text) {
    assertEquals(reason, assertInstanceOf(Outcome.Refused.class, outcome(text)).reason(), text);
  }

  /** Found by the fuzzer (seeds 6000222334, 5300013937). */
  @Test
  void refusesToEndARepeaterOnHalfABlock() {
    String text = "* TODO a\n#+begin_exampleSCHEDULED: <2024-02-27 Tue +1w>\n";
    assertRefused(Refusal.TIMESTAMP_NOT_MOVABLE, text);
    Outcome ended = outcome(done(Repetition.END), "", text);
    assertEquals(
        Refusal.TIMESTAMP_NOT_MOVABLE, assertInstanceOf(Outcome.Refused.class, ended).reason());
  }

  @Test
  void asksBeforeTheTenthStep() {
    assertInstanceOf(Outcome.Planned.class, outcome(scheduled("<2024-02-21 Wed ++1d>")));
    assertEquals(FAR, outcome(scheduled("<2024-02-20 Tue ++1d>")));
    assertInstanceOf(
        Outcome.Planned.class,
        outcome(done(Repetition.CONTINUE_FAR), "", scheduled("<2024-02-20 Tue ++1d>")));
    // Of the three kinds, this one alone goes step by step.
    assertInstanceOf(Outcome.Planned.class, outcome(scheduled("<2020-02-20 Thu +1d>")));
    assertInstanceOf(Outcome.Planned.class, outcome(scheduled("<2020-02-20 Thu .+1d>")));
  }

  @Test
  void everyUnitCountsItsSteps() {
    assertEquals(FAR, outcome(scheduled("<2024-02-28 Wed 08:00 ++3h>")));
    assertEquals(FAR, outcome(scheduled("<2023-12-01 Fri ++1w>")));
    assertEquals(FAR, outcome(scheduled("<2023-04-30 Sun ++1m>")));
    assertEquals(FAR, outcome(scheduled("<2014-03-01 Sat ++1y>")));
    assertInstanceOf(Outcome.Planned.class, outcome(scheduled("<2023-06-01 Thu ++1m>")));
    assertInstanceOf(Outcome.Planned.class, outcome(scheduled("<2015-03-01 Sun ++1y>")));
  }

  /** The two questions come one after the other, as in Emacs. */
  @Test
  void asksForTheNoteAfterTheSteps() {
    String text = scheduled("<2024-02-10 Sat ++1d>");
    String notes = "log.repeat = \"note\"";
    assertEquals(FAR, outcome(done(Repetition.CONTINUE), notes, text));
    assertEquals(
        new Outcome.NeedsInput(Outcome.Question.STATE_NOTE),
        outcome(done(Repetition.CONTINUE_FAR), notes, text));
    assertEquals(
        new Outcome.NeedsInput(Outcome.Question.CLOSING_NOTE),
        outcome(done(Repetition.CONTINUE_FAR), "log.done = \"note\"", text));
    assertInstanceOf(
        Outcome.Planned.class,
        outcome(done(new NoteInput.Text("x"), Repetition.CONTINUE_FAR), notes, text));
  }

  @Test
  void refusesWhatEmacsDoesNotFinish() {
    assertRefused(Refusal.TIME_MISSING, scheduled("<2024-02-29 Thu +2h>"));
    assertRefused(
        Refusal.UNUSUAL_TIMESTAMP, scheduled("<2024-02-27 Tue +1w>") + "<2024-02-27 Tue ++0d>\n");
    assertRefused(
        Refusal.UNUSUAL_TIMESTAMP, scheduled("<2024-02-27 Tue 10:00-12:00 .+2d/4d -10d>"));
  }

  @Test
  void refusesATimestampThatIsNotReadAlike() {
    assertRefused(Refusal.UNUSUAL_TIMESTAMP, scheduled("<2024-02-27 Tue +1w +2d>"));
    assertRefused(Refusal.UNUSUAL_TIMESTAMP, scheduled("<2024-02-30 Fri +1w>"));
    assertRefused(Refusal.UNUSUAL_TIMESTAMP, scheduled("<2024-02-27 Tue +99999d>"));
    assertRefused(Refusal.INVALID_DATE, scheduled("<9999-12-31 Fri +1w>"));
  }

  /** The gate wants the line that opens a block alone unchanged. */
  @Test
  void refusesARepeaterOnHalfABlock() {
    assertRefused(
        Refusal.TIMESTAMP_NOT_MOVABLE, "* TODO a\n#+begin_example <2024-02-27 Tue +1w>\ntext\n");
    assertRefused(
        Refusal.TIMESTAMP_NOT_MOVABLE,
        scheduled("<2024-02-27 Tue +1w>") + "#+begin_example <2024-02-27 Tue +1w>\n");
  }

  @Test
  void refusesAnUnusualPlanningLine() {
    assertRefused(Refusal.UNUSUAL_PLANNING_LINE, "* TODO a\nscheduled: <2024-02-27 Tue +1w>\n");
    assertRefused(
        Refusal.UNUSUAL_PLANNING_LINE,
        "* TODO a\ndeadline: <2024-02-27 Tue>\n<2024-02-27 Tue +1w>\n");
    assertRefused(
        Refusal.UNUSUAL_PLANNING_LINE,
        "* TODO a\nSCHEDULED: <2024-02-27 Tue +1w> SCHEDULED: <2024-02-28 Wed>\n");
    assertRefused(
        Refusal.UNUSUAL_PLANNING_LINE, scheduled("<2024-02-27 Tue +1w>--<2024-02-28 Wed +1w>"));
    assertRefused(
        Refusal.UNUSUAL_PLANNING_LINE,
        "* TODO a\n  SCHEDULED: <2024-02-27 Tue>\n<2024-02-27 Tue +1w>\n");
    assertRefused(
        Refusal.PLANNING_TEXT_LOST,
        "* TODO a\nSCHEDULED: <2024-02-27 Tue> b DEADLINE: <2024-02-27 Tue +1w>\n");
  }

  @Test
  void refusesANoteThatNothingRecords() {
    Outcome outcome =
        outcome(
            done(new NoteInput.Text("x"), Repetition.CONTINUE),
            "",
            scheduled("<2024-02-27 Tue +1w>"));
    assertEquals(new Outcome.Refused(Refusal.NOTE_NOT_EXPECTED, 0), outcome);
  }

  /** The seconds of the clock are not in a timestamp. */
  @Test
  void hoursCountFromThisMinute() {
    LocalDateTime now = NOW.plusSeconds(59);
    assertEquals("<2024-02-29 Thu 16:05 .+2h>", moved("<2024-02-28 Wed 08:30 .+2h>", now));
    assertEquals("<2024-02-29 Thu 16:05 .+2h>", moved("<2030-02-28 Thu 08:30 .+2h>", now));
    assertEquals("<2024-02-29 Thu 15:05 ++1h>", moved("<2024-02-29 Thu 14:05 ++1h>", now));
    assertEquals("<2024-02-29 Thu 14:06 ++1h>", moved("<2024-02-29 Thu 13:06 ++1h>", now));
  }

  @Test
  void manyStepsAreNotCountedOneByOne() {
    assertEquals("<2024-02-29 Thu 15:00 ++1h>", moved("<0001-01-01 Mon 00:00 ++1h>", NOW));
    assertEquals("<2024-03-01 Fri ++1m>", moved("<0001-01-01 Mon ++1m>", NOW));
  }

  /** No case has an inherited one: the oracle does not translate {@code [[property]]}. */
  @Test
  void nextStateFollowsTheInheritanceOfItsProperty() {
    String text =
        """
        #+TODO: TODO NEXT | DONE
        * Plan
        :PROPERTIES:
        :REPEAT_TO_STATE: NEXT
        :END:
        ** TODO Walk
        SCHEDULED: <2024-02-27 Tue +1w>
        """;
    String inherited = "[[property]]\nkey = \"REPEAT_TO_STATE\"\ninherit = true\n";
    SetState done = done(Repetition.CONTINUE);
    assertTrue(after(done, inherited, text, 1).contains("** NEXT Walk"));
    assertTrue(after(done, "", text, 1).contains("** TODO Walk"));
  }

  @Test
  void endingIsForGood() {
    String text = scheduled("<2024-02-10 Sat ++1d>");
    String ended = after(done(Repetition.END), "", text, 0);
    assertEquals("* DONE a\nSCHEDULED: <2024-02-10 Sat ++0d>\n", ended);
    String again = ended.replace("DONE", "TODO");
    assertEquals(ended, after(done(Repetition.CONTINUE), "", again, 0));
    assertFalse(after(done(Repetition.CONTINUE_FAR), "", text, 0).contains("DONE a"));
  }

  /** Emacs would never finish on the first text, and change the block of the second. */
  @Test
  void endingRefusesWhatEmacsDoesNotShow() {
    String text = scheduled("<2024-02-27 Tue +1w>");
    for (String more :
        new String[] {
          "<2024-02-28 Wed>\n", "#+begin_example\n<2024-02-28 Wed +1w>\n#+end_example\n"
        }) {
      assertEquals(
          Refusal.UNUSUAL_TIMESTAMP,
          assertInstanceOf(Outcome.Refused.class, outcome(done(Repetition.END), "", text + more))
              .reason());
    }
  }

  @Test
  void whatIsDoneDoesNotRepeatAgain() {
    assertEquals(
        new Outcome.NoChange(), outcome(scheduled("<2024-02-27 Tue +1w>").replace("TODO", "DONE")));
  }
}
