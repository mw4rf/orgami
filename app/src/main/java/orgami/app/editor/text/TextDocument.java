package orgami.app.editor.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;

/**
 * The text of the editor as lines, with its folds, its marks and its undo history.
 *
 * <p>{@link #text()} is exactly what was loaded, changed by exactly the edits made since: nothing
 * is normalised. A line ends with {@code \n} or {@code \r\n}, kept as found; any other character, a
 * lone {@code \r} included, is a character of its line. An empty document has one empty line, and
 * so has the end of a document after its last line break.
 *
 * <p>Not thread-safe. Messages of exceptions and {@code toString} never hold text.
 */
public final class TextDocument {
  /** Characters that the undo history keeps, about 32 MB at most. */
  static final long HISTORY_LIMIT = 16_000_000;

  private final List<TextLine> lines = new ArrayList<>(List.of(new TextLine("", "")));
  private final Folds folds = new Folds();
  private final UndoHistory history;
  private final List<Mark> marks = new ArrayList<>();
  private final List<Consumer<TextChange>> listeners = new ArrayList<>();
  private String newLine = "\n";
  private boolean crossedReload;
  private long revision;
  private long textRevision = -1;
  private String text;

  public TextDocument() {
    this(HISTORY_LIMIT);
  }

  TextDocument(long historyLimit) {
    history = new UndoHistory(historyLimit);
    folds.reset(1);
  }

  /**
   * Replaces everything, and forgets the folds, the marks and the history. New lines end with
   * {@code \r\n} if all those of the text do, and with {@code \n} otherwise, in a mixed text too
   * (as the operations do, plan/FIDELITY.md).
   */
  public void load(String newText) {
    load(newText, null);
  }

  /**
   * Does the same for a part of a file.
   *
   * @param newLineEnding what ends new lines, or null to take it from the text
   */
  public void load(String newText, String newLineEnding) {
    TextPoint oldEnd = end();
    marks.clear();
    folds.reset(lines.size());
    lines.clear();
    lines.addAll(split(newText));
    long carriageReturns = lines.stream().filter(line -> line.ending().equals("\r\n")).count();
    boolean allCarriageReturns = lines.size() > 1 && carriageReturns == lines.size() - 1;
    newLine = newLineEnding != null ? newLineEnding : allCarriageReturns ? "\r\n" : "\n";
    history.clear();
    changed(new TextChange(TextPoint.START, oldEnd, end()));
  }

  /** Cuts a text after each line break. The last line has no ending, and may be empty. */
  private static List<TextLine> split(String text) {
    List<TextLine> result = new ArrayList<>();
    int start = 0;
    for (int at = text.indexOf('\n'); at >= 0; at = text.indexOf('\n', start)) {
      boolean carriageReturn = at > start && text.charAt(at - 1) == '\r';
      result.add(
          new TextLine(
              text.substring(start, carriageReturn ? at - 1 : at), carriageReturn ? "\r\n" : "\n"));
      start = at + 1;
    }
    result.add(new TextLine(text.substring(start), ""));
    return result;
  }

  // Reading

  /** The whole text, as it is to be saved. */
  public String text() {
    if (textRevision != revision) {
      StringBuilder all = new StringBuilder(length());
      lines.forEach(line -> all.append(line.content()).append(line.ending()));
      text = all.toString();
      textRevision = revision;
    }
    return text;
  }

  public String text(TextPoint start, TextPoint end) {
    if (start.line() == end.line()) {
      return lines.get(start.line()).whole().substring(start.column(), end.column());
    }
    StringBuilder part = new StringBuilder();
    part.append(lines.get(start.line()).whole(), start.column(), lines.get(start.line()).length());
    lines
        .subList(start.line() + 1, end.line())
        .forEach(line -> part.append(line.content()).append(line.ending()));
    return part.append(lines.get(end.line()).whole(), 0, end.column()).toString();
  }

  public int length() {
    return offsetOf(end());
  }

  public int lineCount() {
    return lines.size();
  }

  /** The characters of a line, without what ends it. */
  public String line(int index) {
    return lines.get(index).content();
  }

