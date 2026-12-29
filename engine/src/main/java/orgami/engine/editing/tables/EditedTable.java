package orgami.engine.editing.tables;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Table;
import orgami.orgcore.tree.TableRow;
import orgami.orgcore.tree.Trees;

/**
 * The lines of a table while a command changes them, with the caret, called the point as in Emacs.
 * The rest of the text is never changed. Lines have no ending here: {@link #result} keeps the one
 * that each line has, and gives a new line that of the text.
 */
final class EditedTable {
  private static final String FORMULAS = "#+tblfm:";

  /** A line of table.el. */
  private static final Pattern BORDER = Pattern.compile("\\+(?:-+\\+)++[ \\t]*");

  /** A line, and the one of the text that it was, or null if it is new. */
  private record Line(String text, Span origin) {
    Line with(String other) {
      return new Line(other, origin);
    }
  }

  private final SourceText source;

  /** The number, in the text, of the first line of the table. */
  private final int first;

  private final boolean formulas;
  private final List<Line> lines = new ArrayList<>();

  /** The lines of the text, without their endings. */
  private final List<Span> origins;

  private int line;
  private int at;

  /** The place of the caret if the table is gone, or -1. */
  private int outside = -1;

  private EditedTable(SourceText source, List<TableRow> rows, int caret) {
    this.source = source;
    this.first = source.positionAt(rows.getFirst().span().start()).line();
    this.origins = new ArrayList<>();
    for (TableRow row : rows) {
      Span content = new Span(row.span().start(), contentEnd(source, first + origins.size()));
      origins.add(content);
      lines.add(new Line(source.text(content), content));
    }
    this.line = source.positionAt(caret).line() - first;
    this.at = Math.clamp(caret - origins.get(line).start(), 0, origins.get(line).length());
    this.formulas = isFormula(source, first + rows.size());
  }

  /**
   * Returns the table of a caret, if there is one of the kind of Org.
   *
   * @throws TableRefusedException if the lines around it look like a part of the table
   */
  static Optional<EditedTable> at(SourceText source, int caret, SyntaxSettings syntax)
      throws TableRefusedException {
    int line = source.positionAt(caret).line();
    if (!looksLikeRow(source, line)) {
      return Optional.empty();
    }
    // The start of the text may be a byte order mark, which is in no element.
    int inside = Math.min(source.lineEnd(line) - 1, textStart(source, line));
    for (Node node : Trees.path(OrgParser.parse(source, syntax), inside)) {
      if (node instanceof Table table) {
        EditedTable edited = new EditedTable(source, table.rows(), caret);
        // Emacs takes every line with a bar, whatever the element it belongs to.
        if (looksLikeRow(source, edited.first - 1)
            || looksLikeRow(source, edited.first + edited.size())) {
          throw edited.refused(TableRefusal.READ_DIFFERENTLY);
        }
        // orgami reads the lines with bars of a table of table.el as a table, Emacs does not.
        return edited.isUnderBorder() ? Optional.empty() : Optional.of(edited);
      }
    }
    return Optional.empty();
  }

  private boolean isUnderBorder() {
    return first > 0
        && BORDER
            .matcher(
                source
                    .text()
                    .substring(textStart(source, first - 1), contentEnd(source, first - 1)))
            .matches();
  }

  private static boolean looksLikeRow(SourceText source, int line) {
    if (line < 0 || line >= source.lineCount()) {
      return false;
    }
    int start = textStart(source, line);
    return start < source.length() && source.charAt(start) == '|';
  }

  private static boolean isFormula(SourceText source, int line) {
    return line < source.lineCount()
        && OrgCharacters.startsWithIgnoringCase(source.text(), textStart(source, line), FORMULAS);
  }

  private static int textStart(SourceText source, int line) {
    int at = source.lineStart(line);
    if (at == 0 && source.text().startsWith("\uFEFF")) {
      at++;
    }
    while (at < source.length() && OrgCharacters.isBlank(source.charAt(at))) {
      at++;
    }
    return at;
  }

  /** In a text with both kinds of line endings too, the carriage return is a part of one. */
  private static int contentEnd(SourceText source, int line) {
    int end = source.lineContentEnd(line);
    return end > source.lineStart(line)
            && end < source.length()
            && source.charAt(end) == '\n'
            && source.charAt(end - 1) == '\r'
        ? end - 1
        : end;
  }

  int size() {
    return lines.size();
  }

  boolean hasFormulas() {
    return formulas;
  }

  String text(int index) {
    return lines.get(index).text();
  }

  String text() {
    return text(line);
  }

  boolean isRule(int index) {
    String text = text(index);
    int bar = text.indexOf('|');
    return text.startsWith("-", bar + 1);
  }

  boolean isRule() {
    return isRule(line);
  }

  /** Returns whether a line below the point is not a rule. */
  boolean hasRowBelow() {
    return IntStream.range(line + 1, size()).anyMatch(index -> !isRule(index));
  }

