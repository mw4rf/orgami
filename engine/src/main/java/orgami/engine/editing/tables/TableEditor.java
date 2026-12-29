package orgami.engine.editing.tables;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.TableRow;

/**
 * The commands of {@code org-table.el} on one table. Each method is named after what it does for
 * the user, says which function of Org it equals, and follows the steps of that function, since the
 * place of the point depends on them.
 */
final class TableEditor {
  /** {@code org-table-number-regexp}; Emacs compares letters in any case. */
  private static final Pattern NUMBER =
      Pattern.compile(
          "[<>]?[-+^.0-9]*[0-9][-+^.0-9eEdDx()%:]*|[<>]?[-+]?0[xX][0-9a-fA-F.]+"
              + "|[<>]?[-+]?[0-9]+#[0-9a-zA-Z.]+|nan|[-+u]?inf",
          Pattern.CASE_INSENSITIVE);

  /** A cell that says how its column is aligned. A width alone, {@code <10>}, does not. */
  private static final Pattern COOKIE =
      Pattern.compile("<([lrc])[0-9]*>", Pattern.CASE_INSENSITIVE);

  private static final Pattern CLOSED = Pattern.compile("\\|[ \\t]*\\z");
  private static final Pattern BLANK_END = Pattern.compile("[ \\t]*\\z");
  private static final Pattern NO_CELL_AFTER = Pattern.compile("\\|(?:-|[ \\t]*\\z)");

  /** A line of these signs holds no text. */
  private static final Pattern RULE = Pattern.compile("[ \\t]*\\|-[-+| \\t]*");

  /** The first cell of a row that takes part in formulas, which a new row takes over. */
  private static final Pattern MARKED_ROW = Pattern.compile("^[ \\t]*\\| *[#*$] *\\|");

  private static final Pattern BLANK_CELL = Pattern.compile("\\|( +)\\|");
  private static final Pattern CELL = Pattern.compile("\\|[^|]+\\|");
  private static final Pattern TWO_CELLS = Pattern.compile("\\|([^|]+)\\|([^|]+)\\|");
  private static final Pattern LAST_CELL = Pattern.compile("[^|]*\\|[^|]*\\z");

  private final EditedTable table;

  /** Whether something changed since the table was aligned ({@code org-table-may-need-update}). */
  private boolean stale = true;

  TableEditor(EditedTable table) {
    this.table = table;
  }

  /** {@code org-table-align}. */
  void align() throws TableRefusedException {
    int column = currentColumn();
    List<TableRow> rows = table.rows();
    SourceText source = table.joined();
    checkLinks(source);
    List<List<String>> cells = new ArrayList<>();
    List<List<Integer>> widths = new ArrayList<>();
    int columns = 0;
    boolean onlyRules = true;
    for (int i = 0; i < rows.size(); i++) {
      if (rows.get(i).isRule()) {
        if (!RULE.matcher(table.text(i)).matches()) {
          throw new TableRefusedException(TableRefusal.TEXT_IN_RULE, i);
        }
        cells.add(null);
        widths.add(null);
        continue;
      }
      onlyRules = false;
      ShownText shown = shown(i);
      List<Span> spans = rows.get(i).cells();
      int start = rows.get(i).span().start();
      cells.add(spans.stream().map(source::text).toList());
      widths.add(
          spans.stream()
              .map(span -> shown.cellWidth(span.start() - start, span.end() - start))
              .toList());
      columns = Math.max(columns, spans.size());
    }
    if (onlyRules) {
      columns = 1 + (int) table.text(0).chars().filter(c -> c == '+').count();
    }
    List<Column> layout = new ArrayList<>();
    for (int i = 0; i < columns; i++) {
      layout.add(Column.of(cells, widths, i));
    }
    String margin = table.text(0).substring(0, table.text(0).indexOf('|') + 1);
    for (int i = 0; i < rows.size(); i++) {
      table.replace(i, margin + written(cells.get(i), widths.get(i), layout) + "|");
    }
    stale = false;
    table.moveTo(columnStart(table.text(), column));
  }

  /** Two cells of the text of a rule are joined by a cross, those of a row by a bar. */
  private static String written(List<String> cells, List<Integer> widths, List<Column> layout) {
    if (cells == null) {
      return layout.stream()
          .map(column -> "-".repeat(column.width() + 2))
          .collect(Collectors.joining("+"));
    }
    List<String> parts = new ArrayList<>();
    for (int i = 0; i < layout.size(); i++) {
      boolean there = i < cells.size();
      parts.add(layout.get(i).pad(there ? cells.get(i) : "", there ? widths.get(i) : 0));
    }
    return String.join("|", parts);
  }

  private enum Side {
    LEFT,
    CENTER,
    RIGHT
  }

