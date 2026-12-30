package orgami.app.platform;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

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
  private static final MethodHandle CREATE =
      MacRuntime.system("dispatch_semaphore_create", FunctionDescriptor.of(ADDRESS, JAVA_LONG));
  private static final MethodHandle SIGNAL =
      MacRuntime.system("dispatch_semaphore_signal", FunctionDescriptor.of(JAVA_LONG, ADDRESS));
  private static final MethodHandle WAIT =
      MacRuntime.system(
          "dispatch_semaphore_wait", FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_LONG));
  private static final MethodHandle LOCK =
      MacRuntime.runtime("objc_sync_enter", FunctionDescriptor.of(JAVA_INT, ADDRESS));
  private static final MethodHandle UNLOCK =
      MacRuntime.runtime("objc_sync_exit", FunctionDescriptor.of(JAVA_INT, ADDRESS));
  private static final MethodHandle POOL_PUSH =
      MacRuntime.runtime("objc_autoreleasePoolPush", FunctionDescriptor.of(ADDRESS));
  private static final MethodHandle POOL_POP =
      MacRuntime.runtime("objc_autoreleasePoolPop", FunctionDescriptor.ofVoid(ADDRESS));

  /** {@code DISPATCH_TIME_FOREVER}. */
  private static final long FOREVER = -1;

  private final MemorySegment semaphore;
  private final List<Channel> channels = new CopyOnWriteArrayList<>();
  private volatile boolean closed;

  MacCallbacks() {
    try {
      semaphore = MacRuntime.present((MemorySegment) CREATE.invokeExact(0L), "a semaphore");
    } catch (Throwable e) {
      throw MacRuntime.failure(e);
    }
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
      MethodHandle signal = before(SIGNAL.bindTo(semaphore));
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

    private void drain() throws Throwable {
      while (true) {
        MemorySegment object = MacRuntime.NIL;
        int locked = (int) LOCK.invokeExact(array);
        try {
          if (MacRuntime.number(array, "count") > 0) {
            object = MacRuntime.retain(MacRuntime.send(array, "objectAtIndex:", 0L));
            MacRuntime.run(array, "removeObjectAtIndex:", 0L);
          }
        } finally {
          int unlocked = (int) UNLOCK.invokeExact(array);
        }
        if (MacRuntime.isNil(object)) {
          return;
        }
        MemorySegment received = object;
        Platform.runLater(() -> {
          try {
            if (!closed) {
              consumer.accept(received);
            }
          } finally {
            MacRuntime.release(received);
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
    try {
      long woken = (long) SIGNAL.invokeExact(semaphore);
    } catch (Throwable e) {
      throw MacRuntime.failure(e);
    }
  }

  private void receive() {
    try {
      while (true) {
        long waited = (long) WAIT.invokeExact(semaphore, FOREVER);
        if (closed) {
          return;
        }
        MemorySegment pool = (MemorySegment) POOL_PUSH.invokeExact();
        for (Channel channel : channels) {
          channel.drain();
        }
        POOL_POP.invokeExact(pool);
      }
    } catch (Throwable e) {
      throw MacRuntime.failure(e);
    }
  }
}
