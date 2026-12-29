package orgami.app.model;

import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import orgami.app.model.ListItem.EntryRow;
import orgami.engine.index.EntryInfo;

/**
 * The selected rows of a list, by place. Immutable; every method that changes it returns another
 * one.
 *
 * @param anchor where a range starts, or -1
 * @param lead the row that has the focus, where a range ends, or -1
 */
public record Selection(BitSet rows, int anchor, int lead) {
  public static final Selection NONE = new Selection(new BitSet(), -1, -1);

  public Selection {
    rows = (BitSet) rows.clone();
  }

  /** Returns a copy. */
  @Override
  public BitSet rows() {
    return (BitSet) rows.clone();
  }

  public boolean contains(int index) {
    return rows.get(index);
  }

  public int size() {
    return rows.cardinality();
  }

  public static Selection only(int index) {
    BitSet one = new BitSet();
    one.set(index);
    return new Selection(one, index, index);
  }

  /** Adds a row or takes it away, and makes it the start of the next range. */
  public Selection toggle(int index) {
    BitSet changed = rows();
    changed.flip(index);
    return new Selection(changed, index, index);
  }

  /** Selects from the anchor to a row, titles left out, and nothing else. */
  public Selection extendTo(int index, AgendaList list) {
    if (anchor < 0) {
      return only(index);
    }
    BitSet range = new BitSet();
    for (int i = Math.min(anchor, index); i <= Math.max(anchor, index); i++) {
      range.set(i, list.isRow(i));
    }
    return new Selection(range, anchor, index);
  }

  /** Selects every row; the focus stays where it is. */
  public Selection all(AgendaList list) {
    int first = list.nextRow(0, 1);
    if (first < 0) {
      return NONE;
    }
    Selection every = only(first).extendTo(list.nextRow(list.size() - 1, -1), list);
    return new Selection(every.rows, first, lead < 0 ? first : lead);
  }

  /**
   * Returns what the selection becomes in another list: the first row of each selected entry that
   * is still there.
   *
   * @param matches says what the entries of the first list are in the second one
   */
  public Selection movedTo(AgendaList from, AgendaList to, EntryMatches matches) {
    if (rows.isEmpty()) {
      return NONE;
    }
    Map<EntryInfo, Integer> wanted = new IdentityHashMap<>();
    rows.stream()
        .mapToObj(from.items()::get)
        .forEach(item ->
            matches.now(((EntryRow) item).entry()).ifPresent(entry -> wanted.put(entry, -1)));
    BitSet found = new BitSet();
    for (int i = 0; i < to.size(); i++) {
      if (to.items().get(i) instanceof EntryRow row
          && Integer.valueOf(-1).equals(wanted.get(row.entry()))) {
        wanted.put(row.entry(), i);
        found.set(i);
      }
    }
    int focus =
        from.isRow(lead)
            ? matches
                .now(((EntryRow) from.items().get(lead)).entry())
                .map(entry -> wanted.getOrDefault(entry, -1))
                .orElse(-1)
            : -1;
    return new Selection(found, focus, focus);
  }

  /**
   * An entry that is about to go away with those it contains, and the one that takes its place: the
   * next that stays, else the last one before it.
   */
  public record Leaving(EntryInfo entry, Optional<EntryInfo> next) {
    /** Returns nothing unless one entry is selected. */
    public static Optional<Leaving> of(Selection selection, AgendaList list) {
      if (selection.size() != 1) {
        return Optional.empty();
      }
      int row = selection.rows.nextSetBit(0);
      EntryInfo entry = ((EntryRow) list.items().get(row)).entry();
      return Optional.of(
          new Leaving(entry, stays(entry, list, row, 1).or(() -> stays(entry, list, row, -1))));
    }

    private static Optional<EntryInfo> stays(EntryInfo entry, AgendaList list, int row, int step) {
      for (int i = list.nextRow(row, step); i >= 0; i = list.nextRow(i + step, step)) {
        EntryInfo other = ((EntryRow) list.items().get(i)).entry();
        if (!isWithin(other, entry)) {
          return Optional.of(other);
        }
      }
      return Optional.empty();
    }

    private static boolean isWithin(EntryInfo entry, EntryInfo container) {
      for (Optional<EntryInfo> at = Optional.of(entry); at.isPresent(); at = at.get().parent()) {
        if (at.get() == container) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns the selection in another list once the file of the entry was read again; nothing
     * before that, or if something else was selected since.
     */
    public Optional<Selection> replaced(
        Selection selection, AgendaList from, AgendaList to, EntryMatches matches) {
      if (selection.size() != 1
          || selection.in(from).getFirst().entry() != entry
          || matches.now(entry).filter(now -> now == entry).isPresent()) {
        return Optional.empty();
      }
      Optional<EntryInfo> now = next.flatMap(matches::now);
      for (int i = 0; i < to.size() && now.isPresent(); i++) {
        if (to.items().get(i) instanceof EntryRow row && row.entry() == now.get()) {
          return Optional.of(only(i));
        }
      }
      // It is not in this list any more: what stands at the same height is as good.
      int same = Math.min(selection.rows.nextSetBit(0), to.size() - 1);
      int row = to.nextRow(same, 1) >= 0 ? to.nextRow(same, 1) : to.nextRow(same, -1);
      return Optional.of(row < 0 ? NONE : only(row));
    }

    /** Describes nothing of the content (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Leaving[" + (next.isPresent() ? "with" : "without") + " next]";
    }
  }

  /** Returns the selected rows, from the top. */
  public List<EntryRow> in(AgendaList list) {
    return rows.stream().mapToObj(list.items()::get).map(EntryRow.class::cast).toList();
  }
}
