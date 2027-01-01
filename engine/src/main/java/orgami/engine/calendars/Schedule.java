package orgami.engine.calendars;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * When an address is asked again. Pure: the instants are given.
 *
 * @param lastSuccess of this run or of an earlier one
 * @param lastTry when the last answer of this run came
 * @param failures how many there were since the last success
 * @param asked whether the user wants it now
 * @param underWay whether an answer is waited for
 */
record Schedule(
    Optional<Instant> lastSuccess,
    Optional<Instant> lastTry,
    int failures,
    boolean asked,
    boolean underWay) {
  /** How long after the first failure, the second and so on; then always the last of them. */
  private static final List<Duration> AFTER_FAILURES =
      List.of(
          Duration.ofMinutes(1),
          Duration.ofMinutes(5),
          Duration.ofMinutes(15),
          Duration.ofHours(1));

  /**
   * @param lastSuccess what the copy of an earlier run says
   */
  static Schedule from(Optional<Instant> lastSuccess) {
    return new Schedule(lastSuccess, Optional.empty(), 0, false, false);
  }

  /**
   * Returns when to ask next: an instant that is not after {@code now} if it is now, nothing while
   * an answer is waited for.
   *
   * @param rhythm how long a success holds
   */
  Optional<Instant> next(Instant now, Duration rhythm) {
    if (underWay) {
      return Optional.empty();
    }
    Optional<Instant> last = failures > 0 ? lastTry : lastSuccess;
    // One that is still to come was told by a clock that has been set back since.
    if (asked || last.isEmpty() || last.get().isAfter(now)) {
      return Optional.of(now);
    }
    Duration wait =
        failures > 0 ? AFTER_FAILURES.get(Math.min(failures, AFTER_FAILURES.size()) - 1) : rhythm;
    return Optional.of(last.get().plus(wait));
  }

  /** The user wants it now. Without effect while an answer is waited for, which is as good. */
  Schedule ask() {
    return new Schedule(lastSuccess, lastTry, failures, !underWay, underWay);
  }

  Schedule begun() {
    return new Schedule(lastSuccess, lastTry, failures, false, true);
  }

  Schedule succeeded(Instant now) {
    return new Schedule(Optional.of(now), Optional.of(now), 0, false, false);
  }

  Schedule failed(Instant now) {
    // No need to count past the last wait.
    int more = Math.min(failures + 1, AFTER_FAILURES.size());
    return new Schedule(lastSuccess, Optional.of(now), more, false, false);
  }
}
