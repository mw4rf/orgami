package orgami.engine.editing.tables;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import orgami.engine.editing.tables.TableResult.Edits;
import orgami.engine.editing.tables.TableResult.NothingToDo;
import orgami.engine.editing.tables.TableResult.Refused;

/** The commands write what Emacs wrote, and leave the caret where Emacs left it. */
class TableCasesTest {
  private static final List<TableCase> CASES = TableCase.all();

  /** Emacs refuses with a message, and so does orgami. */
  private static final Map<String, TableRefusal> REFUSED_BY_BOTH =
      Map.of(
          "delete-column-before-first-bar", TableRefusal.NOT_IN_A_CELL,
          "insert-column-on-last-rule", TableRefusal.NO_ROW_BELOW,
          "move-column-left-first", TableRefusal.AT_THE_EDGE,
          "move-column-right-after-last-bar", TableRefusal.NOT_IN_A_CELL,
          "move-column-right-last", TableRefusal.AT_THE_EDGE,
          "move-row-down-end-of-file", TableRefusal.AT_THE_EDGE,
          "move-row-down-last", TableRefusal.AT_THE_EDGE,
          "move-row-up-first", TableRefusal.AT_THE_EDGE);

  /** Emacs writes, and orgami does not. */
  private static final Map<String, TableRefusal> REFUSED =
      Map.ofEntries(
          Map.entry("align-link-across", TableRefusal.UNKNOWN_WIDTH),
          Map.entry("align-link-lines", TableRefusal.UNKNOWN_WIDTH),
          Map.entry("align-marks-first", TableRefusal.UNKNOWN_WIDTH),
          Map.entry("align-marks-script", TableRefusal.UNKNOWN_WIDTH),
          Map.entry("align-unassigned", TableRefusal.UNKNOWN_WIDTH),
          // The text of the line would be lost.
          Map.entry("align-rule-text", TableRefusal.TEXT_IN_RULE),
          // Emacs deletes another column than the one of the caret.
          Map.entry("delete-column-unclosed-end", TableRefusal.NOT_IN_A_CELL),
          Map.entry("insert-row-formulas", TableRefusal.TABLE_WITH_FORMULAS),
          Map.entry("delete-row-formulas", TableRefusal.TABLE_WITH_FORMULAS),
          Map.entry("delete-row-formulas-reference", TableRefusal.TABLE_WITH_FORMULAS),
          Map.entry("move-row-up-formulas", TableRefusal.TABLE_WITH_FORMULAS),
          Map.entry("move-row-down-formulas", TableRefusal.TABLE_WITH_FORMULAS),
          // The formulas would point at other rows.
          Map.entry("next-row-formulas-before-rule", TableRefusal.TABLE_WITH_FORMULAS),
          Map.entry("next-row-formulas-on-rule", TableRefusal.TABLE_WITH_FORMULAS),
          Map.entry("rule-and-move-formulas-last", TableRefusal.TABLE_WITH_FORMULAS),
          Map.entry("insert-column-formulas", TableRefusal.TABLE_WITH_FORMULAS),
          Map.entry("delete-column-formulas", TableRefusal.TABLE_WITH_FORMULAS),
          Map.entry("move-column-left-formulas", TableRefusal.TABLE_WITH_FORMULAS),
          Map.entry("move-column-right-formulas", TableRefusal.TABLE_WITH_FORMULAS));

