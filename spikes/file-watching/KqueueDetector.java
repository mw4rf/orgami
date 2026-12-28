import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Mechanism 3c: kqueue with EVFILT_VNODE on the directory and, unless {@code directoryOnly}, on
 * every file. No upcall. A file descriptor stays open for each watched object and follows the
 * inode, so a replaced file must be reopened.
 */
final class KqueueDetector implements Detector {
  // sys/event.h, sys/fcntl.h of the macOS 27 SDK.
  private static final short EVFILT_VNODE = -4;
  private static final short EV_ADD_CLEAR = 0x0001 | 0x0020;
  private static final int NOTE_ALL = 0x7f;
  private static final int NOTE_DELETE = 0x01;
  private static final int NOTE_RENAME = 0x20;
  private static final int NOTE_REVOKE = 0x40;
  private static final String[] NOTES = {
    "Delete", "Write", "Extend", "Attrib", "Link", "Rename", "Revoke"
  };
  private static final int O_EVTONLY = 0x8000;
  private static final int O_CLOEXEC = 0x1000000;
  private static final long EVENT_SIZE = 32;
  private static final int BATCH = 64;

  private static final MethodHandle KQUEUE =
      FsEvents.system("kqueue", FunctionDescriptor.of(JAVA_INT));
  private static final MethodHandle KEVENT =
      FsEvents.system(
          "kevent",
          FunctionDescriptor.of(
              JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS));
  private static final MethodHandle OPEN =
      FsEvents.LINKER.downcallHandle(
          FsEvents.LINKER.defaultLookup().findOrThrow("open"),
          FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT),
          Linker.Option.firstVariadicArg(2));
  private static final MethodHandle CLOSE =
      FsEvents.system("close", FunctionDescriptor.of(JAVA_INT, JAVA_INT));

  private final boolean directoryOnly;
  private final Map<Integer, String> names = new HashMap<>();
  private final Map<String, Integer> descriptors = new HashMap<>();
  private volatile boolean closed;
  private Path directory;
  private int queue;
  private int directoryDescriptor;

  KqueueDetector(boolean directoryOnly) {
    this.directoryOnly = directoryOnly;
  }

  @Override
  public String name() {
    return directoryOnly ? "kqueue-dir" : "kqueue-files";
  }

  @Override
  public void start(Path directory, Sink sink) throws Exception {
    this.directory = directory;
    try {
      queue = (int) KQUEUE.invokeExact();
    } catch (Throwable e) {
      throw new IllegalStateException(e);
    }
    directoryDescriptor = watch(directory);
    if (!directoryOnly) {
      for (String name : list()) {
        add(name);
      }
    }
    Thread.ofPlatform().daemon().name(name()).start(() -> loop(sink));
  }

  private void loop(Sink sink) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment events = arena.allocate(EVENT_SIZE * BATCH, 8);
      MemorySegment timeout = arena.allocate(16, 8);
      timeout.set(JAVA_LONG, 0, 3600); // Only so that a closed detector ends one day.
      while (!closed) {
        int count =
            (int) KEVENT.invokeExact(queue, MemorySegment.NULL, 0, events, BATCH, timeout);
        if (count < 0) {
          return; // The queue was closed.
        }
        boolean directoryChanged = false;
        for (int i = 0; i < count; i++) {
          int descriptor = (int) events.get(JAVA_LONG, i * EVENT_SIZE);
          int notes = events.get(JAVA_INT, i * EVENT_SIZE + 12);
          if (descriptor == directoryDescriptor) {
            directoryChanged = true;
            if (directoryOnly || (notes & (NOTE_DELETE | NOTE_RENAME | NOTE_REVOKE)) != 0) {
              sink.event(null, "dir:" + describe(notes));
            }
            continue;
          }
          String name = names.get(descriptor);
          if (name == null) {
            continue; // Closed earlier in this batch.
          }
          sink.event(name, describe(notes));
          if ((notes & (NOTE_DELETE | NOTE_RENAME | NOTE_REVOKE)) != 0) {
            remove(name);
            directoryChanged = true; // Reopen the name if another inode has taken it.
          }
        }
        if (directoryChanged && !directoryOnly) {
          Set<String> present = list();
          for (String name : present) {
            if (!descriptors.containsKey(name) && add(name)) {
              sink.event(name, "opened");
            }
          }
          for (String name : Set.copyOf(descriptors.keySet())) {
            if (!present.contains(name)) {
              remove(name);
              sink.event(name, "gone");
            }
          }
        }
      }
    } catch (Throwable e) {
      if (!closed) {
        System.err.println(name() + " stopped: " + e);
      }
    }
  }

  private Set<String> list() {
    Set<String> found = new HashSet<>();
    try (DirectoryStream<Path> files = Files.newDirectoryStream(directory)) {
      for (Path file : files) {
        if (Files.isRegularFile(file)) {
          found.add(file.getFileName().toString());
        }
      }
    } catch (IOException e) {
      // The directory is gone.
    }
    return found;
  }

  private boolean add(String name) throws IOException {
    int descriptor = watch(directory.resolve(name));
    if (descriptor < 0) {
      return false;
    }
    descriptors.put(name, descriptor);
    names.put(descriptor, name);
    return true;
  }

  private void remove(String name) {
    Integer descriptor = descriptors.remove(name);
    if (descriptor != null) {
      names.remove(descriptor);
      closeDescriptor(descriptor);
    }
  }

  private int watch(Path path) {
    try (Arena arena = Arena.ofConfined()) {
      int descriptor =
          (int) OPEN.invokeExact(arena.allocateFrom(path.toString()), O_EVTONLY | O_CLOEXEC);
      if (descriptor < 0) {
        return -1;
      }
      MemorySegment change = arena.allocate(EVENT_SIZE, 8);
      change.set(JAVA_LONG, 0, descriptor);
      change.set(JAVA_SHORT, 8, EVFILT_VNODE);
      change.set(JAVA_SHORT, 10, EV_ADD_CLEAR);
      change.set(JAVA_INT, 12, NOTE_ALL);
      int result =
          (int)
              KEVENT.invokeExact(queue, change, 1, MemorySegment.NULL, 0, MemorySegment.NULL);
      if (result < 0) {
        throw new IllegalStateException("kevent refused the registration");
      }
      return descriptor;
    } catch (Throwable e) {
      throw new IllegalStateException(e);
    }
  }

  private static void closeDescriptor(int descriptor) {
    try {
      int ignored = (int) CLOSE.invokeExact(descriptor);
    } catch (Throwable e) {
      throw new IllegalStateException(e);
    }
  }

  static String describe(int notes) {
    StringBuilder text = new StringBuilder();
    for (int bit = 0; bit < NOTES.length; bit++) {
      if ((notes & 1 << bit) != 0) {
        text.append(text.isEmpty() ? "" : "+").append(NOTES[bit]);
      }
    }
    return text.toString();
  }

  @Override
  public void close() {
    closed = true;
    closeDescriptor(queue);
  }
}
