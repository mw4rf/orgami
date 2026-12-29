package orgami.cli.apply;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.edit.LineDiff.Kind;
import orgami.orgcore.edit.LineDiff.Line;

/**
 * Writes a difference in the unified format. It holds text of the file: it is for the terminal of
 * its owner, on demand, and nothing else may print it.
 */
final class UnifiedDiff {
  private static final int CONTEXT = 3;

  private UnifiedDiff() {}

  /** Returns the lines of the output, without terminators. */
  static List<String> lines(LineDiff diff) {
    List<Line> all = diff.lines();
    List<String> output = new ArrayList<>();
    int old = 0;
    int now = 0;
    int next = 0;
    while (next < all.size()) {
      if (all.get(next).kind() == Kind.KEPT && !startsHunk(all, next)) {
        old++;
        now++;
        next++;
        continue;
      }
      int end = hunkEnd(all, next);
      List<Line> hunk = all.subList(next, end);
      int removed = count(hunk, Kind.ADDED);
      int added = count(hunk, Kind.REMOVED);
      output.add(
          String.format(Locale.ROOT, "@@ -%s +%s @@", range(old, removed), range(now, added)));
      for (Line line : hunk) {
        addLine(output, line);
      }
      old += removed;
      now += added;
      next = end;
    }
    return output;
  }

  private static boolean startsHunk(List<Line> all, int at) {
    return all.subList(at, Math.min(all.size(), at + CONTEXT + 1)).stream()
        .anyMatch(line -> line.kind() != Kind.KEPT);
  }

  /** Changes whose contexts touch are in one hunk. */
  private static int hunkEnd(List<Line> all, int start) {
    int end = start;
    for (int i = start; i < all.size() && i <= end + 2 * CONTEXT; i++) {
      if (all.get(i).kind() != Kind.KEPT) {
        end = i + 1;
      }
      if (end == start && i - start > CONTEXT) {
        break;
      }
    }
    return Math.min(all.size(), end + CONTEXT);
  }

  /** Counts the lines that are in one of the texts, which are those not of the other kind. */
  private static int count(List<Line> hunk, Kind other) {
    return (int) hunk.stream().filter(line -> line.kind() != other).count();
  }

  /** A range without lines is named by the line before it. */
  private static String range(int start, int count) {
    return (count == 0 ? start : start + 1) + "," + count;
  }

  private static void addLine(List<String> output, Line line) {
    String text = line.text();
    boolean ended = text.endsWith("\n");
    String sign =
        switch (line.kind()) {
          case KEPT -> " ";
          case REMOVED -> "-";
          case ADDED -> "+";
        };
    output.add(sign + (ended ? text.substring(0, text.length() - 1) : text));
    if (!ended) {
      output.add("\\ No newline at end of file");
    }
  }
}
