package orgami.app.platform;

import static java.lang.foreign.ValueLayout.ADDRESS;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.time.Duration;
import java.util.Optional;

/**
 * Holds the object that the system gives as an answer, nil included, for a thread that waits for
 * it. The system stores it without a call into Java, as in {@link MacCallbacks}. It is there as
 * long as the process.
 */
@SuppressWarnings("restricted")
final class MacSlot {
  private final MacSemaphore filled = new MacSemaphore();
  private final MemorySegment cell = Arena.global().allocate(ADDRESS);

  /** Returns {@code (MemorySegment object) -> void}, for the system: it keeps the object alive. */
  MethodHandle storing() {
    MethodHandle write =
        MethodHandles.insertArguments(
            ADDRESS.varHandle().toMethodHandle(VarHandle.AccessMode.SET_RELEASE), 0, cell, 0L);
    MethodHandle keep = MacRuntime.runtime("objc_retain", FunctionDescriptor.of(ADDRESS, ADDRESS));
    MethodHandle store = MethodHandles.filterReturnValue(keep, write);
    MethodHandle signal = MethodHandles.dropArguments(filled.signalling(), 0, MemorySegment.class);
    // The store runs before the signal that it is folded into.
    return MethodHandles.foldArguments(signal, store);
  }

  /** Forgets an answer that came after its time. */
  void clear() {
    filled.drain();
    release(take());
  }

  /**
   * Waits for the object.
   *
   * @return it, which may be nil, to be given to {@link #release}; empty if none came in time
   */
  Optional<MemorySegment> await(Duration limit) {
    return filled.await(limit) ? Optional.of(take()) : Optional.empty();
  }

  static void release(MemorySegment object) {
    if (!MacRuntime.isNil(object)) {
      MacRuntime.release(object);
    }
  }

  private MemorySegment take() {
    return (MemorySegment) ADDRESS.varHandle().getAndSet(cell, 0L, MacRuntime.NIL);
  }
}
