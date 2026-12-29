package orgami.store;

import java.time.Duration;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Runs a task later. The only notion of time the {@link ChangeDetector} has. */
@FunctionalInterface
public interface Scheduler {
  /**
   * Runs a task once after a delay, never during this call.
   *
   * @return what to run to give up; without effect once the task has begun
   */
  Runnable schedule(Runnable task, Duration delay);

  /** Uses an executor, which stays the caller's to shut down. */
  static Scheduler on(ScheduledExecutorService executor) {
    return (task, delay) -> {
      Future<?> future = executor.schedule(task, delay.toNanos(), TimeUnit.NANOSECONDS);
      return () -> future.cancel(false);
    };
  }
}
