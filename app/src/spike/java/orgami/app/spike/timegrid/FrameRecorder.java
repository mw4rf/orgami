package orgami.app.spike.timegrid;

import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntConsumer;
import javafx.animation.AnimationTimer;
import javafx.scene.Scene;

/**
 * Runs a scenario, one step per pulse, and records two durations for each frame, in milliseconds.
 *
 * <ul>
 *   <li><b>Interval</b>: between the starts of two consecutive pulses, as given to {@link
 *       AnimationTimer}. A pulse is the moment JavaFX prepares a frame, not the moment it appears.
 *       JavaFX starts 60 pulses per second at most, so the interval is about 16.7 ms when nothing
 *       is late. The render thread shows only when it holds the next pulse back.
 *   <li><b>Work</b>: from the step of the scenario to the end of the layout pass, on the JavaFX
 *       Application Thread: input handling, update of the grid, CSS, layout or painting commands.
 *       Not included: copying the changes to the render thread, and rendering.
 * </ul>
 */
final class FrameRecorder {
  record Samples(double[] intervals, double[] work, int renders) {}

  /** A measurement ends early when the machine gives fewer than 60 / 4 pulses per second. */
  private static final int SLOWDOWN_LIMIT = 4;

  private FrameRecorder() {}

  /**
   * Starts a recording that ends early on a slow machine; call it on the JavaFX Application Thread.
   *
   * @param warmUp steps run first and not recorded
   */
  static CompletableFuture<Samples> record(
      WeekGrid grid, IntConsumer steps, int warmUp, int frames) {
    return record(
        grid,
        steps,
        warmUp,
        frames,
        Duration.ofMillis((warmUp + frames) * SLOWDOWN_LIMIT * 1000L / 60));
  }

  /**
   * Starts a recording; call it on the JavaFX Application Thread.
   *
   * @param limit the recording has fewer frames when it would last longer
   */
  static CompletableFuture<Samples> record(
      WeekGrid grid, IntConsumer steps, int warmUp, int frames, Duration limit) {
    Scene scene = grid.getScene();
    double[] intervals = new double[frames];
    double[] work = new double[frames];
    CompletableFuture<Samples> result = new CompletableFuture<>();
    long start = System.nanoTime();

    new AnimationTimer() {
      private final Runnable afterLayout = this::layoutDone;
      private int pulse;
      private long previousPulse;
      private long stepStart;
      private boolean stepPending;
      private int rendersBefore;

      @Override
      public void handle(long now) {
        try {
          int recorded = pulse - warmUp;
          if (pulse == 0) {
            scene.addPostLayoutPulseListener(afterLayout);
          }
          if (recorded == 0) {
            rendersBefore = grid.renderCount();
          } else if (recorded > 0) {
            intervals[recorded - 1] = (now - previousPulse) / 1e6;
          }
          previousPulse = now;
          if (recorded >= frames || System.nanoTime() - start > limit.toNanos()) {
            finish(Math.clamp(recorded, 0, frames));
            return;
          }
          stepStart = System.nanoTime();
          stepPending = true;
          steps.accept(pulse);
          pulse++;
        } catch (RuntimeException | Error e) {
          stop();
          result.completeExceptionally(e);
        }
      }

      private void layoutDone() {
        int recorded = pulse - 1 - warmUp;
        if (stepPending && recorded >= 0) {
          work[recorded] = (System.nanoTime() - stepStart) / 1e6;
        }
        stepPending = false;
      }

      private void finish(int count) {
        stop();
        scene.removePostLayoutPulseListener(afterLayout);
        result.complete(
            new Samples(
                Arrays.copyOf(intervals, count),
                Arrays.copyOf(work, count),
                grid.renderCount() - rendersBefore));
      }
    }.start();
    return result;
  }
}
