package orgami.engine.history;

import java.util.List;
import java.util.OptionalInt;
import java.util.stream.IntStream;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * Which entries of two versions of a text are the same entry. An entry is given by its place in
 * {@code Document.allEntries}, and {@link #TOP} is the text before the first headline.
 *
 * <p>Two entries are the same when they have the same {@code ID}, wherever they are; else when they
 * have the same title under the same parent; else when their text is the same or nearly so, or when
 * no other entry that is left has their title; else when only the title changed, in the same turn.
 * Two entries with different identifiers are never the same.
 *
 * <p>Invariants: each entry of either side is in one pair at most; {@link #pairs}, {@link #removed}
 * and {@link #added} together have each entry once; {@code TOP} is paired with {@code TOP}. The
 * work is limited: in two versions with thousands of entries that have nothing in common, an entry
 * that moved and changed may be told as removed and added.
 *
 * <p>Immutable.
 */
public final class EntryPairs {
  /** The text before the first headline; also the parent of the entries that are in no other. */
  public static final int TOP = -1;

  /** Why two entries are the same. */
  public enum Reason {
    /** They are the text before the first headline. */
    TOP,
    /** They have the same identifier. */
    ID,
    /** They have the same title, or the same turn, under the same parent. */
    PLACE,
    /** They have the same text, or nearly, or the same title in different places. */
    TEXT
  }

  /**
   * One entry in both versions.
   *
   * @param earlier its place in the earlier version, or {@link #TOP}
   * @param later its place in the later version, or {@link #TOP}
   */
  public record Pair(int earlier, int later, Reason reason) {}

  private final Side earlier;
  private final Side later;
  private final List<Pair> pairs;
  private final int[] laterOf;
  private final int[] earlierOf;

  /**
   * @param pairs in the order of the later version
   */
  EntryPairs(Side earlier, Side later, List<Pair> pairs) {
    this.earlier = earlier;
    this.later = later;
    this.pairs = List.copyOf(pairs);
    this.laterOf = new int[earlier.count()];
    this.earlierOf = new int[later.count()];
    java.util.Arrays.fill(laterOf, Integer.MIN_VALUE);
    java.util.Arrays.fill(earlierOf, Integer.MIN_VALUE);
    for (Pair pair : pairs) {
      if (pair.earlier() != TOP) {
        laterOf[pair.earlier()] = pair.later();
        earlierOf[pair.later()] = pair.earlier();
      }
    }
  }

  public static EntryPairs between(Document earlier, Document later) {
    return new EntryMatcher(new Side(earlier), new Side(later)).match();
  }

  /** Returns the pairs in the order of the later version, that of {@link #TOP} first. */
  public List<Pair> pairs() {
    return pairs;
  }

  /** Returns the entries that only the earlier version has, in its order. */
  public List<Integer> removed() {
    return IntStream.range(0, laterOf.length).filter(i -> laterOf[i] < TOP).boxed().toList();
  }

  /** Returns the entries that only the later version has, in its order. */
  public List<Integer> added() {
    return IntStream.range(0, earlierOf.length).filter(i -> earlierOf[i] < TOP).boxed().toList();
  }

  /** Returns where an entry of the earlier version is in the later one. */
  public OptionalInt laterOf(int entry) {
    return other(laterOf, entry);
  }

  /** Returns where an entry of the later version was in the earlier one. */
  public OptionalInt earlierOf(int entry) {
    return other(earlierOf, entry);
  }

  private static OptionalInt other(int[] others, int entry) {
    int other = entry == TOP ? TOP : others[entry];
    return other < TOP ? OptionalInt.empty() : OptionalInt.of(other);
  }

  /** Returns the parent of an entry of the earlier version, {@link #TOP} on the first level. */
  public int earlierParent(int entry) {
    return earlier.parent(entry);
  }

  /** Returns the parent of an entry of the later version, {@link #TOP} on the first level. */
  public int laterParent(int entry) {
    return later.parent(entry);
  }

  /** Returns an entry of the earlier version, not {@link #TOP}. */
  public Entry earlierEntry(int entry) {
    return earlier.entry(entry);
  }

  /** Returns an entry of the later version, not {@link #TOP}. */
  public Entry laterEntry(int entry) {
    return later.entry(entry);
  }

  /**
   * Returns the text of an entry of the earlier version without those in it, or that before the
   * first headline.
   */
  public Span earlierText(int entry) {
    return earlier.own(entry);
  }

  /** As {@link #earlierText}, in the later version. */
  public Span laterText(int entry) {
    return later.own(entry);
  }

  Side earlierSide() {
    return earlier;
  }

  Side laterSide() {
    return later;
  }

  /** Describes the sizes only. */
  @Override
  public String toString() {
    return "EntryPairs[pairs="
        + pairs.size()
        + ", removed="
        + removed().size()
        + ", added="
        + added().size()
        + "]";
  }
}
