package orgami.engine.history;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.IntToLongFunction;
import orgami.engine.history.EntryPairs.Pair;

/**
 * Which entries of two versions stayed in place, and which moved. Those in place are in the same
 * order in both texts, so that the rest of both texts can be told as removed and added around them.
 *
 * <p>Under one parent as few entries as possible are said to have moved. An entry whose parent is
 * another one has moved if its text is elsewhere: when only the headings around it changed, it did
 * not. Entries are given by their place in the later version.
 */
final class Moves {
  private static final int TOP = EntryPairs.TOP;

  /** So that the length of the text only decides between equal numbers of entries. */
  private static final long ONE = 1L << 32;

  private final EntryPairs pairs;
  private final Side earlier;
  private final Side later;

  /** Whether an entry kept its place among those under its parent, which is the same. */
  private final boolean[] settled;

  private final boolean[] inPlace;

  Moves(EntryPairs pairs) {
    this.pairs = pairs;
    this.earlier = pairs.earlierSide();
    this.later = pairs.laterSide();
    this.settled = new boolean[later.count()];
    this.inPlace = new boolean[later.count()];
    for (Pair pair : pairs.pairs()) {
      settle(pair);
    }
    fillGaps(steady());
  }

  boolean isInPlace(int entry) {
    return entry == TOP || inPlace[entry];
  }

  /** Whether an entry is said to have moved: not when it only went with its parent. */
  boolean isMoved(int entry) {
    return !isInPlace(entry) && !(settled[entry] && !isInPlace(later.parent(entry)));
  }

  /** Whether an entry kept its place among those under its parent, which is the same one. */
  boolean isSettled(int entry) {
    return entry == TOP || settled[entry];
  }

  /** Whether both versions of an entry are under the same parent. */
  boolean hasSameParent(int entry) {
    int above = earlier.parent(pairs.earlierOf(entry).orElseThrow());
    return pairs.laterOf(above).equals(java.util.OptionalInt.of(later.parent(entry)));
  }

  /** Orders the entries that are under a parent in both versions. */
  private void settle(Pair parent) {
    List<Integer> children =
        later.children(parent.later()).stream()
            .filter(child ->
                pairs.earlierOf(child).isPresent()
                    && earlier.parent(pairs.earlierOf(child).getAsInt()) == parent.earlier())
            .toList();
    longest(children, child -> ONE + later.entry(child).span().length())
        .forEach(child -> settled[child] = true);
  }

  /** Marks the entries that kept their place, as all those above them did, and returns them. */
  private List<Integer> steady() {
    List<Integer> steady = new ArrayList<>();
    for (int i = 0; i < settled.length; i++) {
      if (settled[i] && isInPlace(later.parent(i))) {
        inPlace[i] = true;
        steady.add(i);
      }
    }
    return steady;
  }

  /** Marks the others that are between the same two of these in both versions, in one order. */
  private void fillGaps(List<Integer> steady) {
    List<Integer> bounds = new ArrayList<>(steady);
    bounds.add(later.count());
    int next = 0;
    for (int bound : bounds) {
      int start = next == 0 ? TOP : earlierOf(bounds.get(next - 1));
      int end = bound == later.count() ? earlier.count() : earlierOf(bound);
      List<Integer> between = new ArrayList<>();
      for (int i = next == 0 ? 0 : bounds.get(next - 1) + 1; i < bound; i++) {
        if (pairs.earlierOf(i).isPresent() && start < earlierOf(i) && earlierOf(i) < end) {
          between.add(i);
        }
      }
      longest(between, entry -> 1 + later.own(entry).length())
          .forEach(entry -> inPlace[entry] = true);
      next++;
    }
  }

  private int earlierOf(int entry) {
    return pairs.earlierOf(entry).orElseThrow();
  }

  /** Returns the heaviest of the lists of these entries that are in one order in both versions. */
  private List<Integer> longest(List<Integer> entries, IntToLongFunction weight) {
    int count = entries.size();
    boolean ordered = true;
    for (int i = 1; i < count && ordered; i++) {
      ordered = earlierOf(entries.get(i - 1)) < earlierOf(entries.get(i));
    }
    if (ordered) {
      return entries;
    }
    List<Integer> sorted = entries.stream().map(this::earlierOf).sorted().toList();
    long[] weights = new long[count];
    int[] before = new int[count];
    // A tree of prefixes: the heaviest list that ends at one of the first ranks.
    int[] best = new int[count + 1];
    java.util.Arrays.fill(best, -1);
    int heaviest = -1;
    for (int i = 0; i < count; i++) {
      int rank = Collections.binarySearch(sorted, earlierOf(entries.get(i)));
      before[i] = -1;
      for (int at = rank; at > 0; at -= at & -at) {
        before[i] = heavier(weights, before[i], best[at]);
      }
      weights[i] = weight.applyAsLong(entries.get(i)) + (before[i] < 0 ? 0 : weights[before[i]]);
      for (int at = rank + 1; at <= count; at += at & -at) {
        best[at] = heavier(weights, best[at], i);
      }
      heaviest = heavier(weights, heaviest, i);
    }
    List<Integer> found = new ArrayList<>();
    for (int i = heaviest; i >= 0; i = before[i]) {
      found.addFirst(entries.get(i));
    }
    return found;
  }

  private static int heavier(long[] weights, int one, int other) {
    return one < 0 || other >= 0 && weights[other] > weights[one] ? other : one;
  }
}
