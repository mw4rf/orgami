package orgami.engine.operations;

import java.util.Objects;
import orgami.orgcore.timestamp.ClockTime;

/** What {@link MoveTimestamp} does to a timestamp. */
public sealed interface DateMove {
  /** Another day; the times stay. Of a range across days, both dates move. */
  record ByDays(int days) implements DateMove {}

  /**
   * An earlier or later start; the end moves with it. The start changes day when it passes
   * midnight; the end is then written with an hour of the day, so it may be before the start
   * (oracle {@code move-hour-end-past-midnight}). Of a range across days, both times move.
   */
  record ByMinutes(int minutes) implements DateMove {}

  /** Another end for the range of times, whose start stays. */
  record Until(ClockTime end) implements DateMove {
    public Until {
      Objects.requireNonNull(end);
    }
  }

  /**
   * Another date with other times, or none, typed over the old one. The cookies stay, except the
   * end of a habit's repeater and what follows it (oracle {@code move-new-date-habit}); {@link
   * ByDays} keeps them all. Not for a range across days.
   */
  record To(When when) implements DateMove {
    public To {
      Objects.requireNonNull(when);
    }
  }
}
