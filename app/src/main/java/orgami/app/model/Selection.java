package orgami.app.model;

import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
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
   * Returns what the selection becomes in another list made from the same files: the first row of
   * each selected entry. An entry read again from its file is another one here, so nothing is
   * selected by mistake; recognising it takes more than its place (M5-T03).
   */
  public Selection movedTo(AgendaList from, AgendaList to) {
    if (rows.isEmpty()) {
      return NONE;
    }
    Map<EntryInfo, Integer> wanted = new IdentityHashMap<>();
    rows.stream()
        .mapToObj(from.items()::get)
        .forEach(item -> wanted.put(((EntryRow) item).entry(), -1));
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
            ? wanted.getOrDefault(((EntryRow) from.items().get(lead)).entry(), -1)
            : -1;
    return new Selection(found, focus, focus);
  }

  /** Returns the selected rows, from the top. */
  public List<EntryRow> in(AgendaList list) {
    return rows.stream().mapToObj(list.items()::get).map(EntryRow.class::cast).toList();
  }
}