  /** Emacs writes, and orgami writes something else. */
  private static final Map<String, String> OTHERWISE =
      Map.ofEntries(
          // The carriage return is a part of the line ending, not a cell.
          Map.entry("align-mixed-endings", "| a | bc |\r\n| <!>d | e  |\n"),
          // A formula is not computed (DEC-034).
          Map.entry("next-formula-cell", "| 1 | =$1*2 |\n| <!>  |       |\n"),
          Map.entry("next-marked-row", "| # | 1 | <!>  |\n#+TBLFM: $3=$2*2\n"),
          // The rule is a line of its own.
          Map.entry("insert-rule-no-final-newline", "| a<!> | b |\n|---+---|\n"),
          Map.entry("rule-and-move-no-final-newline", "| a | b |\n|---+---|\n| <!>  |   |\n"),
          // The change of a column is made in every row.
          Map.entry("insert-column-unclosed", "| a | b | <!>  | c |\n| d | e |   |   |\n"),
          Map.entry("delete-column-empty-cell", "| a | <!>c |\n| d | f |\n"),
          Map.entry("delete-column-unclosed-row", "| a | <!>c |\n| d |   |\n"),
          Map.entry("move-column-left-unclosed-row", "| <!>b | a |\n| e | d |\n"),
          Map.entry("move-column-right-empty-cell", "| b | <!>a | c |\n|   | d | f |\n"),
          Map.entry("move-column-right-short-row", "| b | <!>a | c |\n|   | d |   |\n"));

  /** The key does what it does out of a table. */
  private static final Set<String> NOTHING =
      Set.of("next-row-return-after-last-bar", "next-row-return-before-first-bar", "next-table-el");

  @TestFactory
  Stream<DynamicTest> asEmacs() {
    return replays(CASES.stream(), UnaryOperator.identity());
  }

  /** The same, with the other line ending; the edits must not mix them. */
  @TestFactory
  Stream<DynamicTest> asEmacsWithCarriageReturns() {
    return replays(
        CASES.stream().filter(one -> one.before().contains("\n") && !one.before().contains("\r")),
        text -> text.replace("\n", "\r\n"));
  }

  private static Stream<DynamicTest> replays(
      Stream<TableCase> cases, UnaryOperator<String> variant) {
    return cases.map(one -> DynamicTest.dynamicTest(one.name(), () -> replays(one, variant)));
  }

  private static void replays(TableCase one, UnaryOperator<String> variant) {
    Buffer before = Buffer.of(variant.apply(one.before()));
    TableResult result = before.run(one.command());
    TableRefusal refusal = REFUSED_BY_BOTH.getOrDefault(one.name(), REFUSED.get(one.name()));
    if (refusal != null) {
      assertEquals(refusal, assertInstanceOf(Refused.class, result).reason());
    } else if (NOTHING.contains(one.name())) {
      assertInstanceOf(NothingToDo.class, result);
    } else {
      Edits edits = assertInstanceOf(Edits.class, result);
      String expected = OTHERWISE.getOrDefault(one.name(), one.after());
      assertEquals(variant.apply(saved(expected)), saved(before.after(edits).marked(), variant));
    }
  }

  /** Emacs adds the missing newline at the end of a file that it saves. */
  private static String saved(String text) {
    return saved(text, UnaryOperator.identity());
  }

  private static String saved(String text, UnaryOperator<String> variant) {
    return text.endsWith("\n") ? text : text + variant.apply("\n");
  }

  @Test
  void differencesAreCasesAndAreNeeded() {
    Map<String, TableCase> cases =
        CASES.stream().collect(Collectors.toMap(TableCase::name, one -> one));
    Set<String> named = new HashSet<>(REFUSED_BY_BOTH.keySet());
    named.addAll(REFUSED.keySet());
    named.addAll(OTHERWISE.keySet());
    named.addAll(NOTHING);
    assertTrue(cases.keySet().containsAll(named));
    REFUSED_BY_BOTH
        .keySet()
        .forEach(name -> {
          assertTrue(cases.get(name).fails(), name);
          assertEquals(
              Buffer.of(cases.get(name).before()).text(),
              Buffer.of(cases.get(name).after()).text(),
              name);
        });
    REFUSED
        .keySet()
        .forEach(
            name -> assertFalse(cases.get(name).before().equals(cases.get(name).after()), name));
    OTHERWISE.forEach(
        (name, text) -> assertFalse(saved(cases.get(name).after()).equals(text), name));
  }

  @Test
  void everyCommandHasCases() {
    assertEquals(
        Set.of(TableCommand.values()),
        CASES.stream().map(TableCase::command).collect(Collectors.toSet()));
  }
}
