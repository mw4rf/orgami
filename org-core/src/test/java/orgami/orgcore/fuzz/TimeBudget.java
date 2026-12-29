package orgami.orgcore.fuzz;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.function.Supplier;

/**
 * The longest time that something linear may take. It leaves room for a slow core and for the 32
 * levels at which {@code InlineParser.all} reads a text again, about a microsecond for a character
 * in the worst case. A scan that starts again and again exceeds it all the same: at 200,000
 * characters it has billions of steps.
 *
 * <p>The time is that of the processor on this thread, not the elapsed time: a machine with much
 * else to do is no finding.
 *
 * @param fixedNanos what any input may take
 * @param nanosPerCharacter what each character adds
 */
record TimeBudget(long fixedNanos, long nanosPerCharacter) {
  static final TimeBudget DEFAULT = new TimeBudget(100_000_000, 5_000);

  private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

  /** A slow run counts only when it is slow again: the first ones may be interpreted. */
  private static final int ATTEMPTS = 4;

  /** Returns the result of an action, or fails if every attempt takes too long. */
  <T> T run(String property, int length, Supplier<T> action) {
    long limit = fixedNanos + nanosPerCharacter * length;
    for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
      long start = THREADS.getCurrentThreadCpuTime();
      T result = action.get();
      if (THREADS.getCurrentThreadCpuTime() - start <= limit) {
        return result;
      }
    }
    throw new PropertyViolation("linear time: " + property, length);
  }
}
