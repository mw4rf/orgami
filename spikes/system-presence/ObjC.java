package presence;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

/**
 * The part of the Objective-C runtime the prototype needs. {@code objc_msgSend} gets one exact,
 * non-variadic descriptor per call shape. An Objective-C exception ends the process: callers check
 * what could raise one. Apple Silicon only (Intel returns large structures another way).
 */
@SuppressWarnings("restricted")
final class ObjC {
  static final MemorySegment NIL = MemorySegment.NULL;
  static final Linker LINKER = Linker.nativeLinker();

  private static final StructLayout RECT =
      MemoryLayout.structLayout(JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE);
  private static final SymbolLookup SYSTEM = library("/usr/lib/libSystem.B.dylib");
  private static final SymbolLookup RUNTIME = library("/usr/lib/libobjc.A.dylib");

  static {
    // The classes of a framework exist once it is loaded.
    framework("AppKit");
    framework("UserNotifications");
  }

  private static final MethodHandle GET_CLASS =
      runtime("objc_getClass", FunctionDescriptor.of(ADDRESS, ADDRESS));
  private static final MethodHandle SELECTOR =
      runtime("sel_registerName", FunctionDescriptor.of(ADDRESS, ADDRESS));
  private static final MethodHandle NEW_CLASS =
      runtime("objc_allocateClassPair", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_LONG));
  private static final MethodHandle ADD_METHOD =
      runtime(
          "class_addMethod",
          FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
  private static final MethodHandle REGISTER_CLASS =
      runtime("objc_registerClassPair", FunctionDescriptor.ofVoid(ADDRESS));
  private static final MethodHandle RETAIN =
      runtime("objc_retain", FunctionDescriptor.of(ADDRESS, ADDRESS));
  private static final MethodHandle RELEASE =
      runtime("objc_release", FunctionDescriptor.ofVoid(ADDRESS));

  private static final MethodHandle P = message(ADDRESS);
  private static final MethodHandle P_P = message(ADDRESS, ADDRESS);
  private static final MethodHandle P_PP = message(ADDRESS, ADDRESS, ADDRESS);
  private static final MethodHandle P_PPP = message(ADDRESS, ADDRESS, ADDRESS, ADDRESS);
  private static final MethodHandle P_D = message(ADDRESS, JAVA_DOUBLE);
  private static final MethodHandle P_DZ = message(ADDRESS, JAVA_DOUBLE, JAVA_BOOLEAN);
  private static final MethodHandle P_J = message(ADDRESS, JAVA_LONG);
  private static final MethodHandle J = message(JAVA_LONG);
  private static final MethodHandle Z = message(JAVA_BOOLEAN);
  private static final MethodHandle Z_P = message(JAVA_BOOLEAN, ADDRESS);
  private static final MethodHandle R = message(RECT);
  private static final MethodHandle V = message(null);
  private static final MethodHandle V_P = message(null, ADDRESS);
  private static final MethodHandle V_PP = message(null, ADDRESS, ADDRESS);
  private static final MethodHandle V_PPP = message(null, ADDRESS, ADDRESS, ADDRESS);
  private static final MethodHandle V_JP = message(null, JAVA_LONG, ADDRESS);
  private static final MethodHandle V_J = message(null, JAVA_LONG);
  private static final MethodHandle V_Z = message(null, JAVA_BOOLEAN);

  private ObjC() {}

  static SymbolLookup library(String path) {
    return SymbolLookup.libraryLookup(path, Arena.global());
  }

  static SymbolLookup framework(String name) {
    return library("/System/Library/Frameworks/" + name + ".framework/" + name);
  }

  static MethodHandle system(String name, FunctionDescriptor descriptor) {
    return LINKER.downcallHandle(SYSTEM.findOrThrow(name), descriptor);
  }

  static MemorySegment systemSymbol(String name) {
    return SYSTEM.findOrThrow(name);
  }

  static MethodHandle runtime(String name, FunctionDescriptor descriptor) {
    return LINKER.downcallHandle(RUNTIME.findOrThrow(name), descriptor);
  }

  /** A handle of {@code objc_msgSend}: receiver, selector, then {@code parameters}. */
  static MethodHandle message(MemoryLayout result, MemoryLayout... parameters) {
    MemoryLayout[] all = new MemoryLayout[parameters.length + 2];
    all[0] = ADDRESS;
    all[1] = ADDRESS;
    System.arraycopy(parameters, 0, all, 2, parameters.length);
    return runtime(
        "objc_msgSend",
        result == null ? FunctionDescriptor.ofVoid(all) : FunctionDescriptor.of(result, all));
  }

  static RuntimeException failure(Throwable e) {
    return new IllegalStateException(e);
  }

  static MemorySegment classNamed(String name) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment found = (MemorySegment) GET_CLASS.invokeExact(arena.allocateFrom(name));
      if (isNil(found)) {
        throw new IllegalStateException("no class " + name);
      }
      return found;
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment selector(String name) {
    try (Arena arena = Arena.ofConfined()) {
      return (MemorySegment) SELECTOR.invokeExact(arena.allocateFrom(name));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  /** One method of a class made at run time: selector, native code, Objective-C type encoding. */
  record Method(String selector, MemorySegment code, String types) {}

  /** Makes a subclass of NSObject and returns one instance of it, never released. */
  static MemorySegment newObject(String className, Method... methods) {
    Arena arena = Arena.global();
    try {
      MemorySegment made =
          (MemorySegment)
              NEW_CLASS.invokeExact(classNamed("NSObject"), arena.allocateFrom(className), 0L);
      for (Method method : methods) {
        boolean added =
            (boolean)
                ADD_METHOD.invokeExact(
                    made,
                    selector(method.selector()),
                    method.code(),
                    arena.allocateFrom(method.types()));
        if (!added) {
          throw new IllegalStateException("not added: " + method.selector());
        }
      }
      REGISTER_CLASS.invokeExact(made);
      return send(made, "new");
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static boolean isNil(MemorySegment object) {
    return object.address() == 0;
  }

  static MemorySegment retain(MemorySegment object) {
    try {
      return (MemorySegment) RETAIN.invokeExact(object);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void release(MemorySegment object) {
    try {
      RELEASE.invokeExact(object);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment string(String text) {
    try (Arena arena = Arena.ofConfined()) {
      return send(classNamed("NSString"), "stringWithUTF8String:", arena.allocateFrom(text));
    }
  }

  static String text(MemorySegment string) {
    return isNil(string)
        ? "nil"
        : send(string, "UTF8String").reinterpret(Long.MAX_VALUE).getString(0);
  }

  static MemorySegment send(MemorySegment to, String name) {
    try {
      return (MemorySegment) P.invokeExact(to, selector(name));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment send(MemorySegment to, String name, MemorySegment a) {
    try {
      return (MemorySegment) P_P.invokeExact(to, selector(name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment send(MemorySegment to, String name, MemorySegment a, MemorySegment b) {
    try {
      return (MemorySegment) P_PP.invokeExact(to, selector(name), a, b);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment send(
      MemorySegment to, String name, MemorySegment a, MemorySegment b, MemorySegment c) {
    try {
      return (MemorySegment) P_PPP.invokeExact(to, selector(name), a, b, c);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment send(MemorySegment to, String name, double a) {
    try {
      return (MemorySegment) P_D.invokeExact(to, selector(name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment send(MemorySegment to, String name, double a, boolean b) {
    try {
      return (MemorySegment) P_DZ.invokeExact(to, selector(name), a, b);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment send(MemorySegment to, String name, long a) {
    try {
      return (MemorySegment) P_J.invokeExact(to, selector(name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static long number(MemorySegment to, String name) {
    try {
      return (long) J.invokeExact(to, selector(name));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static boolean flag(MemorySegment to, String name) {
    try {
      return (boolean) Z.invokeExact(to, selector(name));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static boolean flag(MemorySegment to, String name, MemorySegment a) {
    try {
      return (boolean) Z_P.invokeExact(to, selector(name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  /** A rectangle as x, y, width, height; the origin of the screen is at the bottom left. */
  static double[] rect(MemorySegment to, String name) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment rect =
          (MemorySegment)
              R.invokeExact((java.lang.foreign.SegmentAllocator) arena, to, selector(name));
      return rect.toArray(JAVA_DOUBLE);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(MemorySegment to, String name) {
    try {
      V.invokeExact(to, selector(name));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(MemorySegment to, String name, MemorySegment a) {
    try {
      V_P.invokeExact(to, selector(name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(MemorySegment to, String name, MemorySegment a, MemorySegment b) {
    try {
      V_PP.invokeExact(to, selector(name), a, b);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(
      MemorySegment to, String name, MemorySegment a, MemorySegment b, MemorySegment c) {
    try {
      V_PPP.invokeExact(to, selector(name), a, b, c);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(MemorySegment to, String name, long a, MemorySegment b) {
    try {
      V_JP.invokeExact(to, selector(name), a, b);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(MemorySegment to, String name, long a) {
    try {
      V_J.invokeExact(to, selector(name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(MemorySegment to, String name, boolean a) {
    try {
      V_Z.invokeExact(to, selector(name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }
}
