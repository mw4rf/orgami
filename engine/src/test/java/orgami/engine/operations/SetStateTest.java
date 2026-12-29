package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.Preferences;

/** What setting a state and updating cookies answer when they write nothing. */
class SetStateTest {
  private static final Outcome NOTHING = new Outcome.NoChange();

  private static Outcome outcome(Operation operation, String preferences, String text) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    return operation.plan(
        new Situation(
            Harness.file(read, text),
            OptionalInt.of(0),
            read,
            LocalDateTime.of(2024, 2, 29, 14, 5)));
  }

  private static SetState to(String state) {
    return new SetState(Optional.of(state), new NoteInput.Unasked());
  }

  private static Outcome refused(Refusal reason, int offset) {
    return new Outcome.Refused(reason, offset);
  }

  @Test
  void refusesAnUnknownState() {
    assertEquals(refused(Refusal.UNKNOWN_STATE, 0), outcome(to("NONE"), "", "* TODO a\n"));
  }

  /** The step that moves the dates is F02. */
  @Test
  void refusesToCompleteWhatRepeats() {
    String planned = "* TODO a\nSCHEDULED: <2024-02-29 Thu +1w>\n";
    assertEquals(refused(Refusal.REPEATING_ENTRY, 0), outcome(to("DONE"), "", planned));
    assertEquals(
        refused(Refusal.REPEATING_ENTRY, 0),
        outcome(to("DONE"), "", "* TODO a\n<2024-02-29 Thu 10:00 .+2d>\n"));
    assertEquals(NOTHING, outcome(to("DONE"), "", planned.replace("TODO", "DONE")));
  }

  @Test
  void asksForTheNoteThatIsWanted() {
    String keywords = "#+TODO: TODO WAIT(w@) | DONE(d@)\n* TODO a\n";
    assertEquals(
        new Outcome.NeedsInput(Outcome.Question.STATE_NOTE), outcome(to("WAIT"), "", keywords));
    assertEquals(
        new Outcome.NeedsInput(Outcome.Question.CLOSING_NOTE),
        outcome(to("DONE"), "log.done = \"note\"", "* TODO a\n"));
  }

  @Test
  void refusesANoteThatNothingRecords() {
    assertEquals(
        refused(Refusal.NOTE_NOT_EXPECTED, 0),
        outcome(new SetState(Optional.of("DONE"), new NoteInput.Text("x")), "", "* TODO a\n"));
  }

  @Test
  void refusesToLoseTextOfThePlanningLine() {
    String text = "* DONE a\nCLOSED: [2024-01-02 Tue 08:00] at last SCHEDULED: <2024-01-02 Tue>\n";
    // Without logging, CLOSED stays and nothing is lost.
    assertEquals(
        refused(Refusal.PLANNING_TEXT_LOST, 9), outcome(to("TODO"), "log.done = \"time\"", text));
  }

  @Test
  void theSameStateChangesNothing() {
    assertEquals(NOTHING, outcome(to("TODO"), "", "* TODO a\n"));
    assertEquals(
        NOTHING, outcome(new SetState(Optional.empty(), new NoteInput.Unasked()), "", "* a\n"));
  }

  /** The cookies of the list items are updated too; in a caption no case shows what Emacs does. */
  @Test
  void refusesCookiesThatItDoesNotUpdate() {
    String text = "* a [/]\n#+caption: b [/]\n- [X] c\n";
    assertEquals(refused(Refusal.COOKIES_IN_BODY, 8), outcome(new UpdateCookies(false), "", text));
    assertEquals(refused(Refusal.COOKIES_IN_BODY, 8), outcome(new UpdateCookies(true), "", text));
    assertEquals(
        refused(Refusal.CHECKBOX_IN_LITERAL_TEXT, 0),
        outcome(
            new UpdateCookies(false), "", "* a [/]\n#+begin_example\n- [X] c\n#+end_example\n"));
  }

  @Test
  void rightCookiesStay() {
    assertEquals(NOTHING, outcome(new UpdateCookies(false), "", "* a [1/1]\n- [X] b\n"));
  }
}