  /** How the cells of a column are written. */
  private record Column(int width, Side side) {
    static Column of(List<List<String>> cells, List<List<Integer>> widths, int column) {
      int width = 1;
      int numbers = 0;
      int filled = 0;
      Side fixed = null;
      for (int row = 0; row < cells.size(); row++) {
        if (cells.get(row) == null || column >= cells.get(row).size()) {
          continue;
        }
        String cell = cells.get(row).get(column);
        width = Math.max(width, widths.get(row).get(column));
        if (fixed != null || cell.isEmpty()) {
          continue;
        }
        Matcher cookie = COOKIE.matcher(cell);
        if (cookie.matches()) {
          fixed =
              switch (cookie.group(1)) {
                case "r" -> Side.RIGHT;
                case "c" -> Side.CENTER;
                // Org finds a capital letter too, and then does not know it.
                default -> Side.LEFT;
              };
        } else {
          filled++;
          numbers += NUMBER.matcher(cell).matches() ? 1 : 0;
        }
      }
      Side side = fixed != null ? fixed : 2 * numbers >= filled ? Side.RIGHT : Side.LEFT;
      return new Column(width, side);
    }

    String pad(String cell, int cellWidth) {
      int spaces = width - cellWidth;
      int before =
          switch (side) {
            case LEFT -> 0;
            case CENTER -> spaces / 2;
            case RIGHT -> spaces;
          };
      return " " + " ".repeat(before) + cell + " ".repeat(spaces - before) + " ";
    }
  }

  /** A link that goes on in another line keeps Emacs from seeing those inside it. */
  private static void checkLinks(SourceText source) throws TableRefusedException {
    Matcher link = ShownText.LINK.matcher(source.text());
    while (link.find()) {
      if (link.group().indexOf('\n') >= 0) {
        throw new TableRefusedException(
            TableRefusal.UNKNOWN_WIDTH, source.positionAt(link.start()).line());
      }
    }
  }

  private ShownText shown(int line) throws TableRefusedException {
    ShownText shown = new ShownText(table.text(line));
    if (!shown.isKnown()) {
      throw new TableRefusedException(TableRefusal.UNKNOWN_WIDTH, line);
    }
    return shown;
  }

  /** {@code org-table-next-field}. */
  void nextCell() throws TableRefusedException {
    lookForFormula();
    alignIfStale();
    if (table.isRule()) {
      table.moveTo(table.text().length());
    }
    if (!passBar() || BLANK_END.matcher(rest()).lookingAt() && !passBar()) {
      insertRow(true);
      return;
    }
    if (table.isBefore('-')) {
      int row = table.line() + 1;
      while (row < table.size() && table.isRule(row)) {
        row++;
      }
      if (row == table.size()) {
        table.moveTo(table.line() - 1, 0);
        insertRow(true);
        return;
      }
      table.moveTo(row, table.text(row).indexOf('|') + 1);
    }
    passSpace();
  }

  /**
   * Leaves the point where {@code org-table-get-field} does. Emacs asks it for a formula to
   * compute; orgami computes none, but the way to the next cell starts there. On a rule this is the
   * first column, and from a cell without a space it is the next cell.
   */
  private void lookForFormula() {
    int start = table.at() == 0 ? 0 : table.text().lastIndexOf('|', table.at() - 1) + 1;
    table.moveTo(start);
    if (start > 0 && !BLANK_END.matcher(rest()).lookingAt()) {
      table.moveTo(start + 1);
    }
  }

  /**
   * {@code org-table-previous-field}. In the first cell Emacs says that there is none before, after
   * it aligned the table; the point then stays.
   */
  void previousCell() throws TableRefusedException {
    alignIfStale();
    if (table.isRule()) {
      table.moveTo(table.text().length());
    }
    int line = table.line();
    int at = table.at();
    boolean found = backToBar() && backToBar();
    while (found && NO_CELL_AFTER.matcher(rest()).lookingAt()) {
      found = backToBar();
    }
    if (found) {
      table.moveTo(table.at() + 1);
      passSpace();
    } else {
      table.moveTo(line, at);
    }
  }

  /** {@code org-table-next-row}. */
  void nextRow() throws TableRefusedException {
    lookForFormula();
    alignIfStale();
    int column = currentColumn();
    if (table.line() + 1 == table.size() || table.isRule(table.line() + 1)) {
      insertRow(true);
    } else {
      table.moveTo(table.line() + 1, 0);
    }
    int at = columnStart(table.text(), column);
    table.moveTo(at == 0 ? 0 : table.text().lastIndexOf('|', at - 1) + 1);
    passSpace();
  }

