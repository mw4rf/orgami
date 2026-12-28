package orgami.app.spike.editor.text;

import java.util.Optional;
import java.util.function.IntFunction;

/** Movement between the cells of an Org table. It needs lines and a caret, not an editor. */
public final class OrgTable {
  private OrgTable() {}

  public static boolean isRow(String line) {
    return line.stripLeading().startsWith("|");
  }

  /**
   * The start of the text of the next or the previous cell, over rules and from row to row. Empty
   * outside a table and at its two ends.
   */
  public static Optional<TextPoint> neighbour(
      IntFunction<String> lines, int lineCount, TextPoint caret, boolean forward) {
    int line = caret.line();
    if (!isRow(lines.apply(line))) {
      return Optional.empty();
    }
    String row = lines.apply(line);
    // The bar that opens the current cell; before the first bar, forward goes to the first cell.
    int bar = Math.max(row.lastIndexOf('|', caret.column() - 1), row.indexOf('|'));
    if (isRule(row)) {
      bar = forward ? row.length() : row.indexOf('|');
    } else if (forward && caret.column() <= row.indexOf('|')) {
      bar = -1;
    }
    bar = forward ? row.indexOf('|', bar + 1) : row.lastIndexOf('|', bar - 1);
    while (bar < 0 || !opensCell(row, bar)) {
      line += forward ? 1 : -1;
      if (line < 0 || line >= lineCount || !isRow(lines.apply(line))) {
        return Optional.empty();
      }
      row = lines.apply(line);
      bar = forward ? row.indexOf('|') : row.lastIndexOf('|', row.lastIndexOf('|') - 1);
      if (isRule(row)) {
        bar = -1;
      }
    }
    int text = bar + 1;
    return Optional.of(new TextPoint(line, row.startsWith(" ", text) ? text + 1 : text));
  }

  private static boolean isRule(String row) {
    return row.stripLeading().startsWith("|-");
  }

  private static boolean opensCell(String row, int bar) {
    return row.indexOf('|', bar + 1) >= 0;
  }
}
