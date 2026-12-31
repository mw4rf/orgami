package orgami.engine.history;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.edit.WordDiff;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * What changed between two versions of one note: the entries, in the words of Org, and the text,
 * down to words. For display; nothing is written or checked with it.
 *
 * <p>Everything about the text is a range of one of the two texts, in UTF-16 units; no text is made
 * up. Invariant: taking the {@link #added} ranges out of the later text and putting the {@link
 * #removed} passages in their places gives the earlier text, to the character ({@link
 * #earlierText}). Two equal texts give nothing at all.
 *
 * <p>An entry that moved inside the file is one entry with the fact {@link EntryFact.Moved}; its
 * text is a removed passage at the old place and an added range at the new one, and both name the
 * entry.
 *
 * <p>Pure: the same texts give the same result. Immutable.
 */
public final class NoteChanges {
  /**
   * A range of the later text that the earlier one does not have in this place. Not empty.
   *
   * @param move if the text is not new but moved, the place in {@link NoteChanges#entries} of the
   *     entry that moved, or with whose move it went
   */
  public record Added(Span span, OptionalInt move) {}

  /**
   * A passage of the earlier text that the later one does not have in this place. Not empty.
   *
   * @param span where it is in the earlier text
   * @param at the offset of the later text where it stood: before what was added in its place
   * @param move as for {@link Added}: the text is not gone but elsewhere
   */
  public record Removed(Span span, int at, OptionalInt move) {}

  /**
   * The changes in counts.
   *
   * @param tasksDone entries of both versions whose state became a done state
   * @param entriesAdded those in others included, as for {@code entriesRemoved}
   * @param entriesMoved without those that went with them
   * @param datesChanged scheduled dates and deadlines set, changed or removed in entries of both
   *     versions; the date of closing goes with a state and is not counted
   * @param passagesChanged stretches of changed lines in the text of entries of both versions
   */
  public record Summary(
      int tasksDone,
      int entriesAdded,
      int entriesRemoved,
      int entriesMoved,
      int datesChanged,
      int passagesChanged) {}

  private final SourceText earlier;
  private final SourceText later;
  private final EntryPairs pairs;
  private final List<ChangedEntry> entries;
  private final List<Added> added;
  private final List<Removed> removed;
  private final Summary summary;
  private final TodoKeywords keywordsBefore;
  private final TodoKeywords keywordsAfter;

  private NoteChanges(
      SourceText earlier,
      SourceText later,
      EntryPairs pairs,
      List<ChangedEntry> entries,
      Ranges ranges,
      TodoKeywords keywordsBefore,
      TodoKeywords keywordsAfter) {
    this.earlier = earlier;
    this.later = later;
    this.pairs = pairs;
    this.entries = List.copyOf(entries);
    this.added = List.copyOf(ranges.added);
    this.removed = List.copyOf(ranges.removed);
    this.keywordsBefore = keywordsBefore;
    this.keywordsAfter = keywordsAfter;
    this.summary = summarise();
  }

  /**
   * Compares two texts, each read with its own settings.
   *
   * @param path the file that has the texts; it is not opened
   */
  public static NoteChanges between(
      String earlier, String later, SettingsReader settings, Path path) {
    return between(
        settings.read(path, SourceText.of(earlier)), settings.read(path, SourceText.of(later)));
  }

  /** Compares two versions that are already read. */
  public static NoteChanges between(OrgFile earlier, OrgFile later) {
    EntryPairs pairs = EntryPairs.between(earlier.document(), later.document());
    Moves moves = new Moves(pairs);
    Ranges ranges = new Ranges(pairs, moves);
    List<ChangedEntry> entries =
        ranges.entries(EntryComparison.top(earlier.document(), later.document()));
    ranges.compare(entries);
    return new NoteChanges(
        earlier.document().source(),
        later.document().source(),
        pairs,
        entries,
        ranges,
        earlier.settings().keywords(),
        later.settings().keywords());
  }

  private Summary summarise() {
    int done = 0;
    int added = 0;
    int removed = 0;
    int moved = 0;
    int dates = 0;
    int passages = 0;
    for (ChangedEntry entry : entries) {
      switch (entry) {
        case ChangedEntry.Added _ -> added++;
        case ChangedEntry.Removed _ -> removed++;
        case ChangedEntry.Changed changed -> {
          done += isDone(changed) ? 1 : 0;
          for (EntryFact fact : changed.facts()) {
            switch (fact) {
              case EntryFact.Moved _ -> moved++;
              case EntryFact.Planned(PlanningKeyword which, var _, var _) ->
                  dates += which == PlanningKeyword.CLOSED ? 0 : 1;
              case EntryFact.Body(int count) -> passages += count;
              default -> {}
            }
          }
        }
      }
    }
    return new Summary(done, added, removed, moved, dates, passages);
  }

  /** Returns whether the state of an entry became a done state, as {@link #summary} counts it. */
  public boolean isDone(ChangedEntry.Changed entry) {
    return entry
        .fact(EntryFact.State.class)
        .filter(state ->
            state.to().filter(keywordsAfter::isDone).isPresent()
                && state.from().filter(keywordsBefore::isDone).isEmpty())
        .isPresent();
  }

  /** Returns whether the two texts are equal. */
  public boolean isEmpty() {
    return added.isEmpty() && removed.isEmpty();
  }

  /**
   * Returns the entries that changed, in the order of the later text, the removed ones where they
   * stood. An entry of which only the spacing, the ends of the lines or the count of a cookie
   * changed is not here, though {@link #added} and {@link #removed} have the change.
   */
  public List<ChangedEntry> entries() {
    return entries;
  }

  /** Returns what the later text has more, in its order; two ranges never overlap. */
  public List<Added> added() {
    return added;
  }

  /** Returns what the later text has no more, in the order of the earlier one. */
  public List<Removed> removed() {
    return removed;
  }

  public Summary summary() {
    return summary;
  }

  /** Returns which entries are the same in both versions, changed or not. */
  public EntryPairs pairs() {
    return pairs;
  }

  /** Returns the later text, which the entries of {@link EntryPairs#laterEntry} are in. */
  public SourceText later() {
    return later;
  }

  /** Returns the text of a passage. */
  public String text(Removed passage) {
    return earlier.text(passage.span());
  }

  /** Makes the earlier text again from the later one, the added ranges and the removed passages. */
  public String earlierText() {
    StringBuilder text = new StringBuilder(earlier.length());
    int at = 0;
    int next = 0;
    for (Removed passage : removed) {
      while (next < added.size() && added.get(next).span().end() <= passage.at()) {
        text.append(later.text(), at, added.get(next).span().start());
        at = added.get(next++).span().end();
      }
      text.append(later.text(), at, passage.at()).append(text(passage));
      at = passage.at();
    }
    for (Added range : added.subList(next, added.size())) {
      text.append(later.text(), at, range.span().start());
      at = range.span().end();
    }
    return text.append(later.text(), at, later.length()).toString();
  }

  /** Describes the sizes only. */
  @Override
  public String toString() {
    return "NoteChanges[entries="
        + entries.size()
        + ", added="
        + added.size()
        + ", removed="
        + removed.size()
        + "]";
  }

  /** Goes through both texts at once, along the entries that are in place. */
  private static final class Ranges {
    private static final int TOP = EntryPairs.TOP;

    private final EntryPairs pairs;
    private final Side before;
    private final Side after;
    private final Moves moves;
    private final List<Added> added = new ArrayList<>();
    private final List<Removed> removed = new ArrayList<>();

    Ranges(EntryPairs pairs, Moves moves) {
      this.pairs = pairs;
      this.before = pairs.earlierSide();
      this.after = pairs.laterSide();
      this.moves = moves;
    }

    /**
     * An entry that is in place in both versions, and the next one: between them are the entries
     * that are elsewhere in the other version, or not in it.
     */
    private record Stretch(int old, int now, int nextOld, int nextNow) {}

    private List<Stretch> stretches() {
      List<Stretch> stretches = new ArrayList<>();
      int old = TOP;
      int now = TOP;
      for (int next = 0; next < after.count(); next++) {
        if (moves.isInPlace(next)) {
          int nextOld = pairs.earlierOf(next).orElseThrow();
          stretches.add(new Stretch(old, now, nextOld, next));
          old = nextOld;
          now = next;
        }
      }
      stretches.add(new Stretch(old, now, before.count(), after.count()));
      return stretches;
    }

    /**
     * @param top what changed before the first headline
     */
    List<ChangedEntry> entries(List<EntryFact> top) {
      EntryComparison comparison = new EntryComparison(pairs, moves);
      List<ChangedEntry> entries = new ArrayList<>();
      if (!top.isEmpty()) {
        entries.add(new ChangedEntry.Changed(TOP, TOP, new Span(0, 0), top));
      }
      for (Stretch stretch : stretches()) {
        if (stretch.now() != TOP) {
          addChanged(entries, comparison, stretch.old(), stretch.now());
        }
        for (int old = stretch.old() + 1; old < stretch.nextOld(); old++) {
          if (pairs.laterOf(old).isEmpty()) {
            entries.add(
                new ChangedEntry.Removed(
                    old, heading(before, old), before.own(old), after.own(stretch.now()).end()));
          }
        }
        for (int now = stretch.now() + 1; now < stretch.nextNow(); now++) {
          OptionalInt old = pairs.earlierOf(now);
          if (old.isPresent()) {
            addChanged(entries, comparison, old.getAsInt(), now);
          } else {
            entries.add(new ChangedEntry.Added(now, heading(after, now)));
          }
        }
      }
      return entries;
    }

    private void addChanged(
        List<ChangedEntry> entries, EntryComparison comparison, int old, int now) {
      List<EntryFact> facts = comparison.facts(now);
      if (!facts.isEmpty()) {
        entries.add(new ChangedEntry.Changed(old, now, heading(after, now), facts));
      }
    }

    private static Span heading(Side side, int entry) {
      SourceText source = side.source();
      int start = side.own(entry).start();
      return new Span(start, source.lineContentEnd(source.positionAt(start).line()));
    }

    /** Fills {@link #added} and {@link #removed}. */
    void compare(List<ChangedEntry> entries) {
      int[] moved = moved(entries);
      for (Stretch stretch : stretches()) {
        compare(stretch.old(), stretch.now());
        int at = after.own(stretch.now()).end();
        for (int old = stretch.old() + 1; old < stretch.nextOld(); old++) {
          OptionalInt now = pairs.laterOf(old);
          removed.add(
              new Removed(
                  before.own(old),
                  at,
                  now.isPresent() ? OptionalInt.of(moved[now.getAsInt()]) : OptionalInt.empty()));
        }
        for (int now = stretch.now() + 1; now < stretch.nextNow(); now++) {
          added.add(
              new Added(
                  after.own(now),
                  pairs.earlierOf(now).isPresent()
                      ? OptionalInt.of(moved[now])
                      : OptionalInt.empty()));
        }
      }
    }

    /** Returns for each entry of the later version that is not in place with which one it moved. */
    private int[] moved(List<ChangedEntry> entries) {
      int[] moved = new int[after.count()];
      Arrays.fill(moved, -1);
      for (int i = 0; i < entries.size(); i++) {
        if (entries.get(i) instanceof ChangedEntry.Changed(var _, int now, var _, var _)
            && now != TOP
            && moves.isMoved(now)) {
          moved[now] = i;
        }
      }
      for (int now = 0; now < moved.length; now++) {
        if (!moves.isInPlace(now) && moved[now] < 0 && pairs.earlierOf(now).isPresent()) {
          moved[now] = moved[after.parent(now)];
        }
      }
      return moved;
    }

    /** Compares the text of an entry in place: its heading with the heading, the rest apart. */
    private void compare(int old, int now) {
      Span oldText = before.own(old);
      Span newText = after.own(now);
      if (now == TOP) {
        compare(oldText, newText);
        return;
      }
      int oldHeading = before.entry(old).headline().span().end();
      int newHeading = after.entry(now).headline().span().end();
      compare(new Span(oldText.start(), oldHeading), new Span(newText.start(), newHeading));
      compare(new Span(oldHeading, oldText.end()), new Span(newHeading, newText.end()));
    }

    private void compare(Span old, Span now) {
      for (WordDiff.Change change :
          WordDiff.between(before.source(), old, after.source(), now).changes()) {
        if (!change.before().isEmpty()) {
          removed.add(new Removed(change.before(), change.after().start(), OptionalInt.empty()));
        }
        if (!change.after().isEmpty()) {
          added.add(new Added(change.after(), OptionalInt.empty()));
        }
      }
    }
  }
}