  /** {@code org-table-insert-row}, above the line of the point or below it. */
  void insertRow(boolean below) throws TableRefusedException {
    if (!CLOSED.matcher(table.text()).find()) {
      align();
    }
    String line = table.text();
    String row = blank(table.line());
    Matcher mark = MARKED_ROW.matcher(line);
    if (mark.find()) {
      row = mark.group() + row.substring(mark.end());
    }
    int index = table.line() + (below ? 1 : 0);
    table.insert(index, row);
    table.moveTo(index, row.indexOf('|') + 1);
    passSpace();
    alignIfStale();
  }

  /** {@code org-table-kill-row}. */
  void deleteRow() {
    table.removeLine(new ShownText(table.text()).column(table.at()));
  }

  /** {@code org-table-move-row}: the two lines are not aligned. */
  void moveRow(int by) throws TableRefusedException {
    int line = table.line();
    int other = line + by;
    if (other < 0 || other == table.size()) {
      throw table.refused(TableRefusal.AT_THE_EDGE);
    }
    ShownText moved = new ShownText(table.text());
    int at = moved.offset(moved.column(table.at()));
    String text = table.text();
    table.replace(line, table.text(other));
    table.replace(other, text);
    table.moveTo(other, at);
  }

  /** {@code org-table-insert-hline}, below the line of the point. */
  void insertRule() throws TableRefusedException {
    if (!CLOSED.matcher(table.text()).find()) {
      align();
    }
    String rule = blank(table.line());
    ShownText shown = new ShownText(table.text());
    int at = shown.offset(shown.column(table.at()));
    // Cells that hold a tab, or nothing at all, stay as they are, as in Emacs.
    Matcher blank = BLANK_CELL.matcher(rule);
    StringBuilder dashes = new StringBuilder(rule);
    for (int from = 0; blank.find(from); from = blank.end() - 1) {
      dashes.replace(
          blank.start(), blank.end() - 1, "+" + "-".repeat(blank.end(1) - blank.start(1)));
    }
    int cross = dashes.indexOf("+");
    if (cross >= 0) {
      dashes.setCharAt(cross, '|');
    }
    table.insert(table.line() + 1, dashes.toString());
    table.moveTo(at);
  }

  /** {@code org-table-hline-and-move}. */
  void insertRuleAndMove() throws TableRefusedException {
    lookForFormula();
    insertRule();
    int rule = table.line() + 1;
    if (rule + 1 < table.size() && table.isRule(rule + 1)) {
      table.insert(rule + 1, "|");
      table.moveTo(rule + 1, 1);
      align();
    } else {
      table.moveTo(rule, table.text(rule).length());
      nextCell();
    }
  }

  /** {@code org-table-insert-column}: the new column takes the place of the one of the point. */
  void insertColumn() throws TableRefusedException {
    if (!CLOSED.matcher(table.text()).find()) {
      align();
    }
    findRow();
    makeRegular();
    int column = Math.max(1, currentColumn());
    for (int i = 0; i < table.size(); i++) {
      if (!table.isRule(i)) {
        int bar = barOf(table.text(i), column);
        table.replace(i, new StringBuilder(table.text(i)).insert(bar, '|').toString());
      }
    }
    table.moveTo(columnStart(table.text(), column));
    align();
  }

  /** {@code org-table-delete-column}. */
  void deleteColumn() throws TableRefusedException {
    findRow();
    if (BLANK_END.matcher(rest()).lookingAt() && CLOSED.matcher(table.text()).find()) {
      table.moveTo(table.text().lastIndexOf('|', Math.max(0, table.at() - 1)));
    }
    checkInCell();
    makeRegular();
    int column = currentColumn();
    for (int i = 0; i < table.size(); i++) {
      if (!table.isRule(i)) {
        String row = table.text(i);
        Matcher cell = CELL.matcher(row).region(barOf(row, column), row.length());
        if (cell.lookingAt()) {
          table.replace(i, row.substring(0, cell.start()) + row.substring(cell.end() - 1));
        }
      }
    }
    table.moveTo(columnStart(table.text(), column));
    align();
  }

  /** {@code org-table-move-column}. */
  void moveColumn(int by) throws TableRefusedException {
    findRow();
    checkInCell();
    makeRegular();
    int column = currentColumn();
    if (by < 0 ? column == 1 : LAST_CELL.matcher(rest()).lookingAt()) {
      throw table.refused(TableRefusal.AT_THE_EDGE);
    }
    int first = by < 0 ? column - 1 : column;
    for (int i = 0; i < table.size(); i++) {
      if (!table.isRule(i)) {
        String row = table.text(i);
        Matcher two = TWO_CELLS.matcher(row).region(barOf(row, first), row.length());
        if (two.lookingAt()) {
          table.replace(
              i,
              row.substring(0, two.start(1))
                  + two.group(2)
                  + "|"
                  + two.group(1)
                  + row.substring(two.end(2)));
        }
      }
    }
    table.moveTo(columnStart(table.text(), column + by));
    align();
  }

