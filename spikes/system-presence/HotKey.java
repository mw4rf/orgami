package presence;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;

/** A global shortcut through Carbon's RegisterEventHotKey, which needs no permission. */
@SuppressWarnings("restricted")
final class HotKey {
  static final int COMMAND = 1 << 8;
  static final int OPTION = 1 << 11;
  static final int CONTROL = 1 << 12;
  static final int KEY_O = 31;

  private static final int KEYBOARD_CLASS = 0x6B657962; // 'keyb'
  private static final int PRESSED = 5;
  private static final int SIGNATURE = 0x6F72676D; // 'orgm'
  private static final MemoryLayout ID = MemoryLayout.structLayout(JAVA_INT, JAVA_INT);

  private static final SymbolLookup CARBON = ObjC.framework("Carbon");
  private static final MethodHandle TARGET =
      carbon("GetApplicationEventTarget", FunctionDescriptor.of(ADDRESS));
  private static final MethodHandle INSTALL =
      carbon(
          "InstallEventHandler",
          FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS, ADDRESS));
  private static final MethodHandle REMOVE =
      carbon("RemoveEventHandler", FunctionDescriptor.of(JAVA_INT, ADDRESS));
  private static final MethodHandle REGISTER =
      carbon(
          "RegisterEventHotKey",
          FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, ID, ADDRESS, JAVA_INT, ADDRESS));
  private static final MethodHandle UNREGISTER =
      carbon("UnregisterEventHotKey", FunctionDescriptor.of(JAVA_INT, ADDRESS));
  private static final MethodHandle CREATE_EVENT =
      carbon(
          "CreateEvent",
          FunctionDescriptor.of(
              JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_DOUBLE, JAVA_INT, ADDRESS));
  private static final MethodHandle SEND_EVENT =
      carbon("SendEventToEventTarget", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
  private static final MethodHandle RELEASE_EVENT =
      carbon("ReleaseEvent", FunctionDescriptor.ofVoid(ADDRESS));

  private final MemorySegment handler;
  private final MemorySegment key;

  HotKey(Callbacks callbacks, Runnable action) {
    Callbacks.Channel presses = callbacks.channel(ignored -> action.run());
    MethodHandle post = presses.post(ObjC.string("pressed"));
    MethodHandle handled =
        MethodHandles.filterReturnValue(post, MethodHandles.constant(int.class, 0));
    MemorySegment code =
        Callbacks.stub(
            Callbacks.ignoring(
                handled, MemorySegment.class, MemorySegment.class, MemorySegment.class),
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS));
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment type = arena.allocateFrom(JAVA_INT, KEYBOARD_CLASS, PRESSED);
      MemorySegment out = arena.allocate(ADDRESS);
      MemorySegment to = (MemorySegment) TARGET.invokeExact();
      int installed = (int) INSTALL.invokeExact(to, code, 1L, type, ObjC.NIL, out);
      handler = out.get(ADDRESS, 0);
      Shell.log("hot key: handler status=" + installed + " installed=" + !ObjC.isNil(handler));
    } catch (Throwable e) {
      throw ObjC.failure(e);
    }
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment id = arena.allocateFrom(JAVA_INT, SIGNATURE, 1);
      MemorySegment out = arena.allocate(ADDRESS);
      MemorySegment to = (MemorySegment) TARGET.invokeExact();
      int modifiers = CONTROL | OPTION | COMMAND;
      int status = (int) REGISTER.invokeExact(KEY_O, modifiers, id, to, 0, out);
      key = out.get(ADDRESS, 0);
      Shell.log("hot key: control-option-command-O status=" + status + " ref=" + !ObjC.isNil(key));
    } catch (Throwable e) {
      throw ObjC.failure(e);
    }
  }

  /** Sends the event of a key press to this process only. No input is simulated. */
  void simulate() {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment out = arena.allocate(ADDRESS);
      int created =
          (int) CREATE_EVENT.invokeExact(ObjC.NIL, KEYBOARD_CLASS, PRESSED, 0.0, 0, out);
      MemorySegment event = out.get(ADDRESS, 0);
      MemorySegment to = (MemorySegment) TARGET.invokeExact();
      int sent = (int) SEND_EVENT.invokeExact(event, to);
      RELEASE_EVENT.invokeExact(event);
      Shell.log("hot key: synthetic event created=" + created + " handled=" + sent);
    } catch (Throwable e) {
      throw ObjC.failure(e);
    }
  }

  void remove() {
    try {
      int unregistered = (int) UNREGISTER.invokeExact(key);
      int removed = (int) REMOVE.invokeExact(handler);
      Shell.log("hot key: unregister=" + unregistered + " handler removed=" + removed);
    } catch (Throwable e) {
      throw ObjC.failure(e);
    }
  }

  private static MethodHandle carbon(String name, FunctionDescriptor descriptor) {
    return ObjC.LINKER.downcallHandle(CARBON.findOrThrow(name), descriptor);
  }
}
