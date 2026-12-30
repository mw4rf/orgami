package orgami.app.platform;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.nio.file.Path;

/**
 * FSEvents, as measured by {@code spikes/file-watching/} (DEC-024). What the system calls is {@code
 * dispatch_semaphore_signal} itself: no Java code runs on its thread, and what it says of the
 * change is dropped.
 */
@SuppressWarnings("restricted")
final class MacFileEvents implements FolderWatch {
  /** {@code FSEventStreamCallback}: stream, info, count, paths, flags, identifiers. */
  private static final FunctionDescriptor CALLBACK =
      FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS, ADDRESS);

  /** {@code kCFStringEncodingUTF8}. */
  private static final int UTF_8 = 0x08000100;

  /** {@code kFSEventStreamEventIdSinceNow}. */
  private static final long SINCE_NOW = -1;

  private static final double LATENCY_SECONDS = 0.05;

  /** {@code kFSEventStreamCreateFlagNoDefer} and {@code kFSEventStreamCreateFlagWatchRoot}. */
  private static final int FLAGS = 0x02 | 0x04;

  private static final SymbolLookup CORE_SERVICES = MacRuntime.framework("CoreServices");

  private static final MethodHandle STRING =
      core("CFStringCreateWithCString", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_INT));
  private static final MethodHandle ARRAY =
      core("CFArrayCreate", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS));
  private static final MethodHandle CF_RELEASE =
      core("CFRelease", FunctionDescriptor.ofVoid(ADDRESS));
  private static final MethodHandle CREATE =
      core(
          "FSEventStreamCreate",
          FunctionDescriptor.of(
              ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_LONG, JAVA_DOUBLE, JAVA_INT));
  private static final MethodHandle SET_QUEUE =
      core("FSEventStreamSetDispatchQueue", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS));
  private static final MethodHandle START =
      core("FSEventStreamStart", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
  private static final MethodHandle STOP =
      core("FSEventStreamStop", FunctionDescriptor.ofVoid(ADDRESS));
  private static final MethodHandle INVALIDATE =
      core("FSEventStreamInvalidate", FunctionDescriptor.ofVoid(ADDRESS));
  private static final MethodHandle RELEASE =
      core("FSEventStreamRelease", FunctionDescriptor.ofVoid(ADDRESS));
  private static final MethodHandle QUEUE_CREATE =
      MacRuntime.system("dispatch_queue_create", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
  private static final MethodHandle QUEUE_RELEASE =
      MacRuntime.system("dispatch_release", FunctionDescriptor.ofVoid(ADDRESS));

  private final Path root;

  /** It stays when the stream goes, as the call-back may still be on its way to it. */
  private final MacSemaphore semaphore = new MacSemaphore();

  /** Nil when there is none. Both are used under the lock of this object. */
  private MemorySegment stream = MacRuntime.NIL;

  private MemorySegment queue = MacRuntime.NIL;

  private volatile boolean closed;

  /**
   * @param root its real path: the system reports nothing below a link
   */
  MacFileEvents(Path root) {
    this.root = root;
  }

  @Override
  public synchronized void start() throws IOException {
    if (closed) {
      return;
    }
    MemorySegment callback =
        MacRuntime.stub(
            MethodHandles.dropArguments(
                semaphore.signalling(), 0, CALLBACK.toMethodType().parameterList()),
            CALLBACK);
    try (Arena arena = Arena.ofConfined()) {
      // Never released, as nobody says whether the stream copies it.
      MemorySegment path =
          MacRuntime.present(
              (MemorySegment)
                  STRING.invokeExact(MacRuntime.NIL, arena.allocateFrom(root.toString()), UTF_8),
              "a path");
      MemorySegment paths =
          MacRuntime.present(
              (MemorySegment)
                  ARRAY.invokeExact(
                      MacRuntime.NIL, arena.allocateFrom(ADDRESS, path), 1L, MacRuntime.NIL),
              "the paths");
      queue =
          MacRuntime.present(
              (MemorySegment)
                  QUEUE_CREATE.invokeExact(arena.allocateFrom("orgami.files"), MacRuntime.NIL),
              "a queue");
      MemorySegment made =
          MacRuntime.present(
              (MemorySegment)
                  CREATE.invokeExact(
                      MacRuntime.NIL,
                      callback,
                      MacRuntime.NIL,
                      paths,
                      SINCE_NOW,
                      LATENCY_SECONDS,
                      FLAGS),
              "a stream");
      CF_RELEASE.invokeExact(paths);
      SET_QUEUE.invokeExact(made, queue);
      if ((byte) START.invokeExact(made) == 0) {
        // One that does not run must not be stopped.
        INVALIDATE.invokeExact(made);
        RELEASE.invokeExact(made);
        throw new IOException("the stream did not start");
      }
      stream = made;
    } catch (IOException e) {
      throw e;
    } catch (Throwable e) {
      throw MacRuntime.failure(e);
    }
  }

  @Override
  public boolean await() {
    if (!closed) {
      semaphore.await();
      semaphore.drain();
    }
    return !closed;
  }

  @Override
  public synchronized void close() {
    if (closed) {
      return;
    }
    closed = true;
    MemorySegment running = stream;
    MemorySegment its = queue;
    stream = MacRuntime.NIL;
    queue = MacRuntime.NIL;
    try {
      if (!MacRuntime.isNil(running)) {
        STOP.invokeExact(running);
        INVALIDATE.invokeExact(running);
        RELEASE.invokeExact(running);
      }
      if (!MacRuntime.isNil(its)) {
        QUEUE_RELEASE.invokeExact(its);
      }
    } catch (Throwable e) {
      throw MacRuntime.failure(e);
    } finally {
      semaphore.signal();
    }
  }

  private static MethodHandle core(String name, FunctionDescriptor descriptor) {
    return MacRuntime.function(CORE_SERVICES, name, descriptor);
  }
}
