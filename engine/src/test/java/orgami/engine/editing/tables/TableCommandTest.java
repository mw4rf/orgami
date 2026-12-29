package orgami.engine.editing.tables;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.editing.tables.TableResult.Edits;
import orgami.engine.editing.tables.TableResult.NothingToDo;
import orgami.engine.editing.tables.TableResult.Refused;
import orgami.orgcore.edit.TextEdit;

/** What the cases of the oracle do not say: where the commands apply, and the form of the edits. */
class TableCommandTest {
  private static final String FORMULA = "#+TBLFM: @2$2=@1$2*2 :: $3=vsum($1..$2)";

  private static List<TextEdit> edits(TableCommand command, String marked) {
    return assertInstanceOf(Edits.class, Buffer.of(marked).run(command)).edits();
  }

  private static Refused refused(TableCommand command, String marked) {
    return assertInstanceOf(Refused.class, Buffer.of(marked).run(command));
  }

  @ParameterizedTest
  @EnumSource
  void nothingToDoOutsideOfATable(TableCommand command) {
    for (String text :
        List.of(
            "<!>",
            "te<!>xt\n",
            "- | a<!> | b |\n",
            "| a | b |\n<!>",
            "| a | b |\n<!>text\n",
            "| a | b |\n#+TBLFM: $1<!>=2\n",
            "#+begin_src org\n| a<!> | b |\n#+end_src\n",
            "#+begin_example\n| a<!> | b |\n#+end_example\n",
            "# | a<!> | b |\n",
            ": | a<!> | b |\n",
            "* | a<!> | b |\n",
            "+---+---+\n| a<!> | b |\n+---+---+\n",
            "text\n  +---+\r\n  | a<!> |\n")) {
      assertInstanceOf(NothingToDo.class, Buffer.of(text).run(command), text);
    }
  }

  @Test
  void caretOutsideOfTheTextIsAnError() {
    assertThrows(
        IndexOutOfBoundsException.class, () -> new Buffer("| a |", 6).run(TableCommand.ALIGN));
  }

  /** An item with a plus is no line of table.el. */
  @Test
  void tableBelowAnItemIsOne() {
    assertEquals("+ item\n| <!>a |\n", Buffer.after(TableCommand.ALIGN, "+ item\n|a<!>|\n"));
  }

  /** The item ends before the second row, which Emacs takes all the same. */
  @Test
  void tableThatEmacsReadsLongerIsRefused() {
    assertEquals(
        TableRefusal.READ_DIFFERENTLY,
        refused(TableCommand.ALIGN, "- item\n  | a<!> |\n| b |\n").reason());
    assertEquals(
        TableRefusal.READ_DIFFERENTLY,
        refused(TableCommand.ALIGN, "- item\n  | a |\n| b<!> |\n").reason());
  }

  @Test
  void editsAreTheSmallestOfEachLine() {
    assertEquals(List.of(), edits(TableCommand.ALIGN, "| a<!> | b |\n| c | d |\n"));
    assertEquals(
        List.of(TextEdit.insert(16, " ")), edits(TableCommand.ALIGN, "| a | bc |\n| d<!> |e  |\n"));
    // The two emoji start with the same half, which is not left alone.
    assertEquals(
        List.of(new TextEdit(2, 4, "\uD83D\uDE01"), new TextEdit(9, 11, "\uD83D\uDE00")),
        edits(TableCommand.MOVE_ROW_DOWN, "| \uD83D\uDE00<!> |\n| \uD83D\uDE01 |\n"));
  }

  /** Two characters that end with the same half. */
  @Test
  void noEditSplitsACharacter() {
    assertEquals(
        List.of(new TextEdit(2, 4, "\uD83C\uDE00"), new TextEdit(9, 11, "\uD83D\uDE00")),
        edits(TableCommand.MOVE_ROW_DOWN, "| \uD83D\uDE00<!> |\n| \uD83C\uDE00 |\n"));
  }