  public TextLine lineAt(int index) {
    return lines.get(index);
  }

  public TextPoint end() {
    return endOf(lines.size() - 1);
  }

  /** The place after the last character of a line. */
  public TextPoint endOf(int line) {
    return new TextPoint(line, line(line).length());
  }

  /** The place in the document closest to a place that may be outside. */
  public TextPoint clamp(TextPoint point) {
    int line = Math.clamp(point.line(), 0, lines.size() - 1);
    return new TextPoint(line, Math.clamp(point.column(), 0, line(line).length()));
  }

  /** The number of characters of {@link #text()} before a place. */
  public int offsetOf(TextPoint point) {
    int offset = point.column();
    for (int line = 0; line < point.line(); line++) {
      offset += lines.get(line).length();
    }
    return offset;
  }

  /** The place of an offset; that before the line break for one inside {@code \r\n}. */
  public TextPoint pointAt(int offset) {
    int left = Math.max(0, offset);
    int line = 0;
    while (line < lines.size() - 1 && left >= lines.get(line).length()) {
      left -= lines.get(line++).length();
    }
    return clamp(new TextPoint(line, left));
  }

  /**
   * What ends a line that the user adds: the same as the line that it is made from, which only
   * matters where the two kinds are mixed; as the document for the last line, which has none.
   */
  public String newLineAt(int line) {
    String ending = lines.get(line).ending();
    return ending.isEmpty() ? newLine : ending;
  }

  /** A text from elsewhere, with the line breaks that go in a line of this document. */
  public String withOwnLineBreaks(String other, int line) {
    return other.replace("\r\n", "\n").replace("\n", newLineAt(line));
  }

  /**
   * Whether a replacement would put a {@code \n} right after a carriage return that is a character
   * of its line. The two would be one line break in the file, and the character gone.
   */
  public boolean endsLineWithReturn(TextPoint start, TextPoint end, String replacement) {
    String after = lines.get(end.line()).whole().substring(end.column());
    boolean returnBefore =
        start.column() > 0 && lines.get(start.line()).whole().charAt(start.column() - 1) == '\r';
    return returnBefore && (replacement.isEmpty() ? after : replacement).startsWith("\n")
        || replacement.endsWith("\r") && after.startsWith("\n");
  }

  /** A number that changes with the text. */
  public long revision() {
    return revision;
  }

  // Changing

  /** Replaces a range as a step of its own, whatever comes before and after. */
  public TextPoint replace(TextPoint start, TextPoint end, String replacement, Selection before) {
    return replace(start, end, replacement, before, EditKind.OTHER);
  }

  /**
   * Replaces a range, hidden lines included, and records it.
   *
   * @param replacement goes in the document as it is, line breaks included
   * @param before the selection to come back to when this is undone
   * @return the end of the inserted text
   */
  public TextPoint replace(
      TextPoint start, TextPoint end, String replacement, Selection before, EditKind kind) {
    String removed = text(start, end);
    if (removed.equals(replacement)) {
      return clamp(end);
    }
    history.record(new UndoHistory.Edit(start, removed, replacement), kind, before);
    return apply(start, end, replacement);
  }

  /** Ends the current step of the history: the next edit begins another one. */
  public void seal() {
    history.seal();
  }

  /** Makes one step of all the replacements of an action. */
  public void asOneStep(Runnable edits) {
    history.group(edits);
  }

  /**
   * Makes one step of replacements that take the text of the file. To undo it brings back a text
   * older than the file: {@link #hasCrossedReload} says so.
   */
  public void asReload(Runnable edits) {
    history.reload(edits);
  }

  /** Whether the last undo or redo went over a step of {@link #asReload}. */
  public boolean hasCrossedReload() {
    return crossedReload;
  }

  /**
   * Makes one step of all the replacements until {@link #endStep}, over several keys. An undo or a
   * redo in between ends the step; the replacements after it make another one.
   */
  public void beginStep() {
    history.beginGroup();
  }

  /** Ends what {@link #beginStep} began: once for each call of it. */
  public void endStep() {
    history.endGroup();
  }

  public boolean canUndo() {
    return history.canUndo();
  }

