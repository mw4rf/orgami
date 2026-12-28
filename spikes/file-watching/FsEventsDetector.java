import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Path;
import java.util.StringJoiner;

/**
 * Mechanism 3a: FSEvents with file-level events. The call-back is a Java method, so the binding
 * needs a {@code MethodHandles.Lookup} look-up, which rule A3 forbids in production code.
 */
final class FsEventsDetector implements Detector {
  private static final String[] FLAGS = {
    "MustScanSubDirs",
    "UserDropped",
    "KernelDropped",
    "IdsWrapped",
    "HistoryDone",
    "RootChanged",
    "Mount",
    "Unmount",
    "Created",
    "Removed",
    "InodeMeta",
    "Renamed",
    "Modified",
    "FinderInfo",
    "Owner",
    "Xattr",
    "IsFile",
    "IsDir",
    "IsSymlink",
    "OwnEvent",
    "IsHardlink",
    "LastHardlink",
    "Cloned"
  };

  private final long latencyMillis;
  private String root;
  private Sink sink;
  private FsEvents stream;

  FsEventsDetector(long latencyMillis) {
    this.latencyMillis = latencyMillis;
  }

  @Override
  public String name() {
    return "fsevents-" + latencyMillis;
  }

  @Override
  public void start(Path directory, Sink sink) throws Exception {
    // Events carry real paths, whatever path was registered.
    this.root = directory.toRealPath().toString();
    this.sink = sink;
    MethodHandle target =
        MethodHandles.lookup()
            .findVirtual(
                FsEventsDetector.class,
                "called",
                MethodType.methodType(
                    void.class,
                    MemorySegment.class,
                    MemorySegment.class,
                    long.class,
                    MemorySegment.class,
                    MemorySegment.class,
                    MemorySegment.class))
            .bindTo(this);
    MemorySegment callback = FsEvents.LINKER.upcallStub(target, FsEvents.CALLBACK, Arena.global());
    stream =
        new FsEvents(
            directory,
            callback,
            latencyMillis / 1000.0,
            FsEvents.FILE_EVENTS | FsEvents.NO_DEFER | FsEvents.WATCH_ROOT);
  }

  /** Runs on a dispatch thread. An exception leaving this method would end the JVM. */
  private void called(
      MemorySegment ignoredStream,
      MemorySegment ignoredInfo,
      long count,
      MemorySegment paths,
      MemorySegment flags,
      MemorySegment ignoredIds) {
    try {
      MemorySegment pathArray = paths.reinterpret(count * ADDRESS.byteSize());
      MemorySegment flagArray = flags.reinterpret(count * JAVA_INT.byteSize());
      for (long i = 0; i < count; i++) {
        String path = pathArray.getAtIndex(ADDRESS, i).reinterpret(Long.MAX_VALUE).getString(0);
        boolean inside = path.startsWith(root + "/");
        sink.event(
            inside ? path.substring(root.length() + 1) : null,
            describe(flagArray.getAtIndex(JAVA_INT, i)));
      }
    } catch (Throwable e) {
      System.err.println("call-back failed: " + e);
    }
  }

  static String describe(int flags) {
    StringJoiner names = new StringJoiner("+");
    for (int bit = 0; bit < FLAGS.length; bit++) {
      if ((flags & 1 << bit) != 0) {
        names.add(FLAGS[bit]);
      }
    }
    return names.length() == 0 ? "None" : names.toString();
  }

  @Override
  public void close() {
    stream.close();
  }
}
