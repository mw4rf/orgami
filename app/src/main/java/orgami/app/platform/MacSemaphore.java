package orgami.app.platform;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.time.Duration;

/**
 * A dispatch semaphore, which native code can signal without a call into Java. It is there as long
 * as the process.
 */
final class MacSemaphore {
  private static final MethodHandle CREATE =
      MacRuntime.system("dispatch_semaphore_create", FunctionDescriptor.of(ADDRESS, JAVA_LONG));
  private static final MethodHandle SIGNAL =
      MacRuntime.system("dispatch_semaphore_signal", FunctionDescriptor.of(JAVA_LONG, ADDRESS));
  private static final MethodHandle WAIT =
      MacRuntime.system(
          "dispatch_semaphore_wait", FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_LONG));
  private static final MethodHandle TIME =
      MacRuntime.system("dispatch_time", FunctionDescriptor.of(JAVA_LONG, JAVA_LONG, JAVA_LONG));

  /** {@code DISPATCH_TIME_NOW}. */
  private static final long NOW = 0;

  /** {@code DISPATCH_TIME_FOREVER}. */
  private static final long FOREVER = -1;

  private final MemorySegment semaphore;

  MacSemaphore() {
    try {
      semaphore = MacRuntime.present((MemorySegment) CREATE.invokeExact(0L), "a semaphore");
    } catch (Throwable e) {
      throw MacRuntime.failure(e);
    }
  }

  /** Returns {@code () -> void}, for native code. */
  MethodHandle signalling() {
    return MethodHandles.dropReturn(SIGNAL.bindTo(semaphore));
  }

  void signal() {
    try {
      long woken = (long) SIGNAL.invokeExact(semaphore);
    } catch (Throwable e) {
      throw MacRuntime.failure(e);
    }
  }

  void await() {
    isSignalledBy(FOREVER);
  }

  /** Waits for a signal, and returns whether there was one in time. */
  boolean await(Duration limit) {
    try {
      return isSignalledBy((long) TIME.invokeExact(NOW, limit.toNanos()));
    } catch (Throwable e) {
      throw MacRuntime.failure(e);
    }
  }

  /** Forgets the signals that nobody has waited for. */
  void drain() {
    while (isSignalledBy(NOW)) {
      // The next one.
    }
  }

  private boolean isSignalledBy(long time) {
    try {
      return (long) WAIT.invokeExact(semaphore, time) == 0;
    } catch (Throwable e) {
      throw MacRuntime.failure(e);
    }
  }
}
