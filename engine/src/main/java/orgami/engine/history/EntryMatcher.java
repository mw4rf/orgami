package orgami.engine.history;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import orgami.engine.history.EntryPairs.Pair;
import orgami.engine.history.EntryPairs.Reason;

/** Makes {@link EntryPairs}. Used once. */
final class EntryMatcher {
  private static final int TOP = EntryPairs.TOP;
  private static final int NONE = Integer.MIN_VALUE;

  /** How many comparisons of words there are at most. */
  private static final long MOST_WORK = 8_000_000;

  /** How many entries of one side times how many of the other are compared at most. */
  private static final long MOST_CANDIDATES = 1_000_000;

  /** The share of words in common from which two entries under one parent are the same. */
  private static final double NEAR = 0.5;

  /** The same for two entries anywhere. */
  private static final double NEAR_ELSEWHERE = 0.6;

  /** With fewer words the text of an entry says little. */
  private static final int FEW_WORDS = 4;

  /** Two entries that may be the same. */
  private record Candidate(int earlier, int later, double score) {}

  private final Side earlier;
  private final Side later;
  private final int[] laterOf;
  private final int[] earlierOf;
  private final Reason[] reasons;

  /** The pairs whose children were not looked at yet. */
  private final Deque<Pair> open = new ArrayDeque<>();

  private long work;

  EntryMatcher(Side earlier, Side later) {
    this.earlier = earlier;
    this.later = later;
    this.laterOf = new int[earlier.count()];
    this.earlierOf = new int[later.count()];
    this.reasons = new Reason[later.count()];
    Arrays.fill(laterOf, NONE);
    Arrays.fill(earlierOf, NONE);
  }

  EntryPairs match() {
    byIdentifier();
    open.addFirst(new Pair(TOP, TOP, Reason.TOP));
    byPlace();
    byEqualText(FEW_WORDS);
    while (byNearText(FEW_WORDS)) {
      byPlace();
    }
    // A short entry may be there often: only now, when those with more to say have theirs.
    byEqualText(0);
    byTitle();
    while (byNearText(0) || byTurn()) {
      byPlace();
    }
    List<Pair> pairs = new ArrayList<>();
    pairs.add(new Pair(TOP, TOP, Reason.TOP));
    for (int i = 0; i < earlierOf.length; i++) {
      if (earlierOf[i] != NONE) {
        pairs.add(new Pair(earlierOf[i], i, reasons[i]));
      }
    }
    return new EntryPairs(earlier, later, pairs);
  }

  private void pair(int old, int now, Reason reason) {
    laterOf[old] = now;
    earlierOf[now] = old;
    reasons[now] = reason;
    open.addLast(new Pair(old, now, reason));
  }

  private boolean isFree(int old, int now) {
    return laterOf[old] == NONE && earlierOf[now] == NONE;
  }

  /** Whether nothing forbids that two entries are the same. */
  private boolean canBe(int old, int now) {
    Optional<String> id = earlier.id(old);
    return isFree(old, now)
        && (id.isEmpty() || later.id(now).isEmpty() || id.equals(later.id(now)));
  }

  private void byIdentifier() {
    Map<String, List<Integer>> nows = groups(freeLater(), entry -> later.id(entry).orElse(""));
    groups(freeEarlier(), entry -> earlier.id(entry).orElse(""))
        .forEach((id, olds) -> {
          if (!id.isEmpty() && nows.containsKey(id)) {
            same(olds, nows.get(id), Reason.ID);
          }
        });
  }

  /** Pairs the children of the entries that are paired, and theirs, by title. */
  private void byPlace() {
    while (!open.isEmpty()) {
      Pair parents = open.removeFirst();
      List<Integer> olds = free(laterOf, earlier.children(parents.earlier()));
      List<Integer> nows = free(earlierOf, later.children(parents.later()));
      if (!olds.isEmpty() && !nows.isEmpty()) {
        Map<String, List<Integer>> named = groups(nows, later::name);
        groups(olds, earlier::name)
            .forEach(
                (name, group) -> same(group, named.getOrDefault(name, List.of()), Reason.PLACE));
      }
    }
  }