  int line() {
    return line;
  }

  int at() {
    return at;
  }

  void moveTo(int line, int at) {
    this.line = line;
    this.at = at;
  }

  void moveTo(int at) {
    this.at = at;
  }

  /** Returns whether the point has this character after it. */
  boolean isBefore(char c) {
    return at < text().length() && text().charAt(at) == c;
  }

  void replace(int index, String text) {
    lines.set(index, lines.get(index).with(text));
  }

  void insert(int index, String text) {
    lines.add(index, new Line(text, null));
  }

  /** Removes the line of the point, which goes to a column of the next row, or of the last one. */
  void removeLine(int column) {
    lines.remove(line);
    if (lines.isEmpty()) {
      outside = besideRemoved(column);
      return;
    }
    line = Math.min(line, lines.size() - 1);
    at = new ShownText(text()).offset(column);
  }

  /** The line above, or the one below if the table was at the start of the text. */
  private int besideRemoved(int column) {
    int removed = source.lineEnd(first) - origins.getFirst().start();
    int beside = first > 0 ? first - 1 : first + 1;
    if (beside == source.lineCount()) {
      return origins.getFirst().start();
    }
    int start = source.lineStart(beside);
    if (start == 0 && source.text().startsWith("\uFEFF")) {
      start++;
    }
    String text = source.text().substring(start, Math.max(start, contentEnd(source, beside)));
    return start + new ShownText(text).offset(column) - (first > 0 ? 0 : removed);
  }

  /** Returns the rows, rules included, as the parser of Org reads them now. */
  List<TableRow> rows() {
    String text = lines.stream().map(Line::text).collect(Collectors.joining("\n"));
    return Trees.all(OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS), TableRow.class);
  }

  /** Returns the lines as one text, in which the spans of {@link #rows} are. */
  SourceText joined() {
    return SourceText.of(lines.stream().map(Line::text).collect(Collectors.joining("\n")));
  }

  TableRefusedException refused(TableRefusal reason) {
    return new TableRefusedException(reason, line);
  }

  /** Returns the start of a line of the table as it was, for the user. */
  int origin(int index) {
    return origins.get(Math.min(index, origins.size() - 1)).start();
  }

  /** Returns the difference with the text, in as few characters of each line as possible. */
  TableResult.Edits result() {
    String ending = source.lineEndings().style() == LineEndings.Style.CRLF ? "\r\n" : "\n";
    List<TextEdit> edits = new ArrayList<>();
    int next = 0;
    int written = origins.getFirst().start();
    int caret = outside;
    boolean open = end(origins.size() - 1) == origins.getLast().end();
    for (int index = 0; index < lines.size(); index++) {
      Line now = lines.get(index);
      boolean appended = now.origin() == null && next == origins.size();
      if (appended && open && lines.get(index - 1).origin() != null) {
        written += ending.length();
      }
      if (index == line) {
        caret = written + at;
      }
      if (now.origin() == null) {
        int place = appended ? end(next - 1) : origins.get(next).start();
        add(edits, place, place, appended && open ? ending + now.text() : now.text() + ending);
        written += now.text().length() + ending.length();
        continue;
      }
      for (; !origins.get(next).equals(now.origin()); next++) {
        add(edits, origins.get(next).start(), end(next), "");
      }
      change(edits, now);
      written += now.text().length() + end(next) - origins.get(next).end();
      next++;
    }
    for (; next < origins.size(); next++) {
      add(edits, origins.get(next).start(), end(next), "");
    }
    return new TableResult.Edits(edits, caret);
  }

  /** Returns the end of a line of the text, its ending included. */
  private int end(int origin) {
    return source.lineEnd(first + origin);
  }

  private void change(List<TextEdit> edits, Line now) {
    String old = source.text(now.origin());
    String text = now.text();
    int shortest = Math.min(old.length(), text.length());
    int head = 0;
    while (head < shortest && old.charAt(head) == text.charAt(head)) {
      head++;
    }
    if (head > 0 && Character.isHighSurrogate(old.charAt(head - 1))) {
      head--;
    }
    int tail = 0;
    while (tail < shortest - head
        && old.charAt(old.length() - 1 - tail) == text.charAt(text.length() - 1 - tail)) {
      tail++;
    }
    if (tail > 0 && Character.isLowSurrogate(old.charAt(old.length() - tail))) {
      tail--;
    }
    int start = now.origin().start();
    add(
        edits,
        start + head,
        start + old.length() - tail,
        text.substring(head, text.length() - tail));
  }

  /** Two edits that touch each other become one. */
  private static void add(List<TextEdit> edits, int start, int end, String text) {
    if (start == end && text.isEmpty()) {
      return;
    }
    if (!edits.isEmpty() && edits.getLast().end() == start) {
      TextEdit last = edits.removeLast();
      edits.add(new TextEdit(last.start(), end, last.replacement() + text));
    } else {
      edits.add(new TextEdit(start, end, text));
    }
  }
}
