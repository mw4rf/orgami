package orgami.app.platform;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_CHAR;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

/**
 * A shortcut in every application, by {@code RegisterEventHotKey} of Carbon, which needs no
 * permission (DEC-033). Used on the main thread, which Carbon asks for too.
 */
@SuppressWarnings("restricted")
final class MacHotKey {
  /** {@code kEventClassKeyboard}, which is 'keyb', and {@code kEventHotKeyPressed}. */
  private static final int KEYBOARD_CLASS = 0x6B657962;

  private static final int PRESSED = 5;

  /** 'orgm'. */
  private static final int SIGNATURE = 0x6F72676D;

  /** {@code kUCKeyActionDisplay} and {@code kUCKeyTranslateNoDeadKeysMask}. */
  private static final short DISPLAY = 3;

  private static final int NO_DEAD_KEYS = 1;

  /** {@code shiftKey >> 8}. */
  private static final int SHIFT_STATE = 2;

  private static final long MAX_LENGTH = 4;

  private static final MemoryLayout ID = MemoryLayout.structLayout(JAVA_INT, JAVA_INT);

  private static final SymbolLookup CARBON = MacRuntime.framework("Carbon");
  private static final SymbolLookup CORE_SERVICES = MacRuntime.framework("CoreServices");
  private static final SymbolLookup CORE_FOUNDATION = MacRuntime.framework("CoreFoundation");

