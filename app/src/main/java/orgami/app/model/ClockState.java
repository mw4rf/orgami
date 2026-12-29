package orgami.app.model;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import orgami.engine.clock.RunningClock;

/** What there is to say of the clocks that run, at some time. */
public sealed interface ClockState {
  /** No clock runs. */
  record None() implements ClockState {}

  /**
   * One clock runs, as it should.
   *
   * @param minutes since its start
   */
  record Running(RunningClock clock, long minutes) implements ClockState {}

  /** The only one starts later: a file from a computer whose time is wrong, or a slip. */
  record Future(RunningClock clock) implements ClockState {}

  /** More than one runs, which no program should have written. */
  record Several(List<RunningClock> clocks) implements ClockState {
    public Several {
      clocks = List.copyOf(clocks);
    }
  }

  /**
   * @param clocks all those of the files
   */
  static ClockState of(List<RunningClock> clocks, LocalDateTime now) {
    if (clocks.size() != 1) {
      return clocks.isEmpty() ? new None() : new Several(clocks);
    }
    RunningClock clock = clocks.getFirst();
    return clock.start().isAfter(now)
        ? new Future(clock)
        : new Running(clock, Duration.between(clock.start(), now).toMinutes());
  }
}
