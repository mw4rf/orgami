package orgami.store;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Something that notices changes sooner than polling does, such as the notifications of the
 * operating system (DEC-024). It is an accelerator only: a wake-up that is lost, repeated or
 * unfounded does no harm.
 */
@FunctionalInterface
public interface WakeUpSource {
  /** Never wakes anybody up. */
  WakeUpSource NONE = (root, wakeUp) -> Optional.empty();

  /**
   * Starts watching a directory and everything below it.
   *
   * @param wakeUp to run, on any thread, when something may have changed; it returns at once
   * @return what to run to stop, or nothing if this root cannot be watched
   */
  Optional<Runnable> watch(Path root, Runnable wakeUp);
}
