import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;

/** The few CoreServices and libdispatch functions an event stream needs, and its life cycle. */
final class FsEvents {
  /** FSEventStreamCallback: stream, info, count, paths, flags, identifiers. */
  static final FunctionDescriptor CALLBACK =
      FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS, ADDRESS);

  static final int NO_DEFER = 0x02;
  static final int WATCH_ROOT = 0x04;
  static final int FILE_EVENTS = 0x10;

  static final Linker LINKER = Linker.nativeLinker();
  private static final SymbolLookup CORE_SERVICES =
      SymbolLookup.libraryLookup(
          "/System/Library/Frameworks/CoreServices.framework/CoreServices", Arena.global());
  private static final SymbolLookup SYSTEM =
      SymbolLookup.libraryLookup("/usr/lib/libSystem.B.dylib", Arena.global());

  private static final MethodHandle STRING =
      core(
          "CFStringCreateWithCString",
          FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_INT));
  private static final MethodHandle ARRAY =
      core(
          "CFArrayCreate",
          FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS));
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
      system("dispatch_queue_create", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
  private static final MethodHandle QUEUE_RELEASE =
      system("dispatch_release", FunctionDescriptor.ofVoid(ADDRESS));

  private final MemorySegment stream;
  private final MemorySegment queue;

  /**
   * Starts a stream that calls the native function {@code callback}, a {@link #CALLBACK}, on a
   * serial dispatch queue.
   */
  FsEvents(Path directory, MemorySegment callback, double latencySeconds, int flags) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment none = MemorySegment.NULL;
      MemorySegment path =
          (MemorySegment)
              STRING.invokeExact(none, arena.allocateFrom(directory.toString()), 0x08000100);
      MemorySegment paths =
          (MemorySegment)
              ARRAY.invokeExact(none, arena.allocateFrom(ADDRESS, path), 1L, none);
      stream =
          (MemorySegment)
              CREATE.invokeExact(none, callback, none, paths, -1L, latencySeconds, flags);
      queue =
          (MemorySegment) QUEUE_CREATE.invokeExact(arena.allocateFrom("spike.fsevents"), none);
      SET_QUEUE.invokeExact(stream, queue);
      if ((byte) START.invokeExact(stream) == 0) {
        throw new IllegalStateException("FSEventStreamStart failed");
      }
      // The stream keeps its own copy of the array. The array was created without retain call-backs.
      CF_RELEASE.invokeExact(paths);
    } catch (Throwable e) {
      throw new IllegalStateException(e);
    }
  }

  void close() {
    try {
      STOP.invokeExact(stream);
      INVALIDATE.invokeExact(stream);
      RELEASE.invokeExact(stream);
      QUEUE_RELEASE.invokeExact(queue);
    } catch (Throwable e) {
      throw new IllegalStateException(e);
    }
  }

  private static MethodHandle core(String name, FunctionDescriptor descriptor) {
    return LINKER.downcallHandle(CORE_SERVICES.findOrThrow(name), descriptor);
  }

  static MethodHandle system(String name, FunctionDescriptor descriptor) {
    return LINKER.downcallHandle(SYSTEM.findOrThrow(name), descriptor);
  }
}
