package orgami.app.spike.timegrid.layout;

/**
 * What a drag does to an entry.
 *
 * <p>The distance is snapped, not the resulting time: an entry that starts at 10:05 moves to 10:20,
 * and a drag shorter than half a step changes nothing.
 */
public enum EntryDrag {
  /** Moves the entry, its length unchanged. It stops at the bounds of the day. */
  MOVE {
    @Override
    TimedEntry apply(TimedEntry entry, int day, int minutes, int shortest) {
      int start = Math.clamp(entry.start() + minutes, 0, TimedEntry.DAY_MINUTES - entry.length());
      return entry.at(day, start, start + entry.length());
    }
  },

  /** Moves the start; the end and the day stay. */
  RESIZE_START {
    @Override
    TimedEntry apply(TimedEntry entry, int day, int minutes, int shortest) {
      int start = Math.clamp(entry.start() + minutes, 0, entry.end() - shortest);
      return entry.at(entry.day(), start, entry.end());
    }
  },

  /** Moves the end; the start and the day stay. */
  RESIZE_END {
    @Override
    TimedEntry apply(TimedEntry entry, int day, int minutes, int shortest) {
      int end = Math.clamp(entry.end() + minutes, entry.start() + shortest, TimedEntry.DAY_MINUTES);
      return entry.at(entry.day(), entry.start(), end);
    }
  };

  /**
   * Returns the entry after a drag.
   *
   * <p>An entry cannot be made shorter than one step, or than its own length if it is already
   * shorter.
   *
   * @param dayDelta difference between the days under the pointer; ignored by a resize
   * @param minuteDelta distance covered by the pointer
   * @param step snapping step in minutes
   * @param days number of days of the grid
   */
  public TimedEntry apply(TimedEntry entry, int dayDelta, double minuteDelta, int step, int days) {
    int day = Math.clamp(entry.day() + dayDelta, 0, days - 1);
    return apply(entry, day, snap(minuteDelta, step), Math.min(step, entry.length()));
  }

  abstract TimedEntry apply(TimedEntry entry, int day, int minutes, int shortest);

  /** Rounds to the nearest multiple of the step; a half goes up. */
  static int snap(double minutes, int step) {
    if (step < 1) {
      throw new IllegalArgumentException("step " + step);
    }
    return (int) Math.floor(minutes / step + 0.5) * step;
  }
}
