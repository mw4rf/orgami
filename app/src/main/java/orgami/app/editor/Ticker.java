package orgami.app.editor;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;

/**
 * Repeats something on the JavaFX Application Thread until it answers false. Not an animation of
 * JavaFX: one that runs asks for a pulse at every frame, and a caret needs two in a second.
 */
final class Ticker {
  private final Executor later;
  private final BooleanSupplier tick;

  /** Tells the runs apart: a tick of an earlier one does nothing. */
  private int run;

  private boolean running;

  Ticker(long periodMillis, BooleanSupplier tick) {
    this.later =
        CompletableFuture.delayedExecutor(periodMillis, TimeUnit.MILLISECONDS, Platform::runLater);
    this.tick = tick;
  }

  /** Starts, or starts again: the first tick is a whole period away. */
  void restart() {
    running = true;
    schedule(++run);
  }

  void stop() {
    running = false;
    run++;
  }

  boolean isRunning() {
    return running;
  }

  private void schedule(int current) {
    later.execute(() -> {
      if (current == run) {
        if (tick.getAsBoolean()) {
          schedule(current);
        } else {
          running = false;
        }
      }
    });
  }
}
