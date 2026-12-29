package orgami.engine.editing.tables;

import java.util.Objects;
import java.util.Optional;
import orgami.engine.settings.Settings;
import orgami.orgcore.text.SourceText;

/**
 * A command on the table of the caret: a pure function of the text of the editor. It applies on the
 * lines that start with a bar; on others, in a table of table.el too, there is {@link
 * TableResult.NothingToDo}.
 *
 * <p>Only lines of the table change. The {@code #+TBLFM:} line below it stays as it is, and a
 * formula in a cell is a text like another (DEC-034). A command that changes the rows or the
 * columns is refused when there is such a line, as Emacs would rewrite its references; not when it
 * concerns a rule only, or adds a last row with a key, for which Emacs leaves them.
 */
public enum TableCommand {
  /** {@code org-table-align}. The caret goes to the start of its cell. */
  ALIGN,
  /** {@code org-table-next-field}: the cell to the right, in a new row after the last one. */
  NEXT_CELL,
  /** {@code org-table-previous-field}. In the first cell the table is aligned, no more. */
  PREVIOUS_CELL,
  /**
   * {@code org-table-next-row}: the cell below, in a new row before a rule or the end. As for the
   * Enter key of Org, there is nothing to do before the first bar or at the end of a line.
   */
  NEXT_ROW,
  /** {@code org-table-insert-row}, above the caret. */
  INSERT_ROW,
  /** {@code org-table-kill-row}: a row or a rule. */
  DELETE_ROW,
  /** {@code org-table-move-row-up}. */
  MOVE_ROW_UP,
  /** {@code org-table-move-row-down}. */
  MOVE_ROW_DOWN,
  /** {@code org-table-insert-hline}, below the caret. */
  INSERT_RULE,
  /** {@code org-table-hline-and-move}: a rule below, and the first cell after it. */
  INSERT_RULE_AND_MOVE,
  /** {@code org-table-insert-column}, to the left of the column of the caret. */
  INSERT_COLUMN,
  /** {@code org-table-delete-column}. */
  DELETE_COLUMN,
  /** {@code org-table-move-column-left}. */
  MOVE_COLUMN_LEFT,
  /** {@code org-table-move-column-right}. */
  MOVE_COLUMN_RIGHT;

  /**
   * Returns what the command does.
   *
   * @param text what the editor holds, with any line endings
   * @param caret an offset from 0 to the length of the text
   * @param settings those of the file, with which the text is read
   */
  public TableResult run(String text, int caret, Settings settings) {
    Objects.checkIndex(caret, text.length() + 1);
    SourceText source = SourceText.of(text);
    Optional<EditedTable> found;
    try {
      found = EditedTable.at(source, caret, settings.syntax());
    } catch (TableRefusedException e) {
      return new TableResult.Refused(e.reason(), caret);
    }
    return found.map(this::run).orElseGet(TableResult.NothingToDo::new);
  }

  private TableResult run(EditedTable table) {
    try {
      TableEditor editor = new TableEditor(table);
      if (this == NEXT_ROW && !editor.isInRow()) {
        return new TableResult.NothingToDo();
      }
      if (table.hasFormulas() && changesReferences(table)) {
        throw table.refused(TableRefusal.TABLE_WITH_FORMULAS);
      }
      int rows = table.size();
      int line = table.line();
      run(editor);
      if (table.hasFormulas() && hasShiftedRows(table, table.size() - rows)) {
        throw new TableRefusedException(TableRefusal.TABLE_WITH_FORMULAS, line);
      }
      return table.result();
    } catch (TableRefusedException e) {
      return new TableResult.Refused(e.reason(), table.origin(e.line()));
    }
  }

  /** Returns whether Emacs looks for references to change in the formulas. */
  private boolean changesReferences(EditedTable table) {
    int line = table.line();
    return switch (this) {
      case ALIGN, NEXT_CELL, PREVIOUS_CELL, NEXT_ROW, INSERT_RULE, INSERT_RULE_AND_MOVE -> false;
      case INSERT_ROW, INSERT_COLUMN, DELETE_COLUMN, MOVE_COLUMN_LEFT, MOVE_COLUMN_RIGHT -> true;
      case DELETE_ROW -> !table.isRule();
      case MOVE_ROW_UP -> !table.isRule() && line > 0 && !table.isRule(line - 1);
      case MOVE_ROW_DOWN -> !table.isRule() && line + 1 < table.size() && !table.isRule(line + 1);
    };
  }

  /**
   * Returns whether the Enter key added a row above others, whose references Emacs then changes; a
   * new last row changes none. A rule followed by a new row is refused wherever it is.
   */
  private boolean hasShiftedRows(EditedTable table, int added) {
    return switch (this) {
      case NEXT_ROW -> added > 0 && table.hasRowBelow();
      case INSERT_RULE_AND_MOVE -> added > 1;
      default -> false;
    };
  }

  private void run(TableEditor editor) throws TableRefusedException {
    switch (this) {
      case ALIGN -> editor.align();
      case NEXT_CELL -> editor.nextCell();
      case PREVIOUS_CELL -> editor.previousCell();
      case NEXT_ROW -> editor.nextRow();
      case INSERT_ROW -> editor.insertRow(false);
      case DELETE_ROW -> editor.deleteRow();
      case MOVE_ROW_UP -> editor.moveRow(-1);
      case MOVE_ROW_DOWN -> editor.moveRow(1);
      case INSERT_RULE -> editor.insertRule();
      case INSERT_RULE_AND_MOVE -> editor.insertRuleAndMove();
      case INSERT_COLUMN -> editor.insertColumn();
      case DELETE_COLUMN -> editor.deleteColumn();
      case MOVE_COLUMN_LEFT -> editor.moveColumn(-1);
      case MOVE_COLUMN_RIGHT -> editor.moveColumn(1);
    }
  }
}
