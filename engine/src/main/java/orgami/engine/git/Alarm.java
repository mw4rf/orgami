package orgami.engine.git;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Does something after a while, unless it is closed before. It keeps no thread waiting. */
final class Alarm implements AutoCloseable {
  private final CompletableFuture<Boolean> rings = new CompletableFuture<>();

  /**
   * @param action runs on a thread of its own
   */
  Alarm(Duration after, Runnable action) {
    rings.thenAccept(late -> {
      if (late) {
        Thread.ofVirtual().name("git-alarm").start(action);
      }
    });
    rings.completeOnTimeout(true, Math.max(0, after.toNanos()), TimeUnit.NANOSECONDS);
  }

  boolean rang() {
    return rings.getNow(false);
  }

  /** Has it not ring any more. If it rang, nothing is undone. */
  @Override
  public void close() {
    rings.complete(false);
  }
}
