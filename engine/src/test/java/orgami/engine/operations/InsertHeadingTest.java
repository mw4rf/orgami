package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.engine.operations.InsertHeading.Place;
import orgami.engine.preferences.Preferences;

/** What inserting a heading refuses, and what the oracle cases do not show. */
class InsertHeadingTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);

  /** Returns the new text, or what the operation answers instead. */
  private static Object result(Place place, boolean child, String title, String text) {
    return result(place, child, title, "", text);
  }

  private static Object result(
      Place place, boolean child, String title, String preferences, String text) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    Operation operation = new InsertHeading(place, child, false, title);
    int entry = place instanceof Place.BeforeFirstHeadline ? -1 : 0;
    return switch (Harness.run(operation, Harness.file(read, text), entry, read, NOW)) {
      case Harness.Result.Written(var after, var _) -> after.text();
      case Harness.Result.Unwritten(Outcome.Refused(Refusal reason, int _)) -> reason;
      case Harness.Result.Unwritten(Outcome outcome) -> outcome;
      case Harness.Result.Stopped(var failures) -> failures;
    };
  }

  @Test
  void refusesATitleThatIsSomethingElse() {
    for (String title : List.of("TODO x", "x :a:", "[#A] x", "COMMENT x")) {
      assertEquals(
          Refusal.HEADLINE_READ_DIFFERENTLY,
          result(new Place.AfterSubtree(), false, title, "* a\n"),
          title);
    }
    assertEquals(
        Refusal.TITLE_OF_SEVERAL_LINES, result(new Place.AfterSubtree(), false, "a\n* b", "* a\n"));
  }

  /** The end of a line of text only: elsewhere Org writes on that line. */
  @Test
  void refusesALineThatIsNotThere() {
    assertEquals(
        Refusal.NO_LINE_FOR_HEADING, result(new Place.Below(1), false, "New", "* a\n* b\n"));
    assertEquals(
        Refusal.NO_LINE_FOR_HEADING, result(new Place.Below(1), false, "New", "* a\n\nText.\n"));
    assertEquals(
        Refusal.NO_LINE_FOR_HEADING, result(new Place.Below(9), false, "New", "* a\nText.\n"));
  }

  @Test
  void refusesToCutWhatBelongsTogether() {
    String block = "* a\n#+begin_example\nx\n#+end_example\n";
    assertEquals(Refusal.HEADING_CUTS_TEXT, result(new Place.Below(1), false, "New", block));
    assertEquals(Refusal.HEADING_CUTS_TEXT, result(new Place.Below(2), true, "New", block));
    assertEquals(block + "* New\n", result(new Place.Below(3), false, "New", block));
    String planned = "* a\nSCHEDULED: <2024-02-29 Thu>\n:PROPERTIES:\n:A: 1\n:END:\n";
    for (int line : new int[] {1, 2, 3}) {
      assertEquals(Refusal.HEADING_CUTS_TEXT, result(new Place.Below(line), false, "New", planned));
    }
  }

  @Test
  void refusesToIndentTheTextThatItTakes() {
    String indent = "format.adapt_indentation = true";
    assertEquals(
        Refusal.UNUSUAL_INDENTATION,
        result(new Place.Below(0), true, "New", indent, "* a\n  Text.\n"));
    assertEquals(
        "* a\n  Text.\n** New\n",
        result(new Place.Below(1), true, "New", indent, "* a\n  Text.\n"));
  }

  @Test
  void aFileThatStartsWithAHeadlineHasNothingAboveIt() {
    Place first = new Place.BeforeFirstHeadline();
    assertEquals(Refusal.NO_TEXT_BEFORE_HEADLINES, result(first, false, "New", "* a\n"));
    assertEquals(Refusal.NO_TEXT_BEFORE_HEADLINES, result(first, false, "New", "\uFEFF* a\n"));
  }

  private static String withTask(boolean child, String text, int entry) {
    Operation operation = new InsertHeading(new Place.AfterSubtree(), child, true, "New");
    Preferences preferences = Preferences.DEFAULTS;
    return Replay.after(operation, Harness.file(preferences, text), entry, preferences, NOW).text();
  }

  /** Emacs updates the grandparent instead (oracle {@code heading-todo-child}). */
  @Test
  void aTaskIsCountedByItsParent() {
    String text = "* Plan [7/9]\n** TODO Walk [7/9]\n*** DONE Child\n** TODO Last\n";
    assertEquals(
        "* Plan [7/9]\n** TODO Walk [1/2]\n*** DONE Child\n*** TODO New\n** TODO Last\n",
        withTask(true, text, 1));
    assertEquals(
        "* Plan [0/3]\n** TODO Walk [7/9]\n*** DONE Child\n** TODO New\n** TODO Last\n",
        withTask(false, text, 1));
    // Without a cookie of its own, the parent does not pass the count on.
    assertEquals(
        "* Plan [7/9]\n** TODO Walk\n*** TODO New\n",
        withTask(true, "* Plan [7/9]\n** TODO Walk\n", 1));
  }

  /** With {@code recursive} the entries further up count it too. */
  @Test
  void aTaskIsCountedFurtherUpIfTheyAskForIt() {
    String drawer = "\n:PROPERTIES:\n:COOKIE_DATA: recursive\n:END:\n";
    assertEquals(
        "* Plan [0/2]" + drawer + "** TODO Walk [0/1]\n*** TODO New\n",
        withTask(true, "* Plan [7/9]" + drawer + "** TODO Walk [7/9]\n", 1));
  }

  @Test
  void placesThatMakeNoSense() {
    assertThrows(IllegalArgumentException.class, () -> new Place.Below(-1));
    assertThrows(
        IllegalArgumentException.class,
        () -> new InsertHeading(new Place.BeforeFirstHeadline(), true, false, "New"));
    assertThrows(
        IllegalArgumentException.class,
        () -> new InsertHeading(new Place.Above(), false, true, "New"));
  }

  @Test
  void descriptionsHaveNoContent() {
    assertFalse(
        new InsertHeading(new Place.Above(), false, false, "secret").toString().contains("secret"));
  }
}
