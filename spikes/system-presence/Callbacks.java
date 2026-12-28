package presence;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.AddressLayout;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import javafx.application.Platform;

/**
 * Calls from the system into Java without naming a Java method, hence without a {@code Lookup}.
 *
 * <p>The target of every upcall stub is native code composed with method-handle combinators: it
 * appends an Objective-C object to a native array and signals a semaphore. A daemon thread waits on
 * the semaphore, empties the arrays and hands each object to a Java consumer on the JavaFX
 * application thread. The system therefore never waits for Java code, and gets no answer computed
 * by it.
 */
@SuppressWarnings("restricted")
final class Callbacks {
  private static final MethodHandle SEMAPHORE_SIGNAL =
      ObjC.system("dispatch_semaphore_signal", FunctionDescriptor.of(JAVA_LONG, ADDRESS));
  private static final MethodHandle SEMAPHORE_WAIT =
      ObjC.system("dispatch_semaphore_wait", FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_LONG));
  private static final MethodHandle LOCK =
      ObjC.runtime("objc_sync_enter", FunctionDescriptor.of(JAVA_INT, ADDRESS));
  private static final MethodHandle UNLOCK =
      ObjC.runtime("objc_sync_exit", FunctionDescriptor.of(JAVA_INT, ADDRESS));
  private static final MethodHandle POOL_PUSH =
      ObjC.runtime("objc_autoreleasePoolPush", FunctionDescriptor.of(ADDRESS));
  private static final MethodHandle POOL_POP =
      ObjC.runtime("objc_autoreleasePoolPop", FunctionDescriptor.ofVoid(ADDRESS));

  // struct { void *isa; int flags; int reserved; void *invoke; void *descriptor; }
  private static final long BLOCK_SIZE = 32;
  private static final long BLOCK_INVOKE = 16;
  private static final int BLOCK_IS_GLOBAL = 1 << 28;

  /** Layout of a block received as argument: its header may be read. */
  static final AddressLayout BLOCK =
      ADDRESS.withTargetLayout(java.lang.foreign.MemoryLayout.sequenceLayout(4, JAVA_LONG));

  private final MemorySegment semaphore;
  private final List<Channel> channels = new CopyOnWriteArrayList<>();

  Callbacks() {
    MethodHandle create =
        ObjC.system("dispatch_semaphore_create", FunctionDescriptor.of(ADDRESS, JAVA_LONG));
    try {
      semaphore = (MemorySegment) create.invokeExact(0L);
    } catch (Throwable e) {
      throw ObjC.failure(e);
    }
    Shell.daemon("system-callbacks", this::loop);
  }

  /** A queue of Objective-C objects, written by the system and read by Java. */
  final class Channel {
    private final MemorySegment array =
        ObjC.send(ObjC.classNamed("NSMutableArray"), "new");
    private final Consumer<MemorySegment> consumer;

    private Channel(Consumer<MemorySegment> consumer) {
      this.consumer = consumer;
    }

    /** {@code (MemorySegment object) -> void}: queues a non-nil object and wakes Java up. */
    MethodHandle post() {
      MethodHandle add =
          MethodHandles.insertArguments(
              ObjC.message(null, ADDRESS), 0, array, ObjC.selector("addObject:"));
      MethodHandle lock = MethodHandles.dropReturn(LOCK.bindTo(array));
      MethodHandle unlock = MethodHandles.dropReturn(UNLOCK.bindTo(array));
      MethodHandle signal = MethodHandles.dropReturn(SEMAPHORE_SIGNAL.bindTo(semaphore));
      return sequence(
          ignoring(lock, MemorySegment.class),
          add,
          ignoring(unlock, MemorySegment.class),
          ignoring(signal, MemorySegment.class));
    }

    /** {@code () -> void}: queues always the same object. */
    MethodHandle post(MemorySegment object) {
      return post().bindTo(ObjC.retain(object));
    }

    private void drain() throws Throwable {
      while (true) {
        int locked = (int) LOCK.invokeExact(array);
        boolean empty = ObjC.number(array, "count") == 0;
        MemorySegment object = ObjC.NIL;
        if (!empty) {
          object = ObjC.retain(ObjC.send(array, "objectAtIndex:", 0L));
          ObjC.run(array, "removeObjectAtIndex:", 0L);
        }
        int unlocked = (int) UNLOCK.invokeExact(array);
        if (empty) {
          return;
        }
        MemorySegment received = object;
        Platform.runLater(() -> {
          try {
            consumer.accept(received);
          } finally {
            ObjC.release(received);
          }
        });
      }
    }
  }

  Channel channel(Consumer<MemorySegment> consumer) {
    Channel channel = new Channel(consumer);
    channels.add(channel);
    return channel;
  }

  private void loop() {
    try {
      while (true) {
        long ignored = (long) SEMAPHORE_WAIT.invokeExact(semaphore, -1L);
        MemorySegment pool = (MemorySegment) POOL_PUSH.invokeExact();
        for (Channel channel : channels) {
          channel.drain();
        }
        POOL_POP.invokeExact(pool);
      }
    } catch (Throwable e) {
      throw ObjC.failure(e);
    }
  }

  // Combinators ---------------------------------------------------------------------------------

  /** Calls void handles of one same type in order. */
  static MethodHandle sequence(MethodHandle... steps) {
    MethodHandle all = steps[steps.length - 1];
    for (int i = steps.length - 2; i >= 0; i--) {
      all = MethodHandles.foldArguments(all, steps[i]);
    }
    return all;
  }

  /** Puts ignored parameters in front. */
  static MethodHandle ignoring(MethodHandle handle, Class<?>... first) {
    return MethodHandles.dropArguments(handle, 0, first);
  }

  static MemorySegment stub(MethodHandle target, FunctionDescriptor descriptor) {
    return ObjC.LINKER.upcallStub(target, descriptor, Arena.global());
  }

  /** {@code (MemorySegment block) -> void}: calls a block that takes one integer. */
  static MethodHandle callBlock(long argument) {
    MethodHandle call =
        ObjC.LINKER.downcallHandle(FunctionDescriptor.ofVoid(ADDRESS, JAVA_LONG));
    return callBlock(MethodHandles.insertArguments(call, 2, argument));
  }

  /** {@code (MemorySegment block) -> void}: calls a block without parameter. */
  static MethodHandle callBlock() {
    return callBlock(ObjC.LINKER.downcallHandle(FunctionDescriptor.ofVoid(ADDRESS)));
  }

  private static MethodHandle callBlock(MethodHandle codeThenBlock) {
    MethodHandle read = ADDRESS.varHandle().toMethodHandle(VarHandle.AccessMode.GET);
    MethodHandle code = MethodHandles.insertArguments(read, 1, BLOCK_INVOKE);
    return MethodHandles.foldArguments(codeThenBlock, code);
  }

  /** {@code (MemorySegment value) -> void}: stores a pointer. */
  static MethodHandle store(MemorySegment slot) {
    MethodHandle write = ADDRESS.varHandle().toMethodHandle(VarHandle.AccessMode.SET_RELEASE);
    return MethodHandles.insertArguments(write, 0, slot, 0L)
        .asType(MethodType.methodType(void.class, MemorySegment.class));
  }

  /** A block without captured variables. Its first parameter is the block itself. */
  static MemorySegment block(MethodHandle target, FunctionDescriptor descriptor) {
    Arena arena = Arena.global();
    MemorySegment size = arena.allocate(JAVA_LONG, 2);
    size.setAtIndex(JAVA_LONG, 1, BLOCK_SIZE);
    MemorySegment block = arena.allocate(BLOCK_SIZE, 8);
    block.set(ADDRESS, 0, ObjC.systemSymbol("_NSConcreteGlobalBlock"));
    block.set(JAVA_INT, 8, BLOCK_IS_GLOBAL);
    block.set(ADDRESS, BLOCK_INVOKE, stub(target, descriptor));
    block.set(ADDRESS, 24, size);
    return block;
  }
}
