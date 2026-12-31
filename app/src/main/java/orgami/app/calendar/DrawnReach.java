package orgami.app.calendar;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import orgami.app.calendar.layout.DayPart;

/**
 * A range of a day that the keyboard draws for a new entry. Immutable, pure computation.
 *
 * @param anchor the minute of the day of the edge that stays
 * @param head that of the edge that Shift and the arrows move, before or after the other
 */
record DrawnReach(LocalDate day, int anchor, int head) {
  /**
   * Moves the edge over the other one if need be: there is always a range.
   *
   * @param step the shortest range
   */
  DrawnReach extended(int minutes, int step) {
    int wanted = Math.clamp(head + minutes, 0, DayPart.DAY_MINUTES);
    if (wanted == anchor) {
      wanted = Math.clamp(anchor + Integer.signum(minutes) * step, 0, DayPart.DAY_MINUTES);
    }
    return wanted == anchor ? this : new DrawnReach(day, anchor, wanted);
  }

  /** Moves both edges, within the day. */
  DrawnReach moved(int minutes) {
    int by =
        Math.clamp(minutes, -Math.min(anchor, head), DayPart.DAY_MINUTES - Math.max(anchor, head));
    return new DrawnReach(day, anchor + by, head + by);
  }

  DrawnReach on(LocalDate other) {
    return new DrawnReach(other, anchor, head);
  }

  Slot slot() {
    LocalDateTime midnight = day.atStartOfDay();
    return new Slot(
        midnight.plusMinutes(Math.min(anchor, head)),
        Optional.of(midnight.plusMinutes(Math.max(anchor, head))));
  }
}
