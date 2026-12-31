package orgami.engine.operations;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * The time at which a clock starts or stops, as {@code org-current-time} rounds it for {@code
 * org-clock-rounding-minutes} (oracle {@code clock-rounding-*}).
 */
final class ClockTimes {
  private ClockTimes() {}

  /**
   * Returns the start of a clock: the nearest multiple in the hour, but in the past; one that is
   * exactly now is not.
   *
   * @param minutes 0 for the time as it is
   */
  static LocalDateTime start(LocalDateTime now, int minutes) {
    LocalDateTime near = stop(now, minutes);
    return minutes == 0 || near.isBefore(now) ? near : near.minusMinutes(minutes);
  }

  /** Returns the end of a clock: the nearest multiple, which may be to come. */
  static LocalDateTime stop(LocalDateTime now, int minutes) {
    if (minutes == 0) {
      return now.truncatedTo(ChronoUnit.MINUTES);
    }
    int times = now.getMinute() / minutes;
    int twice = 2 * (now.getMinute() % minutes);
    // Of two that are as near, Lisp takes the even one (oracle clock-rounding-half).
    if (twice > minutes || twice == minutes && times % 2 == 1) {
      times++;
    }
    return now.truncatedTo(ChronoUnit.HOURS).plusMinutes((long) times * minutes);
  }
}
