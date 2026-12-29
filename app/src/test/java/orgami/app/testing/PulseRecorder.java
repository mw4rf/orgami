package orgami.app.testing;

import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.IntConsumer;
import javafx.animation.AnimationTimer;
import javafx.scene.Scene;

/**
 * Runs one step per pulse and measures the work of the JavaFX Application Thread for each frame:
 * from the step to the end of the layout pass. The transfer to the render thread and the rendering
 * are not included. A number of pulses ends a run, not a duration, so a slow machine does the same
 * work; durations are for a report and never for an assertion.
 */
public final class PulseRecorder {
  private static final Duration LIMIT = Duration.ofSeconds(90);

  private PulseRecorder() {}

  /** The work of each recorded frame, in milliseconds, from the shortest to the longest. */
  public record Work(double[] millis) {
    /** Returns the duration that a part of the frames, between 0 and 1, does not exceed. */
    public double percentile(double part) {
      return millis[(int) Math.min(millis.length - 1, Math.floor(part * millis.length))];
    }

    @Override
    public String toString() {
      return String.format(
          Locale.ROOT,
          "%d frames, work median %.2f ms, p95 %.2f ms, p99 %.2f ms, max %.2f ms",
          millis.length,
          percentile(0.5),
          percentile(0.95),
          percentile(0.99),
          millis[millis.length - 1]);
    }
  }

  /**
   * Runs the steps, from the test thread.
   *
   * @param warmUp steps run first and not recorded
   */
  public static Work record(Scene scene, int warmUp, int frames, IntConsumer steps) {
    CompletableFuture<Work> result = new CompletableFuture<>();
    HeadlessFx.run(() -> start(scene, warmUp, frames, steps, result));
    try {
      return result.get(LIMIT.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AssertionError(e);
    } catch (ExecutionException e) {
      throw new AssertionError(e.getCause().getMessage(), e.getCause());
    } catch (TimeoutException e) {
      throw new AssertionError("Not finished after " + LIMIT, e);
    }
  }

  private static void start(
      Scene scene, int warmUp, int frames, IntConsumer steps, CompletableFuture<Work> result) {
    double[] work = new double[frames];
    new AnimationTimer() {
      private final Runnable afterLayout = this::layoutDone;
      private int pulse;
      private long stepStart;
      private boolean pending;

      @Override
      public void handle(long now) {
        if (pulse == 0) {
          scene.addPostLayoutPulseListener(afterLayout);
        }
        if (pulse == warmUp + frames) {
          stop();
          scene.removePostLayoutPulseListener(afterLayout);
          Arrays.sort(work);
          result.complete(new Work(work));
          return;
        }
        try {
          stepStart = System.nanoTime();
          pending = true;
          steps.accept(pulse++);
        } catch (RuntimeException | Error e) {
          stop();
          scene.removePostLayoutPulseListener(afterLayout);
          result.completeExceptionally(e);
        }
      }

      private void layoutDone() {
        if (pending && pulse > warmUp) {
          work[pulse - 1 - warmUp] = (System.nanoTime() - stepStart) / 1e6;
        }
        pending = false;
      }
    }.start();
  }
}