  private static final MethodHandle TARGET =
      MacRuntime.function(CARBON, "GetApplicationEventTarget", FunctionDescriptor.of(ADDRESS));
  private static final MethodHandle INSTALL =
      MacRuntime.function(
          CARBON,
          "InstallEventHandler",
          FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS, ADDRESS));
  private static final MethodHandle REGISTER =
      MacRuntime.function(
          CARBON,
          "RegisterEventHotKey",
          FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, ID, ADDRESS, JAVA_INT, ADDRESS));
  private static final MethodHandle UNREGISTER =
      MacRuntime.function(
          CARBON, "UnregisterEventHotKey", FunctionDescriptor.of(JAVA_INT, ADDRESS));
  private static final MethodHandle CURRENT_LAYOUT =
      MacRuntime.function(
          CARBON, "TISCopyCurrentKeyboardLayoutInputSource", FunctionDescriptor.of(ADDRESS));
  private static final MethodHandle LAYOUT_PROPERTY =
      MacRuntime.function(
          CARBON, "TISGetInputSourceProperty", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
  private static final MethodHandle KEYBOARD_TYPE =
      MacRuntime.function(CARBON, "LMGetKbdType", FunctionDescriptor.of(JAVA_BYTE));
  private static final MethodHandle TRANSLATE =
      MacRuntime.function(
          CORE_SERVICES,
          "UCKeyTranslate",
          FunctionDescriptor.of(
              JAVA_INT,
              ADDRESS,
              JAVA_SHORT,
              JAVA_SHORT,
              JAVA_INT,
              JAVA_INT,
              JAVA_INT,
              ADDRESS,
              JAVA_LONG,
              ADDRESS,
              ADDRESS));
  private static final MethodHandle DATA_BYTES =
      MacRuntime.function(
          CORE_FOUNDATION, "CFDataGetBytePtr", FunctionDescriptor.of(ADDRESS, ADDRESS));
  private static final MethodHandle CF_RELEASE =
      MacRuntime.function(CORE_FOUNDATION, "CFRelease", FunctionDescriptor.ofVoid(ADDRESS));

  /** The key that is registered; nil for none. */
  private MemorySegment key = MacRuntime.NIL;

  private Runnable action = () -> {};

  /** Installs what the system calls when the key is pressed, for as long as the process lives. */
  MacHotKey(MacCallbacks callbacks) {
    // The object says nothing; the array of the call-backs needs one.
    MethodHandle post =
        callbacks.to(_ -> action.run()).bindTo(MacRuntime.retain(MacRuntime.string("pressed")));
    MemorySegment code =
        MacRuntime.stub(
            MethodHandles.dropArguments(
                MethodHandles.filterReturnValue(post, MethodHandles.constant(int.class, 0)),
                0,
                MemorySegment.class,
                MemorySegment.class,
                MemorySegment.class),
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS));
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment type = arena.allocateFrom(JAVA_INT, KEYBOARD_CLASS, PRESSED);
      MemorySegment handler = arena.allocate(ADDRESS);
      requireSuccess(
          (int) INSTALL.invokeExact(target(), code, 1L, type, MacRuntime.NIL, handler),
          "InstallEventHandler");
    } catch (Throwable e) {
      throw MacRuntime.failure(e);
    }
  }

  void set(GlobalShortcut shortcut, Runnable does) {
    remove();
    int number = number(shortcut);
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment id = arena.allocateFrom(JAVA_INT, SIGNATURE, 1);
      MemorySegment made = arena.allocate(ADDRESS);
      requireSuccess(
          (int) REGISTER.invokeExact(number, MacKeys.modifiers(shortcut), id, target(), 0, made),
          "RegisterEventHotKey");
      key = MacRuntime.present(made.get(ADDRESS, 0), "a key");
      action = does;
    } catch (Throwable e) {
      throw MacRuntime.failure(e);
    }
  }

  void remove() {
    action = () -> {};
    if (!MacRuntime.isNil(key)) {
      MemorySegment gone = key;
      key = MacRuntime.NIL;
      try {
        requireSuccess((int) UNREGISTER.invokeExact(gone), "UnregisterEventHotKey");
      } catch (Throwable e) {
        throw MacRuntime.failure(e);
      }
    }
  }

  private static MemorySegment target() throws Throwable {
    return MacRuntime.present((MemorySegment) TARGET.invokeExact(), "an event target");
  }

  private static void requireSuccess(int status, String function) {
    if (status != 0) {
      throw new IllegalStateException(function + " answered " + status);
    }
  }

  private static int number(GlobalShortcut shortcut) {
    return MacKeys.fixed(shortcut.key())
        .orElseGet(() ->
            fromLayout(shortcut)
                .orElseThrow(() -> new IllegalStateException("no such key in the layout")));
  }

  /** Looks for the character of the key in what the keys of the current layout write. */
  private static OptionalInt fromLayout(GlobalShortcut shortcut) {
    try {
      MemorySegment source =
          MacRuntime.present((MemorySegment) CURRENT_LAYOUT.invokeExact(), "a keyboard layout");
      try {
        // The constant is a variable of the framework that holds the address of a text.
        MemorySegment name =
            CARBON
                .findOrThrow("kTISPropertyUnicodeKeyLayoutData")
                .reinterpret(ADDRESS.byteSize())
                .get(ADDRESS, 0);
        MemorySegment data =
            MacRuntime.present(
                (MemorySegment) LAYOUT_PROPERTY.invokeExact(source, name), "the layout's data");
        MemorySegment layout =
            MacRuntime.present((MemorySegment) DATA_BYTES.invokeExact(data), "the layout");
        int keyboard = Byte.toUnsignedInt((byte) KEYBOARD_TYPE.invokeExact());
        return MacKeys.written(
            shortcut.key(),
            characters(layout, keyboard, 0),
            characters(layout, keyboard, SHIFT_STATE));
      } finally {
        CF_RELEASE.invokeExact(source);
      }
    } catch (Throwable e) {
      throw MacRuntime.failure(e);
    }
  }

  /** Returns what each key writes, by its number; an empty text for nothing. */
  private static List<String> characters(MemorySegment layout, int keyboard, int modifiers)
      throws Throwable {
    List<String> written = new ArrayList<>();
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment deadKeys = arena.allocate(JAVA_INT);
      MemorySegment length = arena.allocate(JAVA_LONG);
      MemorySegment text = arena.allocate(JAVA_CHAR, MAX_LENGTH);
      for (int number = 0; number < MacKeys.WRITING_KEYS; number++) {
        deadKeys.set(JAVA_INT, 0, 0);
        length.set(JAVA_LONG, 0, 0);
        int status =
            (int)
                TRANSLATE.invokeExact(
                    layout,
                    (short) number,
                    DISPLAY,
                    modifiers,
                    keyboard,
                    NO_DEAD_KEYS,
                    deadKeys,
                    MAX_LENGTH,
                    length,
                    text);
        long size = status == 0 ? Math.clamp(length.get(JAVA_LONG, 0), 0, MAX_LENGTH) : 0;
        written.add(new String(text.asSlice(0, size * Character.BYTES).toArray(JAVA_CHAR)));
      }
    }
    return written;
  }
}
