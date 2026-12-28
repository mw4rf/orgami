import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.nio.file.Path;

/**
 * Mechanism 3b: FSEvents used only as a wake-up. The call-back target is not a Java method but the
 * downcall handle of {@code dispatch_semaphore_signal}, with its argument bound and the six
 * call-back arguments dropped; no {@code Lookup} is involved. A Java thread waits on the semaphore
 * and compares fingerprints, exactly as the polling timer does.
 */
final class FsEventsHintDetector implements Detector {
  private static final MethodHandle SEMAPHORE_CREATE =
      FsEvents.system("dispatch_semaphore_create", FunctionDescriptor.of(ADDRESS, JAVA_LONG));
  private static final MethodHandle SEMAPHORE_SIGNAL =
      FsEvents.system("dispatch_semaphore_signal", FunctionDescriptor.of(JAVA_LONG, ADDRESS));
  private static final MethodHandle SEMAPHORE_WAIT =
      FsEvents.system(
          "dispatch_semaphore_wait", FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_LONG));
  private static final long NOW = 0;
  private static final long FOREVER = -1;

  private final long latencyMillis;
  private volatile boolean closed;
  private MemorySegment semaphore;
  private FsEvents stream;

  FsEventsHintDetector(long latencyMillis) {
    this.latencyMillis = latencyMillis;
  }

  @Override
  public String name() {
    return "fsevents-hint-" + latencyMillis;
  }

  @Override
  public void start(Path directory, Sink sink) throws Exception {
    try {
      semaphore = (MemorySegment) SEMAPHORE_CREATE.invokeExact(0L);
    } catch (Throwable e) {
      throw new IllegalStateException(e);
    }
    MethodHandle signal =
        MethodHandles.dropReturn(MethodHandles.insertArguments(SEMAPHORE_SIGNAL, 0, semaphore));
    MethodHandle target =
        MethodHandles.dropArguments(
            signal, 0, FsEvents.CALLBACK.toMethodType().parameterList());
    MemorySegment callback =
        FsEvents.LINKER.upcallStub(target, FsEvents.CALLBACK, Arena.global());
    // Directory-level events are enough: the scan finds the files.
    stream =
        new FsEvents(
            directory,
            callback,
            latencyMillis / 1000.0,
            FsEvents.NO_DEFER | FsEvents.WATCH_ROOT);
    Scan scan = new Scan(directory);
    Thread.ofPlatform().daemon().name(name()).start(() -> loop(scan, sink));
  }

  private void loop(Scan scan, Sink sink) {
    try {
      while (true) {
        long ignored = (long) SEMAPHORE_WAIT.invokeExact(semaphore, FOREVER);
        while ((long) SEMAPHORE_WAIT.invokeExact(semaphore, NOW) == 0) {
          // Several wake-ups count as one.
        }
        if (closed) {
          return;
        }
        scan.compare(sink);
      }
    } catch (Throwable e) {
      System.err.println(name() + " stopped: " + e);
    }
  }

  @Override
  public void close() {
    stream.close();
    closed = true;
    try {
      long ignored = (long) SEMAPHORE_SIGNAL.invokeExact(semaphore);
    } catch (Throwable e) {
      throw new IllegalStateException(e);
    }
  }
}