  /** Pairs entries that have what makes them the same; which with which, the text says. */
  private void same(List<Integer> olds, List<Integer> nows, Reason reason) {
    if (olds.isEmpty() || nows.isEmpty()) {
      return;
    }
    if (olds.size() > 1 || nows.size() > 1) {
      equalEnds(olds, nows, reason);
      equal(olds, nows, reason);
    }
    List<Integer> freeOlds = free(laterOf, olds);
    List<Integer> freeNows = free(earlierOf, nows);
    if (freeOlds.size() > 1 || freeNows.size() > 1) {
      accept(
          candidates(freeOlds, freeNows, (old, now) -> similarity(old, now)), //
          reason);
    }
    // Alone, or too many to compare: in their order.
    int first = 0;
    for (int old : freeOlds) {
      while (first < freeNows.size() && earlierOf[freeNows.get(first)] != NONE) {
        first++;
      }
      for (int i = first; i < freeNows.size() && laterOf[old] == NONE; i++) {
        if (canBe(old, freeNows.get(i))) {
          pair(old, freeNows.get(i), reason);
        }
      }
    }
  }

  /**
   * Pairs what is the same from the first one on and from the last one back. Of several entries
   * that are equal to the letter, the one that changed is then the one in its turn.
   */
  private void equalEnds(List<Integer> olds, List<Integer> nows, Reason reason) {
    int most = Math.min(olds.size(), nows.size());
    int start = 0;
    while (start < most && pairIfEqual(olds.get(start), nows.get(start), reason)) {
      start++;
    }
    for (int back = 1;
        back <= most - start
            && pairIfEqual(olds.get(olds.size() - back), nows.get(nows.size() - back), reason);
        back++) {}
  }

  private boolean pairIfEqual(int old, int now, Reason reason) {
    if (!canBe(old, now) || !earlier.subtree(old).equals(later.subtree(now))) {
      return false;
    }
    pair(old, now, reason);
    return true;
  }

  /** Pairs what has the same text, in order. */
  private void equal(List<Integer> olds, List<Integer> nows, Reason reason) {
    Map<String, Deque<Integer>> texts = new HashMap<>();
    groups(nows, later::subtree).forEach((text, all) -> texts.put(text, new ArrayDeque<>(all)));
    for (int old : olds) {
      if (laterOf[old] != NONE) {
        continue;
      }
      Deque<Integer> equal = texts.getOrDefault(earlier.subtree(old), new ArrayDeque<>());
      while (!equal.isEmpty() && laterOf[old] == NONE) {
        int now = equal.removeFirst();
        if (canBe(old, now)) {
          pair(old, now, reason);
        }
      }
      if (reason == Reason.TEXT) {
        byPlace();
      }
    }
  }

  /**
   * @param words how many words the text of an entry has at least
   */
  private void byEqualText(int words) {
    List<Integer> olds = withWords(earlier, freeEarlier(), words);
    List<Integer> nows = withWords(later, freeLater(), words);
    if (!olds.isEmpty() && !nows.isEmpty()) {
      equal(olds, nows, Reason.TEXT);
    }
  }

  /** Pairs what has a title that no other has among those left, unless the texts are others. */
  private void byTitle() {
    Map<String, List<Integer>> nows = groups(freeLater(), later::name);
    groups(freeEarlier(), earlier::name)
        .forEach((name, olds) -> {
          List<Integer> named = nows.getOrDefault(name, List.of());
          if (!name.isEmpty() && olds.size() == 1 && named.size() == 1) {
            int old = olds.getFirst();
            int now = named.getFirst();
            if (canBe(old, now) && (!isTelling(old, now) || similarity(old, now) >= NEAR)) {
              pair(old, now, Reason.TEXT);
            }
          }
        });
    byPlace();
  }

  /**
   * @param words how many words the texts of two entries have at least to be compared
   */
  private boolean byNearText(int words) {
    return accept(
        candidates(
            withWords(earlier, freeEarlier(), words),
            withWords(later, freeLater(), words),
            this::nearness),
        Reason.TEXT);
  }

  private static List<Integer> withWords(Side side, List<Integer> entries, int words) {
    return entries.stream().filter(entry -> side.bodyWords(entry).length >= words).toList();
  }

  /** Whether the texts of two entries, without their titles, say which entries they are. */
  private boolean isTelling(int old, int now) {
    return Math.min(earlier.bodyWords(old).length, later.bodyWords(now).length) >= FEW_WORDS;
  }

  /** The share of common words of two entries that may be the same; negative if it is too low. */
  private double nearness(int old, int now) {
    boolean near = isUnderSameParent(old, now);
    boolean telling = isTelling(old, now);
    if (!near && !telling) {
      return -1;
    }
    double all = similarity(old, now);
    double score =
        telling
            ? Math.max(all, similarity(earlier.bodyWords(old), later.bodyWords(now), 0, 0))
            : all;
    return score >= (near ? NEAR : NEAR_ELSEWHERE) ? score : -1;
  }

