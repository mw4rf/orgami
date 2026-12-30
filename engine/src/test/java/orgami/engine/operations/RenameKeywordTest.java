package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/** {@link RenameKeyword}: what no command of Emacs does. */
class RenameKeywordTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final Preferences READ =
      Files.preferences(
          """
          [tags]
          column = -30
          [log]
          done = "time"
          [[todo.sequence]]
          active = ["TODO", "WAIT"]
          done = ["DONE"]
          """);

  private static OrgFile file(String text) {
    return Harness.file(READ, text);
  }

  private static Outcome outcome(Operation operation, String text) {
    return operation.plan(new Situation(file(text), OptionalInt.empty(), READ, NOW));
  }

  private static String after(Operation operation, String text) {
    return Replay.after(operation, file(text), 0, READ, NOW).text();
  }

  @Test
  void theLinesThatDeclareItKeepWhatIsAroundTheWord() {
    assertEquals(
        """
        #+TODO:  TODO  HOLD(w@/!)  WAITER | DONE(d!)
        #+seq_todo: HOLD
        * a
          #+TYP_TODO: X HOLD(k) |
        #+TITLE: WAIT
        """,
        after(
            new RenameKeyword("WAIT", "HOLD", false),
            """
            #+TODO:  TODO  WAIT(w@/!)  WAITER | DONE(d!)
            #+seq_todo: WAIT
            * a
              #+TYP_TODO: X WAIT(k) |
            #+TITLE: WAIT
            """));
  }

  @Test
  void itIsNoChangeOfState() {
    String text =
        """
        #+TODO: TODO WAIT(w!) | DONE(d!)
        * WAIT a
        CLOSED: [2024-01-01 Mon 10:00] SCHEDULED: <2024-01-01 Mon +1w>
        :PROPERTIES:
        :STATE: WAIT
        :END:
        :LOGBOOK:
        - State "WAIT"       from "TODO"       [2024-01-01 Mon 10:00]
        :END:
        WAIT for it
        * DONE b
        """;
    assertEquals(
        text.replace("DONE(d!)", "GONE(d!)").replace("* DONE", "* GONE"),
        after(new RenameKeyword("DONE", "GONE", false), text));
    assertEquals(
        text.replace("WAIT(w!)", "LATER(w!)").replace("* WAIT", "* LATER"),
        after(new RenameKeyword("WAIT", "LATER", false), text));
  }

  @Test
  void theTagsMoveOnlyIfTheWordIsShorterOrLonger() {
    String declared = "#+TODO: WAIT | X\n";
    String loose = declared + "* WAIT a   :t:\n";
    assertEquals(
        "#+TODO: HOLD | X\n* HOLD a   :t:\n",
        after(new RenameKeyword("WAIT", "HOLD", false), loose));
    assertEquals(
        "#+TODO: LATER | X\n* LATER a                  :t:\n",
        after(new RenameKeyword("WAIT", "LATER", false), loose));
  }

  @Test
  void aFileWithoutKeywordsOfItsOwnFollowsThePreferences() {
    String text = "* WAIT a\n* TODO b\n";
    assertEquals(new Outcome.NoChange(), outcome(new RenameKeyword("WAIT", "HOLD", false), text));
    assertEquals("* HOLD a\n* TODO b\n", after(new RenameKeyword("WAIT", "HOLD", true), text));
    // This one has its own, and not that word.
    assertEquals(
        new Outcome.NoChange(),
        outcome(new RenameKeyword("WAIT", "HOLD", true), "#+TODO: X | Y\n* WAIT a\n"));
  }

  @Test
  void theOtherPartsOfTheHeadlineAreRead() {
    String text =
        """
        * WAIT
        * WAIT [#A]
        * WAIT [#A] COMMENT a
        * WAIT COMMENT a [#B] b :t:
        * WAIT a [#C]
        * WAIT :t:
        """;
    assertEquals(
        text.replace("WAIT", "HOLD"), after(new RenameKeyword("WAIT", "HOLD", true), text));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "a b", "A(a)", "A|", "|", "COMMENT", "a\n* b", "A\t"})
  void refusesAWordThatIsNoKeyword(String word) {
    assertEquals(
        new Outcome.Refused(Refusal.INVALID_KEYWORD, 0),
        outcome(new RenameKeyword("TODO", word, true), "* TODO a\n"));
  }

  @Test
  void refusesAWordThatIsOneAlreadyOrThatATitleBeginsWith() {
    RenameKeyword done = new RenameKeyword("TODO", "DONE", true);
    assertEquals(new Outcome.Refused(Refusal.KEYWORD_EXISTS, 0), outcome(done, "* TODO a\n"));
    RenameKeyword idea = new RenameKeyword("TODO", "Idea", true);
    String text = "* TODO a\n* Idea of mine\n* Ideas\n* TODO Idea\n* Idea\n";
    assertEquals(new Outcome.Refused(Refusal.HEADLINE_READ_DIFFERENTLY, 9), outcome(idea, text));
    assertEquals(2, RenameKeyword.titlesBeginningWith(file(text), "Idea"));
    assertInstanceOf(Outcome.Planned.class, outcome(idea, "* TODO a\n* Ideas\n* TODO Idea\n"));
  }

  @Test
  void countsWhereEachKeywordIs() {
    OrgFile file = file("#+TODO: TODO(t) | DONE\n#+TODO: TODO X\n* TODO a\n* TODO b\n* WAIT c\n");
    assertEquals(
        Map.of(
            "TODO",
            new KeywordUses(2, 2),
            "DONE",
            new KeywordUses(0, 1),
            "X",
            new KeywordUses(0, 1)),
        KeywordUses.of(file));
    assertTrue(RenameKeyword.declaresKeywords(file));
    assertEquals(Map.of("WAIT", new KeywordUses(1, 0)), KeywordUses.of(file("* WAIT a\n* b\n")));
  }
}
