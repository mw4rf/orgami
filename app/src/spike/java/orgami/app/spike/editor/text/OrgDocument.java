package orgami.app.spike.editor.text;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.NavigableMap;
import java.util.OptionalInt;
import java.util.TreeMap;

/**
 * Lines of text with folds and an undo history of its own, for the editors that show a projection
 * of the document: its rows are the lines that no fold hides.
 */
public final class OrgDocument {
  /** A replacement at {@code start}: {@code removed} was there, {@code inserted} is there now. */
  public record Edit(TextPoint start, String removed, String inserted) {
    public Edit inverse() {
      return new Edit(start, inserted, removed);
    }
  }

  private final List<String> lines = new ArrayList<>(List.of(""));

  /** From the line that stays visible to the last hidden line. Folds do not nest. */
  private final NavigableMap<Integer, Integer> folds = new TreeMap<>();

  private final Deque<Edit> undoable = new ArrayDeque<>();
  private final Deque<Edit> redoable = new ArrayDeque<>();
  private boolean open;
  private boolean replaying;

  /** The line of each row; null after a change. */
  private int[] rows;

  public void load(String text) {
    lines.clear();
    lines.addAll(List.of(text.split("\n", -1)));
    folds.clear();
    undoable.clear();
    redoable.clear();
    open = false;
    rows = null;
  }

  public String text() {
    return String.join("\n", lines);
  }

  public String text(TextPoint start, TextPoint end) {
    if (start.line() == end.line()) {
      return line(start.line()).substring(start.column(), end.column());
    }
    List<String> parts = new ArrayList<>();
    parts.add(line(start.line()).substring(start.column()));
    parts.addAll(lines.subList(start.line() + 1, end.line()));
    parts.add(line(end.line()).substring(0, end.column()));
    return String.join("\n", parts);
  }

  public int lineCount() {
    return lines.size();
  }

  public String line(int index) {
    return lines.get(index);
  }

  /** The place in the document closest to a place that may be outside. */
  public TextPoint clamp(TextPoint point) {
    int line = Math.clamp(point.line(), 0, lines.size() - 1);
    return new TextPoint(line, Math.clamp(point.column(), 0, line(line).length()));
  }

  /**
   * Replaces a range and records it. Both ends must be visible. Lines hidden inside the range are
   * replaced with it; the lines hidden after its end stay hidden.
   *
   * @return the end of the inserted text
   */
  public TextPoint replace(TextPoint start, TextPoint end, String text) {
    if (!replaying) {
      record(start, end, text);
    }
    return apply(start, end, text);
  }

  private void record(TextPoint start, TextPoint end, String text) {
    Edit edit = new Edit(start, text(start, end), text);
    Edit last = undoable.peek();
    boolean continues =
        open
            && edit.removed().isEmpty()
            && last != null
            && last.start().after(last.inserted()).equals(start);
    if (continues) {
      undoable.pop();
      edit = new Edit(last.start(), last.removed(), last.inserted() + text);
    }
    undoable.push(edit);
    redoable.clear();
    open = true;
  }

  /** Ends the current step of the undo history; until then insertions that follow are joined. */
  public void seal() {
    open = false;
  }

  /** What {@link #replay} would replace to undo, or null. */
  public Edit nextUndo() {
    return undoable.isEmpty() ? null : undoable.peek().inverse();
  }

  public Edit nextRedo() {
    return redoable.peek();
  }

  /**
   * Moves one step from one history to the other. {@code replacement} must make the change of
   * {@link #nextUndo} or {@link #nextRedo} through {@link #replace}, which records nothing
   * meanwhile.
   */
  public void replay(boolean undo, Runnable replacement) {
    if (undo) {
      redoable.push(undoable.pop());
    } else {
      undoable.push(redoable.pop());
    }
    replaying = true;
    try {
      replacement.run();
    } finally {
      replaying = false;
      open = false;
    }
  }

  private TextPoint apply(TextPoint start, TextPoint end, String text) {
    if (isHidden(start.line()) || isHidden(end.line())) {
      throw new IllegalStateException("The range starts or ends in a fold");
    }
    String joined =
        line(start.line()).substring(0, start.column())
            + text
            + line(end.line()).substring(end.column());
    List<String> range = lines.subList(start.line(), end.line() + 1);
    range.clear();
    range.addAll(List.of(joined.split("\n", -1)));

    TextPoint newEnd = start.after(text);
    NavigableMap<Integer, Integer> after = new TreeMap<>(folds.tailMap(end.line(), true));
    folds.tailMap(start.line(), true).clear();
    int shift = newEnd.line() - end.line();
    after.forEach((header, last) -> folds.put(header + shift, last + shift));
    rows = null;
    return newEnd;
  }

  /** Hides the lines after {@code header} up to {@code last}. */
  public void fold(int header, int last) {
    if (isHidden(header) || last <= header || last >= lines.size()) {
      throw new IllegalArgumentException("Cannot fold lines " + header + " to " + last);
    }
    folds.subMap(header, true, last, true).clear();
    folds.put(header, last);
    rows = null;
  }

  /** Shows the lines hidden after {@code header} and returns their number. */
  public int unfold(int header) {
    Integer last = folds.remove(header);
    rows = null;
    return last == null ? 0 : last - header;
  }

  /** The first line of the fold that hides a line. */
  public OptionalInt headerHiding(int line) {
    var fold = folds.lowerEntry(line);
    return fold != null && line <= fold.getValue()
        ? OptionalInt.of(fold.getKey())
        : OptionalInt.empty();
  }

  public boolean isHidden(int line) {
    return headerHiding(line).isPresent();
  }

  public int rowCount() {
    return rows().length;
  }

  public int lineOfRow(int row) {
    return rows()[row];
  }

  /** The row that shows a line; for a hidden line, the row of the start of its fold. */
  public int rowOfLine(int line) {
    int shown = headerHiding(line).orElse(line);
    return Arrays.binarySearch(rows(), shown);
  }

  private int[] rows() {
    if (rows == null) {
      int[] result = new int[lines.size()];
      int count = 0;
      for (int line = 0; line < lines.size(); line++) {
        result[count++] = line;
        line = folds.getOrDefault(line, line);
      }
      rows = Arrays.copyOf(result, count);
    }
    return rows;
  }
}
