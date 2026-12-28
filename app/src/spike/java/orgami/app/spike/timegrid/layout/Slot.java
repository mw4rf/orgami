package orgami.app.spike.timegrid.layout;

/**
 * The place of an entry in its day.
 *
 * <p>The displayed extent, {@code from} to {@code to} in minutes, is the time of the entry
 * lengthened to a minimum so that a short entry stays visible. It never leaves the day.
 *
 * @param column column inside the group of overlapping entries, from 0
 * @param columns number of columns of that group
 */
public record Slot(TimedEntry entry, int from, int to, int column, int columns) {
  /** Computes the displayed extent of an entry. */
  static Slot of(TimedEntry entry, int column, int columns, int minimumMinutes) {
    // Close to midnight there is no room below, so the extent grows upwards.
    int from = Math.min(entry.start(), TimedEntry.DAY_MINUTES - minimumMinutes);
    int to = Math.max(entry.end(), from + minimumMinutes);
    return new Slot(entry, from, to, column, columns);
  }

  /** The slot of the same entry at another time, in the same column. */
  Slot with(TimedEntry moved, int minimumMinutes) {
    return of(moved, column, columns, minimumMinutes);
  }

  /** Whether the extent has a part between two times, in minutes. Bounds that touch do not. */
  public boolean isBetween(double first, double last) {
    return from < last && to > first;
  }
}
