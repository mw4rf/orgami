package orgami.app.platform;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.AddressLayout;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

/** Blocks of Objective-C, laid out as the compiler does (the block ABI of clang). */
@SuppressWarnings("restricted")
final class MacBlocks {
  /** {@code BLOCK_IS_GLOBAL | BLOCK_HAS_SIGNATURE}. */
  private static final int GLOBAL_BLOCK = 1 << 28 | 1 << 30;

  private static final MemoryLayout LAYOUT =
      MemoryLayout.structLayout(ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS);
  private static final MemoryLayout DESCRIPTOR =
      MemoryLayout.structLayout(JAVA_LONG, JAVA_LONG, ADDRESS);

  /** Where the address of its code is. */
  private static final long INVOKE = 16;

  /** A block that the system gives: its content may be read. */
  static final AddressLayout RECEIVED = ADDRESS.withTargetLayout(LAYOUT);

  private MacBlocks() {}

  /**
   * Makes a block that captures nothing. It is never copied nor freed.
   *
   * @param code takes the block itself first
   * @param signature the types, as the compiler writes them
   */
  static MemorySegment newBlock(MethodHandle code, FunctionDescriptor types, String signature) {
    Arena arena = Arena.global();
    MemorySegment descriptor = arena.allocate(DESCRIPTOR);
    descriptor.set(JAVA_LONG, 0, 0);
    descriptor.set(JAVA_LONG, 8, LAYOUT.byteSize());
    descriptor.set(ADDRESS, 16, arena.allocateFrom(signature));
    MemorySegment block = arena.allocate(LAYOUT);
    block.set(ADDRESS, 0, MacRuntime.systemSymbol("_NSConcreteGlobalBlock"));
    block.set(JAVA_INT, 8, GLOBAL_BLOCK);
    block.set(JAVA_INT, 12, 0);
    block.set(ADDRESS, INVOKE, MacRuntime.stub(code, types));
    block.set(ADDRESS, 24, descriptor);
    return block;
  }

  /** Returns {@code (MemorySegment block) -> void}, which calls a block without parameter. */
  static MethodHandle calling() {
    return calling(MacRuntime.pointer(FunctionDescriptor.ofVoid(ADDRESS)));
  }

  /** Returns {@code (MemorySegment block) -> void}, which calls a block that takes a number. */
  static MethodHandle calling(long argument) {
    return calling(
        MethodHandles.insertArguments(
            MacRuntime.pointer(FunctionDescriptor.ofVoid(ADDRESS, JAVA_LONG)), 2, argument));
  }

  private static MethodHandle calling(MethodHandle codeAndBlock) {
    MethodHandle code =
        MethodHandles.insertArguments(
            ADDRESS.varHandle().toMethodHandle(VarHandle.AccessMode.GET), 1, INVOKE);
    return MethodHandles.foldArguments(codeAndBlock, code);
  }
}
