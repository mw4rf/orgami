package orgami.engine.agenda;

import java.util.Optional;
import orgami.orgcore.timestamp.ClockTime;

/**
 * When an occurrence takes place in its day. Hours of 24 and more are after the midnight that ends
 * the day.
 *
 * @param end nothing when only the start is known; it may be before {@code start}
 */
public record TimeOfDay(ClockTime start, Optional<ClockTime> end) {
  /** Returns the length, negative when the end is before the start, as Emacs computes it. */
  public Optional<Integer> minutes() {
    return end.map(time -> time.toMinutes() - start.toMinutes());
  }
}
