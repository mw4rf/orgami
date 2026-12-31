package orgami.orgcore.edit;

import java.util.Arrays;
import java.util.Optional;

/**
 * What two sequences have in common, in order: the shortest list of removals and additions, by the
 * greedy algorithm of Myers. The items are numbers; equal numbers are equal items.
 */
final class Alignment {
  private final int[] before;
  private final int[] after;

  /** For each item of {@code before} its place in {@code after}, or -1. */
  private final int[] matches;

  private Alignment(int[] before, int[] after) {
    this.before = before;
    this.after = after;
    this.matches = new int[before.length];
    Arrays.fill(matches, -1);
  }

  /**
   * Returns for each item of {@code before} its place in {@code after}, or -1; the places increase.
   * Empty if more than {@code limit} items are in one sequence only. The work is limited by the
   * length of the sequences and the square of the limit.
   */
  static Optional<int[]> within(int[] before, int[] after, int limit) {
    Alignment alignment = new Alignment(before, after);
    return alignment.advance(0, 0, limit) == before.length + after.length
        ? Optional.of(alignment.matches)
        : Optional.empty();
  }

  /**
   * As {@link #within}, with an answer whatever the number of differences: after each {@code limit}
   * of them the best start is kept and the search begins again behind it. What is found is then
   * common to both, but perhaps not all that is. The work is limited by the length of the sequences
   * times the limit.
   */
  static int[] stepwise(int[] before, int[] after, int limit) {
    Alignment alignment = new Alignment(before, after);
    int x = 0;
    int y = 0;
    while (x < before.length || y < after.length) {
      int[] reached = alignment.search(x, y, limit);
      x = reached[0];
      y = reached[1];
    }
    return alignment.matches;
  }

  private int advance(int x, int y, int limit) {
    int[] reached = search(x, y, limit);
    return reached[0] + reached[1];
  }

  /** Finds the matches from a place on and returns the place that was reached. */
  private int[] search(int fromX, int fromY, int limit) {
    int rows = before.length - fromX;
    int columns = after.length - fromY;
    int most = (int) Math.min(limit, (long) rows + columns);
    // For each number of differences, how far each diagonal goes; diagonal k is at k + d.
    int[][] reach = new int[most + 1][];
    int bestDiagonal = 0;
    int last = 0;
    for (int d = 0; d <= most; d++) {
      int[] now = new int[2 * d + 1];
      Arrays.fill(now, -1);
      reach[d] = now;
      last = d;
      int best = -1;
      for (int k = -d; k <= d; k += 2) {
        int x = d == 0 ? 0 : start(reach[d - 1], d - 1, k, rows, columns);
        if (x < 0) {
          continue;
        }
        int y = x - k;
        while (x < rows && y < columns && before[fromX + x] == after[fromY + y]) {
          x++;
          y++;
        }
        now[k + d] = x;
        if (x + y > best) {
          best = x + y;
          bestDiagonal = k;
        }
      }
      if (best == rows + columns) {
        break;
      }
    }
    int endX = reach[last][bestDiagonal + last];
    int endY = endX - bestDiagonal;
    int k = bestDiagonal;
    int x = endX;
    for (int d = last; d >= 0; d--) {
      int begin = d == 0 ? 0 : start(reach[d - 1], d - 1, k, rows, columns);
      while (x > begin) {
        x--;
        matches[fromX + x] = fromY + x - k;
      }
      if (d > 0) {
        boolean added = isAddition(reach[d - 1], d - 1, k, rows, columns);
        k = added ? k + 1 : k - 1;
        x = added ? begin : begin - 1;
      }
    }
    return new int[] {fromX + endX, fromY + endY};
  }

  /** Where a diagonal starts after one more difference; -1 if it cannot be reached. */
  private static int start(int[] reach, int d, int k, int rows, int columns) {
    int added = byAddition(reach, d, k, columns);
    int removed = byRemoval(reach, d, k, rows);
    return Math.max(added, removed);
  }

  private static boolean isAddition(int[] reach, int d, int k, int rows, int columns) {
    // On the way back an addition is taken first, so that in the text the removal comes first.
    return byAddition(reach, d, k, columns) >= byRemoval(reach, d, k, rows);
  }

  private static int byAddition(int[] reach, int d, int k, int columns) {
    int x = reachOf(reach, d, k + 1);
    return x < 0 || x - k > columns ? -1 : x;
  }

  private static int byRemoval(int[] reach, int d, int k, int rows) {
    int x = reachOf(reach, d, k - 1);
    return x < 0 || x + 1 > rows ? -1 : x + 1;
  }

  private static int reachOf(int[] reach, int d, int k) {
    return k < -d || k > d ? -1 : reach[k + d];
  }
}
