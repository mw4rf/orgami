package orgami.orgcore.edit;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import orgami.orgcore.text.SourceText;

/**
 * The difference between two texts, line by line, for display in a dry run. Nothing is ever checked
 * with it: the gate does not use it.
 *
 * @param lines the lines of both texts in order; in a place that changes, the removed ones first
 */
public record LineDiff(List<Line> lines) {
  /** Above this many comparisons, what changes is shown as one block. */
  private static final long MAX_CELLS = 4_000_000;

  /** Where a line is. */
  public enum Kind {
    /** In both texts. */
    KEPT,
    /** In the old text only. */
    REMOVED,
    /** In the new text only. */
    ADDED
  }

  /**
   * A line of the difference.
   *
   * @param number its number from 0, in the old text for a removed line and in the new one for the
   *     others
   * @param text the line with its terminator, so that a change of terminator is visible
   */
  public record Line(Kind kind, int number, String text) {
    /** Describes the place only. */
    @Override
    public String toString() {
      return "Line[" + kind + " " + number + "]";
    }
  }

  public LineDiff {
    lines = List.copyOf(lines);
  }

  public static LineDiff between(SourceText before, SourceText after) {
    List<String> old = lines(before);
    List<String> now = lines(after);
    int shortest = Math.min(old.size(), now.size());
    int prefix = 0;
    while (prefix < shortest && old.get(prefix).equals(now.get(prefix))) {
      prefix++;
    }
    int suffix = 0;
    while (suffix < shortest - prefix
        && old.get(old.size() - 1 - suffix).equals(now.get(now.size() - 1 - suffix))) {
      suffix++;
    }
    List<Line> result = new ArrayList<>();
    for (int i = 0; i < prefix; i++) {
      result.add(new Line(Kind.KEPT, i, now.get(i)));
    }
    addMiddle(result, old, now, prefix, old.size() - suffix, now.size() - suffix);
    for (int i = now.size() - suffix; i < now.size(); i++) {
      result.add(new Line(Kind.KEPT, i, now.get(i)));
    }
    return new LineDiff(result);
  }

  private static List<String> lines(SourceText source) {
    List<String> lines = new ArrayList<>(source.lineCount());
    for (int line = 0; line < source.lineCount(); line++) {
      lines.add(source.text(source.lineSpan(line)));
    }
    return lines;
  }

  /** Adds the lines from {@code start} to the two ends, with a longest common subsequence. */
  private static void addMiddle(
      List<Line> result, List<String> old, List<String> now, int start, int oldEnd, int nowEnd) {
    int rows = oldEnd - start;
    int columns = nowEnd - start;
    int[][] common =
        (long) rows * columns <= MAX_CELLS ? new int[rows + 1][columns + 1] : new int[0][];
    for (int i = common.length - 2; i >= 0; i--) {
      for (int j = columns - 1; j >= 0; j--) {
        common[i][j] =
            old.get(start + i).equals(now.get(start + j))
                ? common[i + 1][j + 1] + 1
                : Math.max(common[i + 1][j], common[i][j + 1]);
      }
    }
    int i = 0;
    int j = 0;
    while (i < rows || j < columns) {
      boolean compared = common.length > 0 && i < rows && j < columns;
      if (compared && old.get(start + i).equals(now.get(start + j))) {
        result.add(new Line(Kind.KEPT, start + j, now.get(start + j)));
        i++;
        j++;
      } else if (i < rows && (!compared || common[i + 1][j] >= common[i][j + 1])) {
        result.add(new Line(Kind.REMOVED, start + i, old.get(start + i)));
        i++;
      } else {
        result.add(new Line(Kind.ADDED, start + j, now.get(start + j)));
        j++;
      }
    }
  }

  /** Returns whether the two texts are equal. */
  public boolean isEmpty() {
    return lines.stream().allMatch(line -> line.kind() == Kind.KEPT);
  }

  /** Returns the changed lines and the lines around them, for a text of many lines. */
  public LineDiff withContext(int context) {
    if (context < 0) {
      throw new IllegalArgumentException("not a number of lines: " + context);
    }
    boolean[] shown = new boolean[lines.size()];
    for (int i = 0; i < lines.size(); i++) {
      if (lines.get(i).kind() != Kind.KEPT) {
        int end = (int) Math.min(lines.size(), (long) i + context + 1);
        for (int near = Math.max(0, i - context); near < end; near++) {
          shown[near] = true;
        }
      }
    }
    List<Line> kept = new ArrayList<>();
    for (int i = 0; i < shown.length; i++) {
      if (shown[i]) {
        kept.add(Objects.requireNonNull(lines.get(i)));
      }
    }
    return new LineDiff(kept);
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "LineDiff[lines=" + lines.size() + "]";
  }
}