  /** The share of the words of two entries that both have. */
  private double similarity(int old, int now) {
    int[] oldTitle = earlier.titleWords(old);
    int[] nowTitle = later.titleWords(now);
    int titles = common(oldTitle, nowTitle);
    return similarity(
        earlier.bodyWords(old), later.bodyWords(now), titles, oldTitle.length + nowTitle.length);
  }

  private double similarity(int[] old, int[] now, int common, int all) {
    int sum = old.length + now.length + all;
    return sum == 0 ? 0 : 2.0 * (common + common(old, now)) / sum;
  }

  /** Counts what two sorted lists have in common. */
  private int common(int[] old, int[] now) {
    int count = 0;
    int i = 0;
    int j = 0;
    while (i < old.length && j < now.length) {
      if (old[i] == now[j]) {
        count++;
        i++;
        j++;
      } else if (old[i] < now[j]) {
        i++;
      } else {
        j++;
      }
    }
    work += i + j + 1;
    return count;
  }

  private boolean isUnderSameParent(int old, int now) {
    int above = earlier.parent(old);
    return (above == TOP ? TOP : laterOf[above]) == later.parent(now);
  }

  private interface Score {
    /** Returns how much two entries are the same; negative if they are not. */
    double of(int old, int now);
  }

  /** Returns what may be paired; nothing if there is too much to compare. */
  private List<Candidate> candidates(List<Integer> olds, List<Integer> nows, Score score) {
    List<Candidate> found = new ArrayList<>();
    if ((long) olds.size() * nows.size() > MOST_CANDIDATES) {
      return found;
    }
    for (int old : olds) {
      for (int now : nows) {
        if (work > MOST_WORK) {
          return List.of();
        }
        double value = canBe(old, now) ? score.of(old, now) : -1;
        if (value >= 0) {
          found.add(new Candidate(old, now, value));
        }
      }
    }
    return found;
  }

  /** Pairs the best first; of equal ones, those nearest to each other. */
  private boolean accept(List<Candidate> candidates, Reason reason) {
    boolean paired = false;
    for (Candidate best :
        candidates.stream()
            .sorted(
                Comparator.comparingDouble(Candidate::score)
                    .reversed()
                    .thenComparingInt(one -> Math.abs(one.later() - one.earlier()))
                    .thenComparingInt(Candidate::earlier)
                    .thenComparingInt(Candidate::later))
            .toList()) {
      if (isFree(best.earlier(), best.later())) {
        pair(best.earlier(), best.later(), reason);
        paired = true;
      }
    }
    return paired;
  }

  /** Pairs an entry with the one that is alone in its turn and differs by its title only. */
  private boolean byTurn() {
    boolean paired = false;
    for (int parent = TOP; parent < earlier.count(); parent++) {
      int now = parent == TOP ? TOP : laterOf[parent];
      if (now != NONE) {
        paired |= byTurn(earlier.children(parent), later.children(now));
      }
    }
    return paired;
  }

  private boolean byTurn(List<Integer> olds, List<Integer> nows) {
    boolean paired = false;
    for (int i = 0; i < olds.size(); i++) {
      int old = olds.get(i);
      if (laterOf[old] != NONE) {
        continue;
      }
      int before = i == 0 ? -1 : nows.indexOf(laterOf[olds.get(i - 1)]);
      if (i > 0 && before < 0 || before + 1 >= nows.size()) {
        continue;
      }
      int now = nows.get(before + 1);
      boolean last = i + 1 == olds.size();
      boolean sameNext =
          last
              ? before + 2 == nows.size()
              : before + 2 < nows.size() && nows.get(before + 2) == laterOf[olds.get(i + 1)];
      if (sameNext
          && canBe(old, now)
          && earlier.subtreeWithoutTitle(old).equals(later.subtreeWithoutTitle(now))) {
        pair(old, now, Reason.PLACE);
        paired = true;
      }
    }
    return paired;
  }

  private List<Integer> freeEarlier() {
    return IntStream.range(0, laterOf.length).filter(i -> laterOf[i] == NONE).boxed().toList();
  }

  private List<Integer> freeLater() {
    return IntStream.range(0, earlierOf.length).filter(i -> earlierOf[i] == NONE).boxed().toList();
  }

  private static List<Integer> free(int[] others, List<Integer> entries) {
    return entries.stream().filter(entry -> others[entry] == NONE).toList();
  }

  private static Map<String, List<Integer>> groups(List<Integer> entries, IntFunction<String> key) {
    Map<String, List<Integer>> groups = LinkedHashMap.newLinkedHashMap(entries.size());
    entries.forEach(
        entry -> groups.computeIfAbsent(key.apply(entry), _ -> new ArrayList<>()).add(entry));
    return groups;
  }
}
