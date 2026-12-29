package orgami.app.editor.text;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.OptionalInt;
import java.util.TreeMap;

/**
 * Which lines are hidden. A fold hides the lines after its first one, the header; folds may be
 * inside others. A row is a line that no fold hides.
 */
final class Folds {
  /** From the header to the last hidden line. */
  private NavigableMap<Integer, Integer> folds = new TreeMap<>();

  private int lines;

  /** The line of each row, and the row of each line or of the header that hides it. */
  private int[] lineOfRow;

  private int[] rowOfLine;

  void reset(int lineCount) {
    lines = lineCount;
    folds.clear();
    changed();
  }

  private void changed() {
    lineOfRow = null;
    rowOfLine = null;
  }

  void fold(int header, int last) {
    if (header < 0 || last <= header || last >= lines) {
      throw new IllegalArgumentException("Cannot fold lines " + header + " to " + last);
    }
    folds.put(header, last);
    changed();
  }

  boolean unfold(int header) {
    boolean found = folds.remove(header) != null;
    if (found) {
      changed();
    }
    return found;
  }

  /** Removes the folds that hide a line. */
  boolean reveal(int line) {
    boolean found = isHidden(line) && folds.headMap(line).values().removeIf(last -> last >= line);
    if (found) {
      changed();
    }
    return found;
  }

  OptionalInt lastOf(int header) {
    Integer last = folds.get(header);
    return last == null ? OptionalInt.empty() : OptionalInt.of(last);
  }

  List<Integer> headers() {
    return List.copyOf(folds.keySet());
  }

  boolean isHidden(int line) {
    return lineOfRow(rowOfLine(line)) != line;
  }

  int rowCount() {
    if (folds.isEmpty()) {
      return lines;
    }
    index();
    return lineOfRow.length;
  }

  int lineOfRow(int row) {
    if (folds.isEmpty()) {
      return row;
    }
    index();
    return lineOfRow[row];
  }

  int rowOfLine(int line) {
    if (folds.isEmpty()) {
      return line;
    }
    index();
    return rowOfLine[line];
  }

  private void index() {
    if (rowOfLine != null) {
      return;
    }
    rowOfLine = new int[lines];
    int[] shown = new int[lines];
    int rows = 0;
    int hiddenTo = -1;
    for (int line = 0; line < lines; line++) {
      if (line > hiddenTo) {
        shown[rows++] = line;
      }
      rowOfLine[line] = rows - 1;
      hiddenTo = Math.max(hiddenTo, folds.getOrDefault(line, -1));
    }
    lineOfRow = Arrays.copyOf(shown, rows);
  }

  /**
   * Follows a change of the text. A fold goes with its header; it opens when the change breaks the
   * header in two or reaches out of the fold on one side only.
   */
  void follow(TextChange change) {
    int added = change.addedLines();
    lines += added;
    if (!folds.isEmpty()) {
      int start = change.start().line();
      int end = change.oldEnd().line();
      boolean broken = change.newEnd().line() > start && change.start().column() > 0;
      NavigableMap<Integer, Integer> after = new TreeMap<>();
      for (Map.Entry<Integer, Integer> fold : folds.entrySet()) {
        int header = fold.getKey();
        int last = fold.getValue();
        if (last < start) {
          after.put(header, last);
        } else if (header > end || (header == end && !(header == start && broken))) {
          after.put(header + added, last + added);
        } else if (header < start && end <= last && last + added > header) {
          after.put(header, last + added);
        }
      }
      folds = after;
    }
    changed();
  }
}
