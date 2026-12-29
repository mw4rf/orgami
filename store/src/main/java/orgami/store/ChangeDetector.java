package orgami.store;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Keeps a {@link Workspace} up to date with what other programs write (DEC-024). It decides when to
 * look; the workspace looks, compares and loads.
 *
 * <p>Serves the display only. That no change of another program is overwritten is ensured before
 * each write (SAFETY S7), whether or not it was noticed here.
 */
public final class ChangeDetector implements AutoCloseable {
  /**
   * How often to look.
   *
   * @param poll from the end of one scan to the next. A scan compares, for every file, what the
   *     file system says with what it said when the file was loaded.
   * @param wakeUp from a wake-up to the scan it causes; those received meanwhile are part of it
   * @param verify from the end of one complete reading to the next. It finds what a scan cannot: a
   *     file changed in place whose size and modification time are what they were.
   */
  public record Timing(Duration poll, Duration wakeUp, Duration verify) {
    /**
     * Two seconds and 100 ms are those of DEC-024. Reading everything is far more expensive than a
     * scan and what it finds is rare and only delays the display, hence five minutes.
     */
    public static final Timing DEFAULT =
        new Timing(Duration.ofSeconds(2), Duration.ofMillis(100), Duration.ofMinutes(5));

    /**
     * @throws IllegalArgumentException if a duration is not positive
     */
    public Timing {
      if (!poll.isPositive() || !wakeUp.isPositive() || !verify.isPositive()) {
        throw new IllegalArgumentException("not a positive duration");
      }
    }
  }

  private static final System.Logger LOG = System.getLogger(ChangeDetector.class.getName());
  private static final Runnable NOTHING = () -> {};

  private final Workspace workspace;
  private final Timing timing;
  private final Scheduler scheduler;
  private final WakeUpSource source;

  private final Object lock = new Object();
  // Guarded by lock.
  private final List<Runnable> watches = new ArrayList<>();
  private boolean started;
  private boolean closed;
  private boolean awake;
  private Runnable cancelPoll = NOTHING;
  private Runnable cancelVerify = NOTHING;
  private Runnable cancelWakeUp = NOTHING;

  public ChangeDetector(
      Workspace workspace, Timing timing, Scheduler scheduler, WakeUpSource source) {
    this.workspace = Objects.requireNonNull(workspace);
    this.timing = Objects.requireNonNull(timing);
    this.scheduler = Objects.requireNonNull(scheduler);
    this.source = Objects.requireNonNull(source);
  }

  /**
   * Starts watching and scans at once, which loads a workspace that was not.
   *
   * @throws IllegalStateException if it was started or closed before
   */
  public void start() {
    synchronized (lock) {
      if (started || closed) {
        throw new IllegalStateException("already started or closed");
      }
      started = true;
    }
    // Before the first scan, so that nothing happens unseen between the two.
    for (Path root : workspace.settings().roots()) {
      source.watch(root, this::wakeUp).ifPresent(this::keep);
    }
    poll();
    scheduleVerify();
  }

  private void keep(Runnable watch) {
    synchronized (lock) {
      if (!closed) {
        watches.add(watch);
        return;
      }
    }
    watch.run();
  }

  /** Scans now, for instance because the window received the focus. */
  public CompletableFuture<WorkspaceSnapshot> rescan() {
    return workspace.refresh();
  }

  private void wakeUp() {
    synchronized (lock) {
      if (closed || awake) {
        return;
      }
      awake = true;
      cancelWakeUp =
          scheduler.schedule(
              () -> {
                synchronized (lock) {
                  awake = false;
                }
                run(workspace::refresh, NOTHING);
              },
              timing.wakeUp());
    }
  }

  private void poll() {
    run(workspace::refresh, this::schedulePoll);
  }

  private void schedulePoll() {
    synchronized (lock) {
      if (!closed) {
        cancelPoll = scheduler.schedule(this::poll, timing.poll());
      }
    }
  }

  private void scheduleVerify() {
    synchronized (lock) {
      if (!closed) {
        cancelVerify =
            scheduler.schedule(() -> run(workspace::verify, this::scheduleVerify), timing.verify());
      }
    }
  }

  /** Asks the workspace for a pass and goes on once it has ended, well or not. */
  private void run(Supplier<CompletableFuture<WorkspaceSnapshot>> pass, Runnable next) {
    synchronized (lock) {
      if (closed) {
        return;
      }
    }
    pass.get()
        .whenComplete((snapshot, failure) -> {
          if (failure != null) {
            LOG.log(System.Logger.Level.WARNING, "a scan failed: " + failure.getClass().getName());
          }
          next.run();
        });
  }

  /** Stops looking. A scan that has begun ends. May be called twice. */
  @Override
  public void close() {
    List<Runnable> toStop;
    synchronized (lock) {
      closed = true;
      toStop = new ArrayList<>(watches);
      watches.clear();
      toStop.addAll(List.of(cancelPoll, cancelVerify, cancelWakeUp));
    }
    toStop.forEach(Runnable::run);
  }
}
