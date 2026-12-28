package orgami.app.spike.timegrid.layout;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * Places the entries of one day side by side when they overlap.
 *
 * <p>Entries are taken by start, then longest first, then by identifier, and each goes to the first
 * free column. A group is a maximal run of entries linked by overlaps; all its entries share the
 * same number of columns, which is the largest number of simultaneous entries. The result depends
 * only on the set of entries, not on their order.
 *
 * <p>Overlaps are those of the displayed extents, so two short entries drawn over each other are
 * separated even when their times are not.
 */
public final class OverlapLayout {
  private static final Comparator<Slot> ORDER =
      Comparator.comparingInt(Slot::from)
          .thenComparing(Comparator.comparingInt(Slot::to).reversed())
          .thenComparingInt(slot -> slot.entry().id());

  private OverlapLayout() {}

  /** Returns one slot per entry, ordered by displayed start. */
  public static List<Slot> place(Collection<TimedEntry> dayEntries, int minimumMinutes) {
    if (minimumMinutes < 1 || minimumMinutes > TimedEntry.DAY_MINUTES) {
      throw new IllegalArgumentException("minimum " + minimumMinutes);
    }
    List<Slot> ordered =
        dayEntries.stream()
            .map(entry -> Slot.of(entry, 0, 1, minimumMinutes))
            .sorted(ORDER)
            .toList();

    List<Slot> placed = new ArrayList<>(ordered.size());
    List<Slot> group = new ArrayList<>();
    List<Integer> columnEnds = new ArrayList<>();
    int groupEnd = 0;
    for (Slot slot : ordered) {
      if (slot.from() >= groupEnd) {
        close(group, columnEnds.size(), placed);
        columnEnds.clear();
      }
      int column = 0;
      while (column < columnEnds.size() && columnEnds.get(column) > slot.from()) {
        column++;
      }
      if (column == columnEnds.size()) {
        columnEnds.add(slot.to());
      } else {
        columnEnds.set(column, slot.to());
      }
      group.add(new Slot(slot.entry(), slot.from(), slot.to(), column, 1));
      groupEnd = Math.max(groupEnd, slot.to());
    }
    close(group, columnEnds.size(), placed);
    return List.copyOf(placed);
  }

  private static void close(List<Slot> group, int columns, List<Slot> placed) {
    for (Slot slot : group) {
      placed.add(new Slot(slot.entry(), slot.from(), slot.to(), slot.column(), columns));
    }
    group.clear();
  }
}
