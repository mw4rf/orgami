package orgami.app.model;

import java.util.BitSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.write.StructureChanges;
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
   * The selected entries, which are about to go away with those they contain, and the one that
   * takes their place: the next that stays, else the last one before them.
   *
   * @param waiting those whose files were not read again yet
   * @param row the first selected row
   * @param expected what is selected as long as the user selects nothing else
   */
  public record Leaving(
      List<EntryInfo> waiting, Optional<EntryInfo> next, int row, Selection expected) {
    /**
     * What a list shows once it has changed.
     *
     * @param then empty once the files of all the entries were read again, or if something else was
     *     selected since
     */
    public record Step(Selection selection, Optional<Leaving> then) {}

    /** Returns nothing if nothing is selected. */
    public static Optional<Leaving> of(Selection selection, AgendaList list) {
      if (selection.rows.isEmpty()) {
        return Optional.empty();
      }
      Set<EntryInfo> entries = Collections.newSetFromMap(new IdentityHashMap<>());
      selection.in(list).forEach(row -> entries.add(row.entry()));
      int last = selection.rows.length() - 1;
      return Optional.of(
          new Leaving(
              List.copyOf(entries),
              stays(entries, list, last, 1).or(() -> stays(entries, list, last, -1)),
              selection.rows.nextSetBit(0),
              selection));
    }

    private static Optional<EntryInfo> stays(
        Set<EntryInfo> entries, AgendaList list, int row, int step) {
      for (int i = list.nextRow(row, step); i >= 0; i = list.nextRow(i + step, step)) {
        EntryInfo other = ((EntryRow) list.items().get(i)).entry();
        if (!StructureChanges.isWithin(Optional.of(other), entries)) {
          return Optional.of(other);
        }
      }
      return Optional.empty();
    }

    /**
     * Follows a change of the list.
     *
     * @param selection what was selected in the list before
     * @param moved what the same entries are in the new list
     */
    public Step follow(Selection selection, Selection moved, AgendaList to, EntryMatches matches) {
      if (!selection.equals(expected)) {
        return new Step(moved, Optional.empty());
      }
      Optional<EntryInfo> now = next.flatMap(matches::now);
      // Until its file is read again, an entry is where it was.
      List<EntryInfo> left =
          waiting.stream()
              .filter(entry -> matches.now(entry).filter(same -> same == entry).isPresent())
              .toList();
      if (!left.isEmpty()) {
        return new Step(moved, Optional.of(new Leaving(left, now, row, moved)));
      }
      for (int i = 0; i < to.size() && now.isPresent(); i++) {
        if (to.items().get(i) instanceof EntryRow other && other.entry() == now.get()) {
          return new Step(only(i), Optional.empty());
        }
      }
      // It is not in this list any more: what stands at the same height is as good.
      int same = Math.min(row, to.size() - 1);
      int near = to.nextRow(same, 1) >= 0 ? to.nextRow(same, 1) : to.nextRow(same, -1);
      return new Step(near < 0 ? NONE : only(near), Optional.empty());
    }

    /** Describes nothing of the content (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Leaving[" + waiting.size() + (next.isPresent() ? ", with" : ", without") + " next]";
    }
  }

  /** Returns the selected rows, from the top. */
  public List<EntryRow> in(AgendaList list) {
    return rows.stream().mapToObj(list.items()::get).map(EntryRow.class::cast).toList();
  }
}
