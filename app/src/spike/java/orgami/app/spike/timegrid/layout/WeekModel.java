package orgami.app.spike.timegrid.layout;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The entries of the week and their places. Replacing an entry lays out only the days it touches.
 */
public final class WeekModel {
  private final int minimumMinutes;
  private final List<Map<Integer, TimedEntry>> entriesByDay = new ArrayList<>();
  private final List<List<Slot>> slotsByDay = new ArrayList<>();
  private final Map<Integer, Slot> slots = new HashMap<>();

  /**
   * Lays out the entries.
   *
   * @param minimumMinutes shortest displayed extent of an entry
   */
  public WeekModel(int days, Collection<TimedEntry> entries, int minimumMinutes) {
    this.minimumMinutes = minimumMinutes;
    for (int day = 0; day < days; day++) {
      entriesByDay.add(new HashMap<>());
      slotsByDay.add(List.of());
    }
    for (TimedEntry entry : entries) {
      for (Map<Integer, TimedEntry> others : entriesByDay) {
        if (others.containsKey(entry.id())) {
          throw new IllegalArgumentException("Two entries with identifier " + entry.id());
        }
      }
      entriesByDay.get(entry.day()).put(entry.id(), entry);
    }
    for (int day = 0; day < days; day++) {
      place(day);
    }
  }

  /** Number of days. */
  public int days() {
    return slotsByDay.size();
  }

  /** The place of an entry. */
  public Slot slot(int id) {
    Slot slot = slots.get(id);
    if (slot == null) {
      throw new IllegalArgumentException("No entry " + id);
    }
    return slot;
  }

  /** The place of an entry during a drag: another time, the same column. */
  public Slot preview(TimedEntry moved) {
    return slot(moved.id()).with(moved, minimumMinutes);
  }

  /** Replaces the entry that has the same identifier. */
  public void replace(TimedEntry entry) {
    int oldDay = slot(entry.id()).entry().day();
    entriesByDay.get(oldDay).remove(entry.id());
    entriesByDay.get(entry.day()).put(entry.id(), entry);
    place(oldDay);
    if (entry.day() != oldDay) {
      place(entry.day());
    }
  }

  /** Visits the entries displayed between two times, day by day in the order of the layout. */
  public void forEachBetween(double first, double last, Consumer<Slot> action) {
    for (List<Slot> day : slotsByDay) {
      for (Slot slot : day) {
        if (slot.isBetween(first, last)) {
          action.accept(slot);
        }
      }
    }
  }

  private void place(int day) {
    List<Slot> placed = OverlapLayout.place(entriesByDay.get(day).values(), minimumMinutes);
    slotsByDay.set(day, placed);
    placed.forEach(slot -> slots.put(slot.entry().id(), slot));
  }
}
