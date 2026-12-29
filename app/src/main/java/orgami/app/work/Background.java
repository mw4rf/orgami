package orgami.app.work;

import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javafx.application.Platform;

/**
 * Runs work away from the JavaFX Application Thread and brings its result back to it
 * (plan/ARCHITECTURE.md §6). Whatever parses, evaluates or reads goes through here.
 */
public final class Background {
  private final Executor executor;

  /** Makes a background with an executor, which must not run tasks on the JavaFX thread. */
  public Background(Executor executor) {
    this.executor = executor;
  }

  /** Returns the background of the application. Its threads do not keep the process alive. */
  public static Background standard() {
    return new Background(
        Executors.newFixedThreadPool(
            Math.max(2, Runtime.getRuntime().availableProcessors() / 2),
            work -> Thread.ofPlatform().daemon().name("orgami-work").unstarted(work)));
  }

  /** Makes a slot; see {@link Slot}. */
  public Slot slot() {
    return new Slot();
  }

  /** Fails when it is called on the JavaFX Application Thread. For the entry of what takes time. */
  public static void requireBackground() {
    if (Platform.isFxApplicationThread()) {
      throw new IllegalStateException("Not for the JavaFX Application Thread");
    }
  }

  /**
   * One place of the interface that shows a result, such as the content of a list. A new request
   * replaces the earlier ones, whose results are dropped even if they come later. Used on the
   * JavaFX Application Thread.
   */
  public final class Slot {
    /**
     * Written on the JavaFX thread only; read by the work, which is skipped if it waited in vain.
     */
    private volatile long latest;

    private Slot() {}

    /** Runs work in the background, then one of the two others on the JavaFX thread. */
    public <T> void submit(
        Callable<T> work, Consumer<? super T> onSuccess, Consumer<Throwable> onFailure) {
      long request = ++latest;
      executor.execute(() -> {
        if (request != latest) {
          return;
        }
        try {
          requireBackground();
          T result = work.call();
          deliver(request, () -> onSuccess.accept(result));
        } catch (Exception | Error e) {
          deliver(request, () -> onFailure.accept(e));
        }
      });
    }

    /** Drops the result of what was submitted. */
    public void cancel() {
      latest++;
    }

    private void deliver(long request, Runnable action) {
      Platform.runLater(() -> {
        if (request == latest) {
          action.run();
        }
      });
    }
  }
}
