package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.SetPriority.Choice;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/** What F03 and F04 answer where no case of the oracle says it. */
class PriorityAndTagsTest {
  private static final Outcome NOTHING = new Outcome.NoChange();
  private static final String ONE_SPACE = "tags.column = 0";

  private static final SetPriority NONE = new SetPriority(new Choice.None());

  private static SetPriority to(int value) {
    return new SetPriority(new Choice.Value(value));
  }

  private static SetPriority up(boolean again) {
    return new SetPriority(new Choice.Step(true, again));
  }

  private static SetTags tags(String... tags) {
    return new SetTags(List.of(tags));
  }

  private static Outcome outcome(Operation operation, String preferences, String text) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    return operation.plan(
        new Situation(
            Harness.file(read, text),
            OptionalInt.of(0),
            read,
            LocalDateTime.of(2024, 2, 29, 14, 5)));
  }

  private static String after(Operation operation, String text) {
    return after(operation, ONE_SPACE, text);
  }

  private static String after(Operation operation, String preferences, String text) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    return Replay.after(
            operation, Harness.file(read, text), 0, read, LocalDateTime.of(2024, 2, 29, 14, 5))
        .text();
  }

  private static void refuses(Refusal reason, Operation operation, String text) {
    int start = text.indexOf('*');
    assertEquals(new Outcome.Refused(reason, start), outcome(operation, ONE_SPACE, text));
  }

  @Test
  void theSamePriorityChangesNothing() {
    assertEquals(NOTHING, outcome(to('A'), ONE_SPACE, "* TODO [#A] a :b:"));
    assertEquals(NOTHING, outcome(to('B'), "", "* a [#B] c \n"));
  }

  @Test
  void refusesAPriorityOutsideTheRange() {
    refuses(Refusal.PRIORITY_OUT_OF_RANGE, to('D'), "* a\n");
    refuses(Refusal.PRIORITY_OUT_OF_RANGE, to('D'), "* [#A] a\n");
    refuses(Refusal.PRIORITY_OUT_OF_RANGE, to(1), "* a\n");
    refuses(Refusal.PRIORITY_OUT_OF_RANGE, to('A'), "#+PRIORITIES: B D C\n* a\n");
    // The first line of the file wins over the preferences too.
    assertEquals(
        new Outcome.Refused(Refusal.PRIORITY_OUT_OF_RANGE, 21),
        outcome(to('E'), "priorities.lowest = \"E\"", "#+PRIORITIES: A C B \n* a\n"));
  }

  /** A file can declare characters that no cookie has, or the range upside down. */
  @Test
  void refusesWhatNoCookieHas() {
    refuses(Refusal.PRIORITY_OUT_OF_RANGE, to('a'), "#+PRIORITIES: a c b\n* a\n");
    refuses(Refusal.PRIORITY_OUT_OF_RANGE, up(false), "#+PRIORITIES: a c b\n* a\n");
    refuses(Refusal.PRIORITY_OUT_OF_RANGE, up(true), "#+PRIORITIES: a c b\n* a\n");
    refuses(Refusal.PRIORITY_OUT_OF_RANGE, to(91), "#+PRIORITIES: 1 99 5\n* a\n");
    refuses(Refusal.PRIORITY_OUT_OF_RANGE, to('B'), "#+PRIORITIES: C A B\n* a\n");
  }

  @Test
  void refusesToRemoveAPriorityThatIsNotThere() {
    refuses(Refusal.NO_PRIORITY, NONE, "* TODO a   :b:\n");
  }

  @Test
  void refusesATabAroundTheKeyword() {
    refuses(Refusal.TAB_BEFORE_KEYWORD, to('A'), "* \tTODO a\n");
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, to('A'), "* TODO\t\n");
    // A cookie that is there is found without the keyword.
    assertEquals("* \tTODO [#B] a\n", after(to('B'), "* \tTODO [#A] a\n"));
  }

  /** The cookie or the word COMMENT that follows would take another meaning. */
  @Test
  void refusesToChangeMoreThanThePriority() {
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, NONE, "* [#A] a [#B]\n");
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, NONE, "* [#A] TODO a\n");
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, NONE, "* COMMENT [#A] a\n");
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, NONE, "* a [#A] COMMENT b\n");
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, to('A'), "* TODO  COMMENT a\n");
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, NONE, "* [#A]:b:\n");
  }

  @Test
  void changesACookieInATitleWithTags() {
    assertEquals("* TODO a [#B] c :d:\n", after(to('B'), "* TODO a [#A] c :d:\n"));
    assertEquals("* TODO a :d:\n", after(NONE, "* TODO a [#A] :d:\n"));
    assertEquals("* TODO ab\n", after(NONE, "* TODO a[#A]b\n"));
  }

  @Test
  void theSameTagsChangeNothing() {
    assertEquals(NOTHING, outcome(tags("b", "c"), ONE_SPACE, "* a :b:c: \t"));
    assertEquals(NOTHING, outcome(tags(), "", "* a  "));
  }

  @Test
  void refusesWhatIsNoTag() {
    for (String wrong :
        List.of(
            "",
            "a-b",
            "a.b",
            "a:b",
            ":a",
            "a:",
            " a",
            "a ",
            "a\tb",
            "a\nb",
            "a\n* b",
            "\r",
            "\uD83D",
            "\uD83D\uDE00",
            "\u20AC",
            "\u00BD",
            "a\u200Bb")) {
      assertFalse(SetTags.isTag(wrong));
      refuses(Refusal.INVALID_TAG, tags("a", wrong), "* a :b:\n");
    }
    for (String right :
        List.of("a", "_", "@home", "#", "100%", "\u00E9", "e\u0301", "\u6F22", "\u0663")) {
      assertTrue(SetTags.isTag(right), right);
    }
  }

  /** Without the last group, the one before it would be the tags. */
  @Test
  void refusesToTurnTheTitleIntoTags() {
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, tags(), "* a :b: :c:\n");
    assertEquals("* a :b: :d:\n", after(tags("d"), "* a :b: :c:\n"));
  }

  /** With mixed line endings the carriage return is the end of the title: no tags go before it. */
  @Test
  void refusesTagsNextToACarriageReturn() {
    assertEquals(
        new Outcome.Refused(Refusal.CARRIAGE_RETURN, 8),
        outcome(tags("b"), ONE_SPACE, "* TODO a\r\n* c\n"));
    assertEquals(
        new Outcome.Refused(Refusal.CARRIAGE_RETURN, 6),
        outcome(tags("b"), ONE_SPACE, "* TODO\r\n* c\n"));
    // Without the tags it would be a part of the line ending, or of the one that is added.
    assertEquals(
        new Outcome.Refused(Refusal.CARRIAGE_RETURN, 8),
        outcome(tags(), ONE_SPACE, "* a\r :b:\n* c\n"));
    assertEquals(
        new Outcome.Refused(Refusal.CARRIAGE_RETURN, 8), outcome(tags(), ONE_SPACE, "* a\r :b:"));
  }

  /** The word is then a title, as after {@code priority-add-undeclared-keyword}. */
  @Test
  void aCarriageReturnHidesAKeyword() {
    String text = "* TODO\r\n* c\n";
    OrgFile file = Harness.file(orgami.engine.Files.preferences(""), text);
    EntryInfo entry = FileOutline.of(file).entries().getFirst();
    assertEquals(Optional.empty(), entry.keyword());
    assertEquals("TODO\r", entry.title());
    assertEquals("* [#A] TODO\r\n* c\n", after(to('A'), text));
  }

  /** As {@code tags-column-minus-20-one-short}; there is always one space. */
  @Test
  void tagsThatNoLongerFitGoPastTheColumn() {
    String column = "tags.column = -22";
    String exact = "* TODO Walk dog 12 :a:\n";
    String wider = "* TODO [#A] Walk dog 12 :a:\n";
    assertEquals(wider, after(to('A'), column, exact));
    assertEquals(exact, after(NONE, column, wider));
    assertEquals("* TODO Walk dog 12 :a:bc:\n", after(tags("a", "bc"), column, exact));
    assertEquals("* TODO Walk     :a:bc:\n", after(tags("a", "bc"), column, "* TODO Walk :a:\n"));
    assertEquals("* a :b:\n", after(tags("b"), "tags.column = 2", "* a\n"));
  }

  @Test
  void hidesTheTags() {
    assertEquals("SetTags[tags=2]", tags("a", "b").toString());
  }
}