  @Test
  void aNewRowIsAnInsertion() {
    assertEquals(
        List.of(TextEdit.insert(10, "|   |   |\n")),
        edits(TableCommand.INSERT_ROW, "| a | b |\n| c | d<!> |\ntext\n"));
    assertEquals(
        List.of(TextEdit.insert(9, "\n|   |   |")), edits(TableCommand.NEXT_CELL, "| a | b<!> |"));
    assertEquals(
        List.of(TextEdit.insert(9, "\n|---+---|\n|   |   |")),
        edits(TableCommand.INSERT_RULE_AND_MOVE, "| a | b<!> |"));
  }

  @Test
  void aDeletedRowIsADeletion() {
    assertEquals(
        List.of(new TextEdit(10, 20, "")),
        edits(TableCommand.DELETE_ROW, "| a | b |\n| c | d<!> |\n| e | f |\n"));
  }

  /** Each line keeps its ending where it stands; a new line gets a newline alone. */
  @Test
  void bothLineEndingsStay() {
    assertEquals(
        "| c | <!>d |\r\n| a | b |\nx\r\n",
        Buffer.after(TableCommand.MOVE_ROW_UP, "| a | b |\r\n| c | <!>d |\nx\r\n"));
    assertEquals("| a |\r\n| <!>  |\nx\n", Buffer.after(TableCommand.NEXT_CELL, "| a<!> |\r\nx\n"));
  }

  /** The caret between a carriage return and its newline is at the end of the line. */
  @Test
  void caretInALineEnding() {
    assertEquals("| a |<!>\r\n", Buffer.after(TableCommand.ALIGN, "|a|\r<!>\n"));
  }

  @ParameterizedTest
  @EnumSource
  void formulasAreNeverChanged(TableCommand command) {
    for (String indentation : List.of("", "  ", "\t")) {
      String formulas =
          indentation + FORMULA + "\n" + indentation + FORMULA.toLowerCase(Locale.ROOT) + "\n";
      Buffer before = Buffer.of("|1|2|x|\n|3|<!>4|y|\n|-\n|5|6|z|\n" + formulas);
      if (before.run(command) instanceof Edits edits) {
        assertTrue(before.after(edits).text().endsWith("|\n" + formulas));
      } else {
        assertEquals(new Refused(TableRefusal.TABLE_WITH_FORMULAS, 8), before.run(command));
      }
    }
  }

  /** Emacs changes the references of a line without a space after the colon too. */
  @ParameterizedTest
  @ValueSource(strings = {"#+TBLFM:$2=1", "  #+tblfm: $2=1", "#+TBLFM:"})
  void everyFormulaLineCounts(String formula) {
    assertEquals(
        TableRefusal.TABLE_WITH_FORMULAS,
        refused(TableCommand.INSERT_COLUMN, "| a<!> | b |\n" + formula + "\n").reason());
  }

  @Test
  void formulasOfAnotherTableDoNotCount() {
    assertEquals(
        "| <!>  |\n| a |\n\n#+TBLFM: $1=1\n",
        Buffer.after(TableCommand.INSERT_ROW, "| a<!> |\n\n#+TBLFM: $1=1\n"));
  }

  @Test
  void refusalSaysWhichLine() {
    assertEquals(
        new Refused(TableRefusal.TEXT_IN_RULE, 8),
        refused(TableCommand.NEXT_CELL, "x\n| a<!> |\n|-5 | 3 |\n"));
    assertEquals(
        new Refused(TableRefusal.UNKNOWN_WIDTH, 6),
        refused(TableCommand.ALIGN, "| a<!> |\n| \uD83D |\n"));
  }

  /** A long target, or a long run of joined emoji, needs no deep recursion. */
  @Test
  void longCells() {
    String link = "[[" + "a\\]".repeat(50_000) + "][b]]";
    String emoji = "\uD83D\uDC68" + "\u200D\uD83D\uDC68".repeat(50_000);
    assertFalse(edits(TableCommand.ALIGN, "|" + link + "|<!>\n|" + emoji + "|\n").isEmpty());
  }

  @Test
  void descriptionsHoldNoText() {
    assertFalse(Buffer.of("|secret<!>|").run(TableCommand.ALIGN).toString().contains("secret"));
  }
}
