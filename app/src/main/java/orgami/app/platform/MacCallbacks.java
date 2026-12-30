package orgami.app.platform;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import javafx.application.Platform;

/**
 * Calls from the system without naming a Java method, hence without a look-up (DEC-033).
 *
 * <p>What the system calls is native code put together with combinators of method handles: it adds
 * an object to an array and signals a semaphore. A thread waits for the semaphore, empties the
 * arrays and gives each object to a Java consumer on the JavaFX Application Thread. So the system
 * never waits for Java code.
 */
final class MacCallbacks {
  private static final MethodHandle LOCK =
      MacRuntime.runtime("objc_sync_enter", FunctionDescriptor.of(JAVA_INT, ADDRESS));
  private static final MethodHandle UNLOCK =
      MacRuntime.runtime("objc_sync_exit", FunctionDescriptor.of(JAVA_INT, ADDRESS));
  private final MacSemaphore semaphore = new MacSemaphore();
  private final List<Channel> channels = new CopyOnWriteArrayList<>();
  private volatile boolean closed;

  MacCallbacks() {
    Thread.ofPlatform().daemon().name("orgami-presence").start(this::receive);
  }

  /** The objects that the system gives for one purpose. */
  private final class Channel {
    private final MemorySegment array =
        MacRuntime.send(MacRuntime.classNamed("NSMutableArray"), "new");
    private final Consumer<MemorySegment> consumer;

    Channel(Consumer<MemorySegment> consumer) {
      this.consumer = consumer;
    }

    /** {@code (MemorySegment object) -> void}: adds an object, not nil, and wakes the thread. */
    MethodHandle post() {
      MethodHandle add =
          MethodHandles.insertArguments(
              MacRuntime.message(null, ADDRESS), 0, array, MacRuntime.selector("addObject:"));
      MethodHandle signal = before(semaphore.signalling());
      MethodHandle unlock = before(UNLOCK.bindTo(array));
      MethodHandle lock = before(LOCK.bindTo(array));
      // Each one runs before the one that it is folded into.
      return MethodHandles.foldArguments(
          MethodHandles.foldArguments(MethodHandles.foldArguments(signal, unlock), add), lock);
    }

    /** Makes a handle without parameter take the object, which it ignores, and return nothing. */
    private static MethodHandle before(MethodHandle handle) {
      return MethodHandles.dropArguments(MethodHandles.dropReturn(handle), 0, MemorySegment.class);
    }

    /** Takes the first object out of the array, and keeps it alive; nil without one. */
    private MemorySegment next() {
      try {
        int locked = (int) LOCK.invokeExact(array);
        try {
          if (MacRuntime.number(array, "count") == 0) {
            return MacRuntime.NIL;
          }
          MemorySegment object = MacRuntime.retain(MacRuntime.send(array, "objectAtIndex:", 0L));
          MacRuntime.run(array, "removeObjectAtIndex:", 0L);
          return object;
        } finally {
          int unlocked = (int) UNLOCK.invokeExact(array);
        }
      } catch (Throwable e) {
        throw MacRuntime.failure(e);
      }
    }

    private void drain() {
      while (true) {
        MemorySegment object = next();
        if (MacRuntime.isNil(object)) {
          return;
        }
        Platform.runLater(() -> {
          try {
            if (!closed) {
              consumer.accept(object);
            }
          } finally {
            MacRuntime.release(object);
          }
        });
      }
    }
  }

  /**
   * Returns {@code (MemorySegment object) -> void}, for the system: the object comes to the
   * consumer later, on the JavaFX Application Thread.
   */
  MethodHandle to(Consumer<MemorySegment> consumer) {
    Channel channel = new Channel(consumer);
    channels.add(channel);
    return channel.post();
  }

  /** Ends the thread. What the system still calls comes to nobody. */
  void close() {
    closed = true;
    semaphore.signal();
  }

  private void receive() {
    while (true) {
      semaphore.await();
      if (closed) {
        return;
      }
      MacRuntime.inPool(() -> {
        channels.forEach(Channel::drain);
        return null;
      });
    }
  }
}
