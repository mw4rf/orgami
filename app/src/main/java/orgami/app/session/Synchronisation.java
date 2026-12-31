package orgami.app.session;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
import orgami.engine.sync.GitSync;
import orgami.engine.sync.SyncListener;
import orgami.engine.sync.SyncRequest;
import orgami.engine.sync.SyncStep;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Runs the synchronisations that the user asks for, one at a time and each on a thread of its own.
 * While git runs, nothing of the application writes an Org file (plan/SAFETY.md §7); afterwards the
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

  private final GitSync git;
  private final Clock clock;
  private final Host host;
  private final ReadOnlyObjectWrapper<SyncState> state =
      new ReadOnlyObjectWrapper<>(this, "state", SyncState.NONE);
  private SyncState latest = SyncState.NONE;
  private Thread thread;

  /** Completes when git is gone. */
  private CompletableFuture<Void> over = CompletableFuture.completedFuture(null);

  Synchronisation(GitSync git, Clock clock, Host host) {
    this.git = git;
    this.clock = clock;
    this.host = host;
  }

  /** The current state. For the JavaFX Application Thread. */
  ReadOnlyObjectProperty<SyncState> stateProperty() {
    return state.getReadOnlyProperty();
  }

  boolean isRunning() {
    return latest.running().isPresent();
  }

  /** Starts one; does nothing while another one runs. */
  void start(SyncRequest request) {
    if (isRunning()) {
      return;
    }
    publish(latest.at(SyncStep.STATUS));
    CompletableFuture<Void> end = new CompletableFuture<>();
    over = end;
    thread =
        Thread.ofPlatform()
            .daemon()
            .name("orgami-sync")
            .start(() -> {
              try {
                run(request);
              } finally {
                end.complete(null);
              }
            });
  }

  /**
   * Has something else of git done as a synchronisation is: alone, on a thread of its own and with
   * the writes held.
   *
   * @param done receives the result once the files are read again; nothing if the work failed
   * @return false if a synchronisation runs; nothing is done then
   */
  <T> boolean instead(Function<SyncListener, T> work, Consumer<Optional<T>> done) {
    if (isRunning()) {
      return false;
    }
    publish(latest.at(SyncStep.COMMIT));
    CompletableFuture<Void> end = new CompletableFuture<>();
    over = end;
    thread =
        Thread.ofPlatform()
            .daemon()
            .name("orgami-sync")
            .start(() -> {
              Optional<T> result = Optional.empty();
              try {
                result = Optional.of(work.apply(new Steps()));
              } catch (RuntimeException | Error e) {
                // Its message may have names of files.
                LOG.error("The work of git failed: {0}", LogValue.type(e));
              } finally {
                Optional<T> given = result;
                host.post(() ->
                    host.resume()
                        .whenComplete((_, _) ->
                            host.post(() -> {
                              publish(latest.idle());
                              done.accept(given);
                            })));
                end.complete(null);
              }
            });
    return true;
  }

  /** Records one that cannot be started. */
  void refuse(SyncRecord.Reason reason) {
    if (!isRunning()) {
      publish(
          latest.after(
              new SyncRecord(clock.instant(), Map.of(), new SyncRecord.NotStarted(reason))));
    }
  }

  /** Lets git end what it does, for a short time. Completes when it is gone. */
  CompletionStage<Void> close() {
    if (!over.isDone()) {
      Thread running = thread;
      CompletableFuture.delayedExecutor(LAST_CHANCE.toMillis(), TimeUnit.MILLISECONDS)
          .execute(running::interrupt);
    }
    return over;
  }

  // --- On the thread of the synchronisation ------------------------------------

  private void run(SyncRequest request) {
    Instant time = clock.instant();
    Steps steps = new Steps();
    SyncRecord.End end = new SyncRecord.NotStarted(SyncRecord.Reason.DEFECT);
    try {
      end = new SyncRecord.Ran(git.run(request, steps));
    } catch (RuntimeException | Error e) {
      // Its message may have names of files.
      LOG.error("The synchronisation failed: {0}", LogValue.type(e));
    } finally {
      // Whatever happened: until then no write is let through.
      steps.end();
      SyncRecord record = new SyncRecord(time, steps.durations, end);
      host.post(() ->
          host.resume().whenComplete((_, _) -> host.post(() -> publish(latest.after(record)))));
    }
  }

  /** Holds the writes of the application, and measures the steps. */
  private final class Steps implements SyncListener {
    private final Map<SyncStep, Duration> durations = new ConcurrentHashMap<>();
    private SyncStep current;
    private long since;

    @Override
    public void began(Path repository) {
      CompletableFuture<Void> quiet = new CompletableFuture<>();
      if (!host.post(() -> host.hold().whenComplete((_, _) -> quiet.complete(null)))) {
        throw new IllegalStateException("the session is closed");
      }
      try {
        quiet.get();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("the session is being closed");
      } catch (ExecutionException e) {
        throw new IllegalStateException(e);
      }
    }

    @Override
    public void stepBegan(SyncStep step) {
      end();
      current = step;
      since = System.nanoTime();
      host.post(() -> publish(latest.at(step)));
    }

    private void end() {
      if (current != null) {
        // A step comes again when somebody else has pushed in between.
        durations.merge(current, Duration.ofNanos(System.nanoTime() - since), Duration::plus);
        current = null;
      }
    }
  }

  private void publish(SyncState next) {
    latest = next;
    Platform.runLater(() -> state.set(next));
  }
}
