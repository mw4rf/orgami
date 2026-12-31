package orgami.app.calendar;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import orgami.app.calendar.layout.HourSpan;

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
   * @param hours those that neither edge leaves
   */
  DrawnReach extended(int minutes, int step, HourSpan hours) {
    int wanted = Math.clamp(head + minutes, hours.from(), hours.to());
    if (wanted == anchor) {
      wanted = Math.clamp(anchor + Integer.signum(minutes) * step, hours.from(), hours.to());
    }
    return wanted == anchor ? this : new DrawnReach(day, anchor, wanted);
  }

  /** Moves both edges, within the hours. */
  DrawnReach moved(int minutes, HourSpan hours) {
    int by =
        Math.clamp(
            minutes, hours.from() - Math.min(anchor, head), hours.to() - Math.max(anchor, head));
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