  /**
   * Aligns the table if a row has no bar at its end, fewer cells than another, or a cell without
   * even a space. Emacs does not, and then leaves such a row out of the change of the columns, so
   * that its cells end up in other columns than those of the other rows.
   */
  private void makeRegular() throws TableRefusedException {
    int cells = -1;
    boolean regular = true;
    for (int i = 0; i < table.size(); i++) {
      if (!table.isRule(i)) {
        String row = table.text(i);
        int bars = Math.toIntExact(row.chars().filter(c -> c == '|').count());
        regular &=
            CLOSED.matcher(row).find() && !row.contains("||") && (cells < 0 || cells == bars);
        cells = bars;
      }
    }
    if (!regular) {
      align();
    }
  }

  private void alignIfStale() throws TableRefusedException {
    if (stale) {
      align();
    }
  }

  /** {@code org-table-find-dataline}: a rule has no columns, the next row has. */
  private void findRow() throws TableRefusedException {
    if (!table.isRule()) {
      return;
    }
    int column = new ShownText(table.text()).column(table.at());
    int row = table.line();
    while (row < table.size() && table.isRule(row)) {
      row++;
    }
    if (row == table.size()) {
      throw table.refused(TableRefusal.NO_ROW_BELOW);
    }
    table.moveTo(row, new ShownText(table.text(row)).offset(column));
  }

  /** {@code org-table-check-inside-data-field}. */
  private void checkInCell() throws TableRefusedException {
    if (!isInRow()) {
      throw table.refused(TableRefusal.NOT_IN_A_CELL);
    }
  }

  /** Returns whether the point is after the first bar and not at the end of the line. */
  boolean isInRow() {
    return !table.text().substring(0, table.at()).isBlank()
        && !BLANK_END.matcher(rest()).lookingAt();
  }

  /** {@code org-table-clean-line}: the same line without the text of its cells. */
  private String blank(int index) throws TableRefusedException {
    String line = table.text(index);
    if (table.isRule(index)) {
      return line.codePoints()
          .mapToObj(c -> c == '|' || c == '+' ? "|" : " ")
          .collect(Collectors.joining());
    }
    checkLinks(table.joined());
    ShownText shown = shown(index);
    int bar = line.indexOf('|');
    StringBuilder blank = new StringBuilder(line.substring(0, bar + 1));
    for (int next = line.indexOf('|', bar + 1); next >= 0; next = line.indexOf('|', bar + 1)) {
      String cell = line.substring(bar + 1, next);
      boolean empty = cell.chars().allMatch(c -> c == ' ' || c == '\t');
      blank.append(empty ? cell : " ".repeat(shown.cellWidth(bar + 1, next))).append('|');
      bar = next;
    }
    return blank.append(line, bar + 1, line.length()).toString();
  }

  /** {@code org-table-current-column}: how many bars are before the point. */
  private int currentColumn() {
    int bar = table.text().indexOf('|');
    if (bar >= table.at()) {
      return 0;
    }
    boolean rule = table.isRule();
    return 1
        + (int)
            table
                .text()
                .substring(bar + 1, table.at())
                .chars()
                .filter(c -> c == '|' || rule && c == '+')
                .count();
  }

  /** {@code org-table-goto-column}; after the last bar if there are fewer columns. */
  private static int columnStart(String line, int column) {
    if (column == 0) {
      return 0;
    }
    int at = barOf(line, column) + 1;
    return line.startsWith(" ", at) ? at + 1 : at;
  }

  /** Returns the offset of the bar before a column, or of the last bar. */
  private static int barOf(String line, int column) {
    int bar = line.indexOf('|');
    for (int i = 1; i < column; i++) {
      int next = line.indexOf('|', bar + 1);
      if (next < 0) {
        break;
      }
      bar = next;
    }
    return bar;
  }

  private String rest() {
    return table.text().substring(table.at());
  }

  /** Moves after the next bar of the table; the point stays if there is none. */
  private boolean passBar() {
    int from = table.at();
    for (int i = table.line(); i < table.size(); i++) {
      int bar = table.text(i).indexOf('|', from);
      if (bar >= 0) {
        table.moveTo(i, bar + 1);
        return true;
      }
      from = 0;
    }
    return false;
  }

  /** Moves to the bar before the point; the point stays if there is none. */
  private boolean backToBar() {
    int from = table.at() - 1;
    for (int i = table.line(); i >= 0; i--) {
      int bar = from < 0 ? -1 : table.text(i).lastIndexOf('|', from);
      if (bar >= 0) {
        table.moveTo(i, bar);
        return true;
      }
      from = i > 0 ? table.text(i - 1).length() : 0;
    }
    return false;
  }

  private void passSpace() {
    if (table.isBefore(' ')) {
      table.moveTo(table.at() + 1);
    }
  }
}
