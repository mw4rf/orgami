package orgami.app.session;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import orgami.engine.sync.SyncListener;
import orgami.engine.sync.SyncStep;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Runs what git does for the session, one thing at a time and each on a thread of its own. While
 * git may change a file, nothing of the application writes one (plan/SAFETY.md §7); afterwards the
 * files are read again, whatever git says, and only then may they be written.
 *
 * <p>For the thread of the session, except {@link #stateProperty}.
 */
final class Synchronisation {
  private static final Log LOG = Log.of(Synchronisation.class);

  /** How long git may go on once the application ends, before it is told to stop. */
  private static final Duration LAST_CHANCE = Duration.ofSeconds(4);

  /** What a synchronisation needs of the session. */
  interface Host {
    /** Runs something on the thread of the session, and tells whether it will. */
    boolean post(Runnable work);

    /** Refuses writes from now on; completes when none is under way. */
    CompletionStage<?> hold();

    /** Reads what git has left, shows it, then lets writes through; completes after that. */
    CompletionStage<?> resume();
  }

  /**
   * What a run gave.
   *
   * @param result empty if orgami made an error, which its log has
   */
  record End<T>(Optional<T> result, Map<SyncStep, Duration> durations) {}

  private final Host host;
  private final ReadOnlyObjectWrapper<SyncState> state =
      new ReadOnlyObjectWrapper<>(this, "state", SyncState.NONE);
  private SyncState latest = SyncState.NONE;
  private boolean busy;
  private Thread thread;

  /** Completes when git is gone. */
  private CompletableFuture<Void> over = CompletableFuture.completedFuture(null);

  Synchronisation(Host host) {
    this.host = host;
  }

  /** The current state. For the JavaFX Application Thread. */
  ReadOnlyObjectProperty<SyncState> stateProperty() {
    return state.getReadOnlyProperty();
  }

  SyncState state() {
    return latest;
  }

  void publish(SyncState next) {
    if (!next.equals(latest)) {
      latest = next;
      Platform.runLater(() -> state.set(next));
    }
  }

  /** Whether something runs, which the state shows only once it is more than a look. */
  boolean isBusy() {
    return busy;
  }

  /**
   * Has something of git done alone, on a thread of its own.
   *
   * @param shown the step to show from the beginning; with none, the first one that begins
   * @param work is given what holds the writes and measures the steps
   * @param done receives the end once the files are read again; the state says no more then that
   *     something runs, and has to be published
   * @return false if something else runs; nothing is done then
   */
  <T> boolean run(Optional<SyncStep> shown, Function<SyncListener, T> work, Consumer<End<T>> done) {
    if (busy) {
      return false;
    }
    busy = true;
    shown.ifPresent(step -> publish(latest.at(step)));
    launch(() -> {
      Steps steps = new Steps();
      Optional<T> result = Optional.empty();
      try {
        result = Optional.of(work.apply(steps));
      } catch (RuntimeException | Error e) {
        // Its message may have names of files.
        LOG.error("The work of git failed: {0}", LogValue.type(e));
      } finally {
        End<T> end = new End<>(result, steps.close());
        steps.resumed.whenComplete((_, _) ->
            host.post(() -> {
              busy = false;
              done.accept(end);
            }));
      }
    });
    return true;
  }

  private void launch(Runnable work) {
    CompletableFuture<Void> end = new CompletableFuture<>();
    over = end;
    thread =
        Thread.ofPlatform()
            .daemon()
            .name("orgami-sync")
            .start(() -> {
              try {
                work.run();
              } finally {
                end.complete(null);
              }
            });
  }

  /** Lets git end what it does, for a short time. Completes when it is gone. */
  CompletionStage<Void> close() {
    if (!over.isDone()) {
      Thread running = thread;
      unlessOver(over, LAST_CHANCE, running::interrupt);
    }
    return over;
  }

  /**
   * Runs something after a time, unless something else is over by then. Nothing is kept from then
   * on: what waits here holds a thread, and with it a whole session that may be closed.
   */
  static void unlessOver(CompletableFuture<?> over, Duration wait, Runnable late) {
    CompletableFuture<Void> timer = new CompletableFuture<>();
    timer.thenRun(late);
    timer.completeOnTimeout(null, Math.max(0, wait.toMillis()), TimeUnit.MILLISECONDS);
    over.whenComplete((_, _) -> timer.cancel(false));
  }

  /** Holds the writes of the application, and measures the steps. For the thread of git. */
  private final class Steps implements SyncListener {
    private final Map<SyncStep, Duration> durations = new ConcurrentHashMap<>();
    private SyncStep current;
    private long since;
    private boolean holding;

    /** Completes when writes pass again, on the files as git has left them. */
    private CompletableFuture<Void> resumed = CompletableFuture.completedFuture(null);

    @Override
    public void began(Path repository) {
      // The end of an earlier merge would let the writes through in the middle of this one.
      await(resumed);
      CompletableFuture<Void> quiet = new CompletableFuture<>();
      holding = true;
      if (!host.post(() -> host.hold().whenComplete((_, _) -> quiet.complete(null)))) {
        throw new IllegalStateException("the session is closed");
      }
      await(quiet);
    }

    private static void await(CompletableFuture<Void> stage) {
      try {
        stage.get();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("the session is being closed");
      } catch (ExecutionException e) {
        throw new IllegalStateException(e);
      }
    }

    @Override
    public void ended(Path repository) {
      holding = false;
      CompletableFuture<Void> read = new CompletableFuture<>();
      resumed = read;
      boolean posted =
          host.post(() -> {
            CompletionStage<?> reading = CompletableFuture.completedStage(null);
            try {
              reading = host.resume();
            } finally {
              reading.whenComplete((_, _) -> read.complete(null));
            }
          });
      if (!posted) {
        read.complete(null);
      }
    }

    @Override
    public void stepBegan(SyncStep step) {
      endStep();
      current = step;
      since = System.nanoTime();
      host.post(() -> publish(latest.at(step)));
    }

    private void endStep() {
      if (current != null) {
        // A step comes again when somebody else has pushed in between.
        durations.merge(current, Duration.ofNanos(System.nanoTime() - since), Duration::plus);
        current = null;
      }
    }

    /** Whatever happened: until then no write is let through. */
    private Map<SyncStep, Duration> close() {
      endStep();
      if (holding) {
        ended(null);
      }
      return Map.copyOf(durations);
    }
  }
}
