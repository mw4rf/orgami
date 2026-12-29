package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.time.LocalDateTime;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import orgami.engine.operations.ToggleCheckbox.Change;
import orgami.engine.preferences.Preferences;

/** What toggling a checkbox answers when it writes nothing. */
class ToggleCheckboxTest {
  private static final Preferences PREFERENCES = orgami.engine.Files.preferences("");

  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);

  private static Outcome outcome(Operation operation, String text) {
    return operation.plan(
        new Situation(Harness.file(PREFERENCES, text), OptionalInt.of(0), PREFERENCES, NOW));
  }

  private static ToggleCheckbox on(int line, String text) {
    return new ToggleCheckbox(ItemPlace.inEntry(line, text));
  }

  private static void assertRefused(Refusal reason, int offset, Operation operation, String text) {
    assertEquals(new Outcome.Refused(reason, offset), outcome(operation, text));
  }

  @Test
  void refusesALineThatIsNotTheOneSeen() {
    String text = "* a\n- [ ] b\n* c\n- [ ] d\n";
    assertRefused(Refusal.LINE_CHANGED, 0, on(1, "- [ ] other"), text);
    assertRefused(Refusal.LINE_CHANGED, 0, on(9, "- [ ] b"), text);
    // The next entry is not reached.
    assertRefused(Refusal.LINE_CHANGED, 0, on(3, "- [ ] d"), text);
  }

  @Test
  void refusesWhatIsNoItem() {
    assertRefused(Refusal.NOT_AN_ITEM, 4, on(1, "text"), "* a\ntext\n");
    assertRefused(Refusal.NOT_AN_ITEM, 0, on(0, "* a"), "* a\ntext\n");
    assertRefused(
        Refusal.NOT_AN_ITEM,
        20,
        on(2, "- [ ] b"),
        "* a\n#+begin_example\n- [ ] b\n#+end_example\n");
  }

  @Test
  void refusesToChangeBoxesOfAnOrderedEntryOutOfOrder() {
    String text = "* a\n:PROPERTIES:\n:ORDERED: t\n:END:\n- [ ] b\n- [ ] c\n";
    assertRefused(Refusal.EARLIER_BOX_UNCHECKED, text.indexOf("- [ ] b"), on(5, "- [ ] c"), text);
  }

  @Test
  void refusesOtherChangesOnTheHeadline() {
    assertRefused(
        Refusal.NOT_ON_HEADLINE,
        0,
        new ToggleCheckbox(ItemPlace.inEntry(0, "* a"), Change.PARTIAL, false),
        "* a\n- [ ] b\n");
  }

  /**
   * The item to the left of the first one is in another list for the parser, not for the command.
   */
  @Test
  void refusesListsThatOrgReadsInTwoWays() {
    assertRefused(Refusal.UNUSUAL_LIST, 4, on(1, "  - [ ] b"), "* a\n  - [ ] b\n- [ ] c\n");
    String latex = "* a\n\\begin{x}\n- [ ] b\n\\end{x}\n";
    assertRefused(Refusal.UNUSUAL_LIST, 14, on(2, "- [ ] b"), latex);
    String radio = "* a\n#+attr_org: :radio t\n- [ ] b\n";
    assertRefused(
        Refusal.UNUSUAL_LIST,
        radio.indexOf("- [ ]"),
        new ToggleCheckbox(ItemPlace.inEntry(2, "- [ ] b"), Change.PRESENCE, false),
        radio);
  }

  @Test
  void refusesCookiesThatItDoesNotRead() {
    String caption = "* a\n#+caption: c [/]\n- [ ] b\n";
    assertRefused(Refusal.COOKIES_IN_BODY, 4, on(2, "- [ ] b"), caption);
    String formula = "* a\n$x [/] y$\n\n- [ ] b\n";
    assertRefused(Refusal.COOKIES_IN_BODY, 7, on(3, "- [ ] b"), formula);
    String half = "* a\n #+end_x [/] \n\n- [ ] b\n";
    assertRefused(Refusal.COOKIES_IN_BODY, half.indexOf("[/]"), on(3, "- [ ] b"), half);
    // Nothing to write there.
    String right = "* a\n#+end_x [1/1]\n\n- [ ] b\n";
    assertInstanceOf(Outcome.Planned.class, outcome(on(3, "- [ ] b"), right));
  }

  /**
   * In a file with mixed line endings the carriage return is a character of the line: it hides the
   * end of a block and an item without text. The box is written where the lists read alike, and
   * refused where they do not; the gate has nothing to refuse.
   */
  @Test
  void carriageReturnsHideBlocksAndEmptyItems() {
    String end = "* zz\n";
    String block = "* a [0/0]\r\n#+begin_quote\r\n- [ ] b\r\n#+end_quote\r\n" + end;
    assertEquals(
        block.replace("[0/0]", "[1/1]").replace("[ ]", "[X]"),
        Replay.after(on(2, "- [ ] b"), Harness.file(PREFERENCES, block), 0, PREFERENCES, NOW)
            .text());
    String inItem =
        "* a\r\n- [ ] b\r\n  #+begin_quote\r\n  - [ ] c\r\n  #+end_quote\r\n- [ ] d\r\n" + end;
    assertRefused(Refusal.UNUSUAL_LIST, inItem.indexOf("  - [ ] c"), on(3, "  - [ ] c"), inItem);
    String empty = "* a\r\n-\r\n- [ ] b\r\n" + end;
    assertRefused(
        Refusal.NOT_AN_ITEM,
        empty.indexOf("-"),
        new ToggleCheckbox(ItemPlace.inEntry(1, "-"), Change.PRESENCE, false),
        empty);
  }

  /** The mark is not a part of the line, and stays. */
  @Test
  void changesTheFirstLineAfterAByteOrderMark() {
    assertEquals(
        "\uFEFF- [X] a [0/0]\n- [ ] b\n* c\n",
        first(ItemPlace.inFile(0, "- [ ] a [/]"), -1, "\uFEFF- [ ] a [/]\n- [ ] b\n* c\n"));
    assertEquals(
        "\uFEFF* a [1/1]\n- [X] b\n",
        first(ItemPlace.inEntry(0, "* a [/]"), 0, "\uFEFF* a [/]\n- [ ] b\n"));
    assertEquals(
        "\uFEFF* a [1/1]\n- [X] b\n",
        first(ItemPlace.inEntry(1, "- [ ] b"), 0, "\uFEFF* a [/]\n- [ ] b\n"));
  }

  private static String first(ItemPlace place, int entry, String text) {
    ToggleCheckbox operation = new ToggleCheckbox(place);
    return Replay.after(operation, Harness.file(PREFERENCES, text), entry, PREFERENCES, NOW).text();
  }

  @Test
  void anItemWithoutBoxStays() {
    assertEquals(new Outcome.NoChange(), outcome(on(1, "- b"), "* a\n- b\n"));
  }

  @Test
  void printsNoContent() {
    assertFalse(on(1, "- secret").toString().contains("secret"));
  }
}