  public boolean canRedo() {
    return history.canRedo();
  }

  /** Undoes the last step and returns the selection before it; empty if there is none. */
  public Optional<Selection> undo() {
    if (!canUndo()) {
      return Optional.empty();
    }
    UndoHistory.Step step = history.undo();
    crossedReload = step.reload;
    for (UndoHistory.Edit edit : step.edits.reversed()) {
      apply(edit.start, edit.start.after(edit.inserted), edit.removed);
    }
    return Optional.of(step.before);
  }

  /** Redoes a step and returns the end of its last edit; empty if there is none. */
  public Optional<Selection> redo() {
    if (!canRedo()) {
      return Optional.empty();
    }
    TextPoint end = TextPoint.START;
    UndoHistory.Step step = history.redo();
    crossedReload = step.reload;
    for (UndoHistory.Edit edit : step.edits) {
      end = apply(edit.start, edit.start.after(edit.removed), edit.inserted);
    }
    return Optional.of(Selection.at(end));
  }

  int undoSteps() {
    return history.steps();
  }

  /**
   * Replaces a range. Its ends may be between {@code \r} and {@code \n}: an insertion before a
   * {@code \n} can make such a pair, and undoing it must find the same place again.
   */
  private TextPoint apply(TextPoint start, TextPoint end, String replacement) {
    boolean toTheEnd = end.line() == lines.size() - 1;
    TextLine first = lines.get(start.line());
    TextLine last = lines.get(end.line());
    List<TextLine> replaced =
        split(
            first.whole().substring(0, start.column())
                + replacement
                + last.whole().substring(end.column()));
    if (!toTheEnd) {
      // The last line of the range keeps its line break: what follows it is the next line.
      replaced.removeLast();
    }
    List<TextLine> range = lines.subList(start.line(), end.line() + 1);
    range.clear();
    range.addAll(replaced);
    TextPoint newEnd = start.after(replacement);
    changed(new TextChange(start, end, newEnd));
    return clamp(newEnd);
  }

  private void changed(TextChange change) {
    revision++;
    text = null;
    textRevision = -1;
    folds.follow(change);
    marks.forEach(mark -> mark.follow(change));
    List.copyOf(listeners).forEach(listener -> listener.accept(change));
  }

  /** Calls a listener after each change of the text, before anything is displayed. */
  public void addListener(Consumer<TextChange> listener) {
    listeners.add(listener);
  }

  // Marks

  /**
   * Returns a mark that follows the text around a place.
   *
   * @param forward whether it goes after a text inserted exactly there
   */
  public Mark mark(TextPoint point, boolean forward) {
    Mark mark = new Mark(clamp(point), forward);
    marks.add(mark);
    return mark;
  }

  /** The place of a mark now. */
  public TextPoint pointOf(Mark mark) {
    return clamp(mark.point());
  }

  public void release(Mark mark) {
    marks.remove(mark);
  }

  // Folds

  /** Hides the lines after {@code header} up to {@code last}, folds inside included. */
  public void fold(int header, int last) {
    folds.fold(header, last);
  }

  /** Opens the fold of a header, not those inside it. */
  public boolean unfold(int header) {
    return folds.unfold(header);
  }

  /** Opens the folds that hide a line. */
  public boolean reveal(int line) {
    return folds.reveal(line);
  }

  /** The last line hidden by the fold of this header, if there is one. */
  public OptionalInt foldOf(int header) {
    return folds.lastOf(header);
  }

  /** The headers of all folds, in order. */
  public List<Integer> foldHeaders() {
    return folds.headers();
  }

  public boolean isHidden(int line) {
    return folds.isHidden(line);
  }

  /** The number of lines that no fold hides. */
  public int rowCount() {
    return folds.rowCount();
  }

  public int lineOfRow(int row) {
    return folds.lineOfRow(row);
  }

  /** The row of a line; for a hidden line, that of the header that hides it. */
  public int rowOfLine(int line) {
    return folds.rowOfLine(line);
  }

  @Override
  public String toString() {
    return "TextDocument[lines=" + lines.size() + "]";
  }
}
