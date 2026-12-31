package orgami.engine.editing.lists;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.engine.editing.lists.ListEditing.COMMANDS;
import static orgami.engine.editing.lists.ListEditing.after;
import static orgami.engine.editing.lists.ListEditing.check;
import static orgami.engine.editing.lists.ListEditing.input;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.editing.lists.ListRefusal.ByCommand;
import orgami.engine.editing.lists.ListRefusal.ByOperation;
import orgami.engine.operations.ListReading;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.ToggleCheckbox.Change;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.orgcore.edit.TextEdit;

/** What the oracle cases do not say of the commands. */
class ListCommandsTest {
  private static final ListResult NOTHING = new ListResult.NothingToDo();

  private static ListResult run(String command, String marked) {
    return COMMANDS.get(command).apply(input(marked));
  }

  private static ListResult refused(ByCommand reason) {
    return new ListResult.Refused(reason);
  }

  private static ListResult refused(Refusal reason) {
    return new ListResult.Refused(new ByOperation(reason));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "|",
        "Some| text\n",
        "* Head|line\n- One\n",
        "- One\n\nText| after\n",
        "- One\n\n\n|\n",
        "#+begin_src sh\n- On|e\n#+end_src\n"
      })
  void nothingToDoOutsideAList(String marked) {
    COMMANDS.forEach((name, command) -> {
      if (!marked.startsWith("* ")) {
        assertEquals(NOTHING, command.apply(input(marked)), name);
      }
    });
    assertEquals(NOTHING, run("continue", marked));
    assertEquals(NOTHING, run("insert", marked));
  }

  @Test
  void nothingToDoInATable() {
    ListInput input = ListEditing.input("- One\n  | a | b |\n", 10, Preferences.DEFAULTS);
    assertEquals(NOTHING, ListCommands.continueList(input));
    assertEquals(NOTHING, ListCommands.insertItem(input, false));
  }

  /** Those of Org too work on the line of the bullet alone, but for a new item. */
  @Test
  void otherLinesOfAnItemHaveNoCommand() {
    COMMANDS.forEach((name, command) -> {
      if (!name.equals("continue") && !name.startsWith("insert")) {
        assertEquals(NOTHING, command.apply(input("- One\n- Two\n  mo|re\n")), name);
      }
    });
  }

  @Test
  void aListThatIsRightNeedsNoRepair() {
    assertEquals(NOTHING, run("repair", "- O|ne\n  - Child\n"));
  }

  @Test
  void enterKeepsTheBoxOfTheItem() {
    check("continue", "- [X] One|\n", "- [X] One\n- [ ] |\n");
    check("continue", "- One|\n", "- One\n- |\n");
    // A term alone is a text.
    check("continue", "- term :: |\n", "- term ::\n- | :: \n");
  }

  @Test
  void enterInAnItemWithoutText() {
    assertEquals(NOTHING, run("continue", "- One\n- |\n"));
    assertEquals(NOTHING, run("continue", "- [ ] |\n"));
    assertEquals(NOTHING, run("continue", "1.|"));
    // Its body has text.
    check("continue", "-\n  more|\n", "- \n   more\n- |\n");
  }

  private static final Preferences ENDING_LISTS =
      new PreferencesReader().read("editor.enter_on_empty_item = \"end-list\"\n").preferences();

  private static void checkLeaving(String marked, String expected) {
    int caret = marked.indexOf('|');
    String text = marked.substring(0, caret) + marked.substring(caret + 1);
    ListInput input = ListEditing.input(text, caret, ENDING_LISTS);
    ListResult result = ListCommands.continueList(input);
    assertEquals(
        expected, ListEditing.marked(after(input, result), ListEditing.caret(input, result)));
  }

  @Test
  void enterInAnItemWithoutTextMayEndTheList() {
    checkLeaving("- One\n- |\n", "- One\n|\n");
    checkLeaving("- One\n- |", "- One\n|");
    checkLeaving("- One\n-| [ ] \n", "- One\n|\n");
    checkLeaving("1. One\r\n2. |\r\nText\r\n", "1. One\r\n|\r\nText\r\n");
    checkLeaving("|- \n", "|\n");
    // The item with a text goes on as ever.
    checkLeaving("- One|\n", "- One\n- |\n");
  }

  @Test
  void anItemInAnotherGoesOutFirst() {
    checkLeaving("- One\n  - Two\n  - |\n", "- One\n  - Two\n- |\n");
    checkLeaving("- [ ] One\n  - [X] Two\n  - [ ] |\n", "- [X] One\n  - [X] Two\n- [ ] |\n");
    checkLeaving("- One\n  1. Two\n     - |\n", "- One\n  1. Two\n  2. |\n");
  }

  @Test
  void theItemsAfterOneThatGoesFollow() {
    checkLeaving("1. One\n2. |\n3. Three\n4. Four\n", "1. One\n|\n2. Three\n3. Four\n");
    checkLeaving("1. |\n2. Two\n", "|\n1. Two\n");
    checkLeaving("* Walk [0/2]\n- [ ] One\n- [ ] |\n", "* Walk [0/1]\n- [ ] One\n|\n");
  }

  @Test
  void theLineLeftHasTheIndentationOfTheTextAround() {
    checkLeaving("Text\n  - One\n  - |\n", "Text\n  - One\n|\n");
    checkLeaving("  Text\n\n  - One\n  - |\n", "  Text\n\n  - One\n  |\n");
    checkLeaving("* Head\n  - One\n  - |\n", "* Head\n  - One\n  |\n");
  }

  @Test
  void anItemWithSomethingUnderItIsNotEmpty() {
    checkLeaving("- |\n  more\n", "- |\n  more\n");
    checkLeaving("- |\n  - Child\n", "- |\n  - Child\n");
  }

  @Test
  void anIncompleteLastLineStaysSo() {
    check("continue", "- One|", "- One\n- |");
    check("toggle", "- [ ] One [/]|", "- [X] One [0/0]|");
    check("toggle", "- [ ] One [/]\n  - [ ] T|wo", "- [X] One [1/1]\n  - [X] T|wo");
    check("down", "- O|ne\n- Two", "- Two\n- O|ne");
  }

  /** Under a list a last line of blanks gives what it gives with a newline after it. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "- One\n ",
        "- One\n\n\t",
        "- [X] One [/]\n  - [X] Two\n   ",
        "* Head [/]\n1) [ ] One\n2) [X] Two\n\n  ",
        "- One :: text\n  1. Two\n\n     3. Three\n ",
      })
  void aLastLineOfBlanks(String text) {
    for (int caret = 0; caret <= text.length(); caret++) {
      for (String command : List.of("insert", "insert box")) {
        ListInput without = ListEditing.input(text, caret, Preferences.DEFAULTS);
        ListInput with = ListEditing.input(text + "\n", caret, Preferences.DEFAULTS);
        ListResult result = COMMANDS.get(command).apply(without);
        ListResult expected = COMMANDS.get(command).apply(with);
        String name = command + " at " + caret;
        assertEquals(after(with, expected), after(without, result) + "\n", name);
        assertEquals(ListEditing.caret(with, expected), ListEditing.caret(without, result), name);
      }
    }
  }

  /** Where the endings are mixed, a line keeps its own and a new one has the plain one. */
  @Test
  void mixedEndings() {
    check("insert", "- One|\r\n- Two\n", "- One\n- |\r\n- Two\n");
    check("indent", "- One\r\n- T|wo\n  more\r\n", "- One\r\n  - T|wo\n    more\r\n");
    check("down", "- O|ne\r\n- Two\n- Three\r\n", "- Two\r\n- O|ne\n- Three\r\n");
    // A carriage return alone on a line is text for Org, which then reads another list.
    assertEquals(refused(Refusal.UNUSUAL_LIST), run("repair", "1. O|ne\n\r\n1. Two\n"));
  }

  @Test
  void theCaretBetweenTheCharactersOfALineEnding() {
    ListInput input = ListEditing.input("- One\r\n- Two\r\n", 6, Preferences.DEFAULTS);
    ListResult result = ListCommands.insertItem(input, false);
    assertEquals("- One\r\n- \r\n- Two\r\n", after(input, result));
  }

  @Test
  void aByteOrderMarkStays() {
    check("insert", "\uFEFF- One|\n", "\uFEFF- One\n- |\n");
  }

  /** Each command does what it does without the mark, on the first line too. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "- [ ] One [/]\n  - [X] Two\n-   Three [%]\n",
        "1. [ ] One\n1. Two",
        "a [/]\n- [ ] One\n - Two\n",
        "* Head [/] :tag:\n- [ ] One\n- [X] Two [/]\n ",
      })
  void aByteOrderMarkChangesNothing(String text) {
    for (int caret = 0; caret <= text.length(); caret++) {
      ListInput without = ListEditing.input(text, caret, Preferences.DEFAULTS);
      ListInput with = ListEditing.input("\uFEFF" + text, caret + 1, Preferences.DEFAULTS);
      for (var command : COMMANDS.entrySet()) {
        String name = command.getKey() + " at " + caret;
        ListResult expected = command.getValue().apply(without);
        ListResult result = command.getValue().apply(with);
        assertEquals("\uFEFF" + after(without, expected), after(with, result), name);
        assertEquals(
            ListEditing.caret(without, expected) + 1, ListEditing.caret(with, result), name);
        if (!(expected instanceof ListResult.Edits)) {
          assertEquals(expected, result, name);
        }
      }
    }
  }

  @Test
  void aCaretBeforeTheByteOrderMarkIsOnTheFirstLine() {
    check("toggle", "|\uFEFF- [ ] One\n", "\uFEFF|- [X] One\n");
    check("toggle", "|\uFEFF* Head [/]\n- [ ] One\n", "\uFEFF|* Head [1/1]\n- [X] One\n");
    assertEquals(NOTHING, run("toggle", "|\uFEFF"));
  }

  @Test
  void editsAreSmall() {
    ListResult result = run("indent", "- One\n- T|wo\n  body\n- Three\n");
    assertEquals(
        new ListResult.Edits(List.of(TextEdit.insert(6, "  "), TextEdit.insert(14, "  ")), 11),
        result);
    result = run("insert", "1. One|\n2. Two\n");
    assertEquals(
        List.of(TextEdit.insert(6, "\n2. "), new TextEdit(7, 8, "3")),
        ((ListResult.Edits) result).edits());
  }

  /** Two characters that share a unit, and two line endings, are replaced whole. */
  @Test
  void anEditSplitsNoCharacter() {
    WorkingText text = new WorkingText("a\uD83D\uDE00b", 0);
    text.delete(1, 3);
    text.insert(1, "\uD83D\uDE01");
    assertEquals(List.of(new TextEdit(1, 3, "\uD83D\uDE01")), text.edits());

    text = new WorkingText("a\uD83D\uDE00b", 0);
    text.delete(1, 3);
    text.insert(1, "\uD83E\uDE00");
    assertEquals(List.of(new TextEdit(1, 3, "\uD83E\uDE00")), text.edits());

    text = new WorkingText("a\r\nb\nc", 0);
    text.delete(1, 2);
    text.insert(1, "\n");
    assertEquals(List.of(new TextEdit(1, 3, "\n")), text.edits());
  }

  @Test
  void refusals() {
    assertEquals(refused(ByCommand.TIMER_LIST), run("insert", "- 0:00:10 :: One|\n"));
    assertEquals(refused(ByCommand.LOWER_CASE_BOX), run("repair", "- [x] O|ne\n"));
    assertEquals(refused(ByCommand.NO_ITEM_BELOW), run("down", "- O|ne\n"));
    assertEquals(
        refused(Refusal.UNUSUAL_LIST), run("repair", "\\begin{a}\n1. One\n1. T|wo\n\\end{a}\n"));
  }

  @Test
  void everyReasonHasItsKey() {
    assertEquals("editor.list.no-item-above", ByCommand.NO_ITEM_ABOVE.key());
    assertEquals(Refusal.UNUSUAL_LIST.key(), new ByOperation(Refusal.UNUSUAL_LIST).key());
    assertEquals(
        ByCommand.values().length,
        Arrays.stream(ByCommand.values()).map(ListRefusal::key).distinct().count());
  }

  /** The caret stays in its text when a box elsewhere is clicked. */
  @Test
  void aBoxAwayFromTheCaret() {
    ListInput input = input("- [ ] One [0%]\n  - [ ] Two\n- [ ] Three\n\nEn|d\n");
    ListResult result = ListCommands.toggleCheckboxAt(input, 20, Change.TOGGLE);
    assertEquals("- [X] One [100%]\n  - [X] Two\n- [ ] Three\n\nEnd\n", after(input, result));
    assertEquals(input.caret() + 2, ListEditing.caret(input, result));
    assertEquals(NOTHING, ListCommands.toggleCheckboxAt(input, input.caret(), Change.TOGGLE));
    assertThrows(
        IndexOutOfBoundsException.class,
        () -> ListCommands.toggleCheckboxAt(input, 100, Change.TOGGLE));
  }

  @Test
  void aListBeforeTheFirstHeadline() {
    check("toggle", "All [/]\n- [ ] O|ne\n* Other [/]\n", "All [1/1]\n- [X] O|ne\n* Other [/]\n");
  }

  @Test
  void theCaretIsInTheText() {
    assertThrows(
        IndexOutOfBoundsException.class,
        () ->
            input("- One|\n")
                .getClass()
                .cast(ListEditing.input("- One\n", 7, Preferences.DEFAULTS)));
    assertThrows(IllegalArgumentException.class, () -> new ListResult.Edits(List.of(), 0));
  }

  @Test
  void describesNoText() {
    ListInput input = input("- secret|\n");
    assertFalse(input.toString().contains("secret"));
    assertFalse(
        ListCommands.moveItemDown(input("- secret|\n- other\n")).toString().contains("secret"));
    assertTrue(input.toString().contains("9"));
  }

  /**
   * An item to the left of the first one starts a level, and one farther to the right is under it.
   */
  @Test
  void parentsWhereTheFirstItemIsNotTheLeftmost() {
    assertArrayEquals(
        new int[] {-1, 0, -1, 2, -1, -1}, ListReading.parents(new int[] {4, 6, 1, 3, 2, 1}));
  }
}
