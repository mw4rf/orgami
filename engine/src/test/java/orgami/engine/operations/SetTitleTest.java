package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

/** What the oracle cases do not show of a change of title, and what orgami refuses. */
class SetTitleTest {
  private static final String COLUMN = "tags.column = 0";

  private static String after(String title, String text) {
    return PropertiesTest.after(new SetTitle(title), COLUMN, text, 0);
  }

  private static void refuses(Refusal reason, String title, String text) {
    assertEquals(
        new Outcome.Refused(reason, 0),
        PropertiesTest.outcome(new SetTitle(title), COLUMN, text, 0));
  }

  private static void changesNothing(String title, String text) {
    assertEquals(
        new Outcome.NoChange(), PropertiesTest.outcome(new SetTitle(title), COLUMN, text, 0));
  }

  @Test
  void refusesATitleThatReadsAsSomethingElse() {
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, "TODO", "* a\n");
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, "DONE b", "* a\n");
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, "[#B] b", "* TODO a\n");
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, "b [#B] c", "* TODO a\n");
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, "b :x:", "* a\n");
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, "COMMENT b", "* a\n");
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, "COMMENT", "* TODO [#A] a :x:\n");
  }

  @Test
  void refusesSeveralLines() {
    refuses(Refusal.TITLE_OF_SEVERAL_LINES, "b\nc", "* a\n");
    refuses(Refusal.TITLE_OF_SEVERAL_LINES, "b\r", "* a\n");
  }

  /** The same words elsewhere on the line are part of the title. */
  @Test
  void acceptsWhatOnlyLooksLikeSomethingElse() {
    assertEquals("* TODO DONE b\n", after("DONE b", "* TODO a\n"));
    assertEquals("* [#A] b [#B] c\n", after("b [#B] c", "* [#A] a\n"));
    assertEquals("* b :x: :y:\n", after("b :x:", "* a :y:\n"));
    assertEquals("* COMMENTS\n", after("COMMENTS", "* a\n"));
  }

  @Test
  void anotherCookieInsideTheTitleIsRefused() {
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, "Walk [#B] dog", "* Walk [#A] dog\n");
  }

  /** The word is not part of the title that orgami shows: showing it again removes nothing. */
  @Test
  void theSameTitleKeepsTheEntryCommented() {
    changesNothing("a", "* COMMENT a\n");
    changesNothing(" a ", "* TODO a   :x:");
    changesNothing("", "* \n");
  }

  /** As a character of the title, the carriage return stays where it is. */
  @Test
  void keepsTheCarriageReturnOfAMixedFile() {
    assertEquals("* b\r\ntext\n", after("b", "* a\r\ntext\n"));
    changesNothing("a", "* a\r\ntext\n");
    refuses(Refusal.HEADLINE_READ_DIFFERENTLY, "b", "* a :x:\r\ntext\n");
  }

  /** Emacs has these cookies in the title and would remove them. */
  @Test
  void refusesToLoseAPriority() {
    refuses(Refusal.PRIORITY_IN_TITLE, "b", "* TODO [#a] a\n");
    refuses(Refusal.PRIORITY_IN_TITLE, "b", "* TODO [#A]a\n");
    refuses(Refusal.PRIORITY_IN_TITLE, "b", "* [#A]\ta\n");
    changesNothing("a", "* [#a] a\n");
  }

  @Test
  void aCommentWithoutTitleIsReplaced() {
    assertEquals("* TODO b :x:\n", after("b", "* TODO COMMENT :x:\n"));
    assertEquals("* b\n", after("b", "* \tCOMMENT a\n"));
  }

  @Test
  void refusesATabBeforeTheKeyword() {
    refuses(Refusal.TAB_BEFORE_KEYWORD, "b", "* \tTODO a\n");
  }

  @Test
  void descriptionHasNoContent() {
    assertFalse(new SetTitle("secret").toString().contains("secret"));
  }
}
