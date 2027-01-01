package orgami.app.shell;

import java.lang.ref.WeakReference;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Notices that the machine has slept. Nothing of the system is called: no thread runs during the
 * sleep, so the clock has gone on by more than the time between two looks. A clock that was put
 * forward looks the same, which does no harm.
 */
final class WakeWatch {
  /** How often the clock is looked at. */
  private static final Duration EVERY = Duration.ofSeconds(30);

  /** What is longer than that between two looks was a sleep, and not a busy machine. */
  private static final Duration LONGEST = Duration.ofMinutes(2);

  private final Clock clock;
  private final Runnable woken;
  private final Runnable looked;

  /** When it was looked at last. */
  private Instant last;

  /** Null while it is off. */
  private ScheduledExecutorService thread;

  /**
   * @param woken is run on the thread of this object, after the end of a sleep
   * @param looked is run there each time the clock was looked at, for what comes with time alone
   */
  WakeWatch(Clock clock, Runnable woken, Runnable looked) {
    this.clock = clock;
    this.woken = woken;
    this.looked = looked;
  }

  synchronized void setOn(boolean on) {
    if (on == (thread != null)) {
      return;
    }
    if (on) {
      last = clock.instant();
      thread = looking(new WeakReference<>(this));
    } else {
      thread.shutdownNow();
      thread = null;
    }
  }

  /** Makes the thread, which keeps nothing of a window that is gone and then ends. */
  private static ScheduledExecutorService looking(WeakReference<WakeWatch> watch) {
    ScheduledExecutorService thread =
        Executors.newSingleThreadScheduledExecutor(
            work -> Thread.ofPlatform().daemon().name("orgami-calendar-wake").unstarted(work));
    thread.scheduleWithFixedDelay(
        () -> {
          WakeWatch there = watch.get();
          if (there == null) {
            thread.shutdown();
          } else {
            there.look();
          }
        },
        EVERY.toMillis(),
        EVERY.toMillis(),
        TimeUnit.MILLISECONDS);
    return thread;
  }

  /** Looks at the clock now. */
  synchronized void look() {
    if (thread == null) {
      return;
    }
    Instant now = clock.instant();
    boolean slept = Duration.between(last, now).compareTo(LONGEST) > 0;
    last = now;
    if (slept) {
      woken.run();
    }
    looked.run();
  }
}
