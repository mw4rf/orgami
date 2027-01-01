package orgami.app.platform;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The part of the Objective-C runtime that the presence, the calendar and the notifications need
 * (DEC-033). {@code objc_msgSend} has one exact descriptor for each shape of a call.
 *
 * <p>An Objective-C exception ends the process and no Java code can catch it. So each message is
 * checked before it is sent: the receiver is an object, and it answers to the message. What fails
 * here is a Java exception.
 */
@SuppressWarnings("restricted")
final class MacRuntime {
  static final MemorySegment NIL = MemorySegment.NULL;

  private static final Linker LINKER = Linker.nativeLinker();
  private static final SymbolLookup SYSTEM = library("/usr/lib/libSystem.B.dylib");
  private static final SymbolLookup RUNTIME = library("/usr/lib/libobjc.A.dylib");

  static {
    // The classes of a framework exist once it is loaded.
    framework("AppKit");
  }

  private static final MethodHandle MAIN_THREAD =
      system("pthread_main_np", FunctionDescriptor.of(JAVA_INT));
  private static final MethodHandle GET_CLASS =
      runtime("objc_getClass", FunctionDescriptor.of(ADDRESS, ADDRESS));
  private static final MethodHandle CLASS_OF =
      runtime("object_getClass", FunctionDescriptor.of(ADDRESS, ADDRESS));
  private static final MethodHandle CLASS_METHOD =
      runtime("class_getClassMethod", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
  private static final MethodHandle INSTANCE_METHOD =
      runtime("class_getInstanceMethod", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
  private static final MethodHandle SELECTOR =
      runtime("sel_registerName", FunctionDescriptor.of(ADDRESS, ADDRESS));
  private static final MethodHandle NEW_CLASS =
      runtime(
          "objc_allocateClassPair", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_LONG));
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
  private static final MethodHandle POOL_PUSH =
      runtime("objc_autoreleasePoolPush", FunctionDescriptor.of(ADDRESS));
  private static final MethodHandle POOL_POP =
      runtime("objc_autoreleasePoolPop", FunctionDescriptor.ofVoid(ADDRESS));

  private static final MethodHandle P = message(ADDRESS);
  private static final MethodHandle P_P = message(ADDRESS, ADDRESS);
  private static final MethodHandle P_PP = message(ADDRESS, ADDRESS, ADDRESS);
  private static final MethodHandle P_PPP = message(ADDRESS, ADDRESS, ADDRESS, ADDRESS);
  private static final MethodHandle P_D = message(ADDRESS, JAVA_DOUBLE);
  private static final MethodHandle P_J = message(ADDRESS, JAVA_LONG);
  private static final MethodHandle J = message(JAVA_LONG);
  private static final MethodHandle J_J = message(JAVA_LONG, JAVA_LONG);
  private static final MethodHandle D = message(JAVA_DOUBLE);
  private static final MethodHandle Z = message(JAVA_BOOLEAN);
  private static final MethodHandle Z_P = message(JAVA_BOOLEAN, ADDRESS);
  private static final MethodHandle V = message(null);
  private static final MethodHandle V_P = message(null, ADDRESS);
  private static final MethodHandle V_PP = message(null, ADDRESS, ADDRESS);
  private static final MethodHandle V_PPPP = message(null, ADDRESS, ADDRESS, ADDRESS, ADDRESS);
  private static final MethodHandle V_J = message(null, JAVA_LONG);
  private static final MethodHandle V_JP = message(null, JAVA_LONG, ADDRESS);
  private static final MethodHandle V_Z = message(null, JAVA_BOOLEAN);

  private MacRuntime() {}

  /** Loads the libraries and makes the handles, unless that is done. */
  static void load() {
    // The static initialiser of this class has done it.
  }

  // --- Libraries -------------------------------------------------------------

  private static SymbolLookup library(String path) {
    return SymbolLookup.libraryLookup(path, Arena.global());
  }

  static SymbolLookup framework(String name) {
    return library("/System/Library/Frameworks/" + name + ".framework/" + name);
  }

  static MethodHandle function(SymbolLookup library, String name, FunctionDescriptor descriptor) {
    return LINKER.downcallHandle(library.findOrThrow(name), descriptor);
  }

  static MethodHandle system(String name, FunctionDescriptor descriptor) {
    return function(SYSTEM, name, descriptor);
  }

  /** Returns the address of a variable of the system. */
  static MemorySegment systemSymbol(String name) {
    return SYSTEM.findOrThrow(name);
  }

  static MethodHandle runtime(String name, FunctionDescriptor descriptor) {
    return function(RUNTIME, name, descriptor);
  }

  /** Returns a handle that calls the native code whose address it is given first. */
  static MethodHandle pointer(FunctionDescriptor descriptor) {
    return LINKER.downcallHandle(descriptor);
  }

  /** Makes native code of a handle, for as long as the process lives. */
  static MemorySegment stub(MethodHandle target, FunctionDescriptor descriptor) {
    return LINKER.upcallStub(target, descriptor, Arena.global());
  }

  /** A handle of {@code objc_msgSend}: receiver, selector, then parameters; null for no result. */
  static MethodHandle message(MemoryLayout result, MemoryLayout... parameters) {
    MemoryLayout[] all = new MemoryLayout[parameters.length + 2];
    all[0] = ADDRESS;
    all[1] = ADDRESS;
    System.arraycopy(parameters, 0, all, 2, parameters.length);
    return runtime(
        "objc_msgSend",
        result == null ? FunctionDescriptor.ofVoid(all) : FunctionDescriptor.of(result, all));
  }

  static IllegalStateException failure(Throwable e) {
    return new IllegalStateException("native call", e);
  }

  /** Fails unless the thread is the one that AppKit and Carbon ask for. */
  static void requireMainThread() {
    int main;
    try {
      main = (int) MAIN_THREAD.invokeExact();
    } catch (Throwable e) {
      throw failure(e);
    }
    if (main == 0) {
      throw new IllegalStateException("not the main thread");
    }
  }

  // --- Classes and objects ---------------------------------------------------

  static MemorySegment classNamed(String name) {
    try (Arena arena = Arena.ofConfined()) {
      return present((MemorySegment) GET_CLASS.invokeExact(arena.allocateFrom(name)), name);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  /** Whether the system has a class. */
  static boolean hasClass(String name) {
    try (Arena arena = Arena.ofConfined()) {
      return !isNil((MemorySegment) GET_CLASS.invokeExact(arena.allocateFrom(name)));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  /** Returns the class of an object; that of a class is its metaclass. It is sent nothing. */
  static MemorySegment classOf(MemorySegment object) {
    try {
      return present((MemorySegment) CLASS_OF.invokeExact(object), "a class");
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  /** Whether a class, which is not nil, has a method of its own kind. It is sent nothing. */
  static boolean hasClassMethod(MemorySegment type, String name) {
    try {
      return !isNil((MemorySegment) CLASS_METHOD.invokeExact(type, selector(name)));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  /**
   * Whether the objects of a class, which is not nil, have a method. It is sent nothing, and no
   * object is made. An object may still answer what its class does not know.
   */
  static boolean hasInstanceMethod(MemorySegment type, String name) {
    try {
      return !isNil((MemorySegment) INSTANCE_METHOD.invokeExact(type, selector(name)));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment selector(String name) {
    try (Arena arena = Arena.ofConfined()) {
      return present((MemorySegment) SELECTOR.invokeExact(arena.allocateFrom(name)), name);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  /**
   * A method that the system can call.
   *
   * @param name its selector
   * @param types as the compiler writes them
   */
  record Method(String name, MemorySegment code, String types) {
    /** One that takes an object. */
    static Method ofObject(String name, MemorySegment code) {
      return new Method(name, code, "v@:@");
    }
  }

  /**
   * Makes a class with some methods, and one instance of it; neither ever goes.
   *
   * @param name of a class that does not exist yet
   */
  static MemorySegment newReceiver(String name, Method... methods) {
    Arena arena = Arena.global();
    try {
      MemorySegment made =
          present(
              (MemorySegment)
                  NEW_CLASS.invokeExact(classNamed("NSObject"), arena.allocateFrom(name), 0L),
              name);
      for (Method method : methods) {
        boolean added =
            (boolean)
                ADD_METHOD.invokeExact(
                    made,
                    selector(method.name()),
                    method.code(),
                    arena.allocateFrom(method.types()));
        if (!added) {
          throw new IllegalStateException("not added: " + method.name());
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

  /** Fails for nil. */
  static MemorySegment present(MemorySegment object, String what) {
    if (isNil(object)) {
      throw new IllegalStateException("nothing for " + what);
    }
    return object;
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

  /** Runs calls in an autorelease pool. What they return must not be an object of that pool. */
  static <T> T inPool(Supplier<T> calls) {
    MemorySegment pool = pushPool();
    try {
      return calls.get();
    } finally {
      popPool(pool);
    }
  }

  private static MemorySegment pushPool() {
    try {
      return (MemorySegment) POOL_PUSH.invokeExact();
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  private static void popPool(MemorySegment pool) {
    try {
      POOL_POP.invokeExact(pool);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment string(String text) {
    try (Arena arena = Arena.ofConfined()) {
      return present(
          send(classNamed("NSString"), "stringWithUTF8String:", arena.allocateFrom(text)),
          "a text");
    }
  }

  /** Returns an {@code NSString} in Java; nothing for nil and for what cannot be written. */
  static Optional<String> text(MemorySegment string) {
    if (isNil(string)) {
      return Optional.empty();
    }
    MemorySegment characters = send(string, "UTF8String");
    return isNil(characters)
        ? Optional.empty()
        : Optional.of(characters.reinterpret(Long.MAX_VALUE).getString(0));
  }

  // --- Messages --------------------------------------------------------------

  /** Returns the selector of a message that an object answers to; fails for another one. */
  private static MemorySegment checked(MemorySegment to, String name) throws Throwable {
    if (!answers(to, name)) {
      throw new IllegalStateException("no answer to " + name);
    }
    return selector(name);
  }

  /** Whether an object, which is not nil, answers to a message. */
  static boolean answers(MemorySegment to, String name) {
    try {
      return (boolean)
          Z_P.invokeExact(present(to, name), selector("respondsToSelector:"), selector(name));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment send(MemorySegment to, String name) {
    try {
      return (MemorySegment) P.invokeExact(to, checked(to, name));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment send(MemorySegment to, String name, MemorySegment a) {
    try {
      return (MemorySegment) P_P.invokeExact(to, checked(to, name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment send(MemorySegment to, String name, MemorySegment a, MemorySegment b) {
    try {
      return (MemorySegment) P_PP.invokeExact(to, checked(to, name), a, b);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment send(
      MemorySegment to, String name, MemorySegment a, MemorySegment b, MemorySegment c) {
    try {
      return (MemorySegment) P_PPP.invokeExact(to, checked(to, name), a, b, c);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment send(MemorySegment to, String name, double a) {
    try {
      return (MemorySegment) P_D.invokeExact(to, checked(to, name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static MemorySegment send(MemorySegment to, String name, long a) {
    try {
      return (MemorySegment) P_J.invokeExact(to, checked(to, name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static long number(MemorySegment to, String name) {
    try {
      return (long) J.invokeExact(to, checked(to, name));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static long number(MemorySegment to, String name, long a) {
    try {
      return (long) J_J.invokeExact(to, checked(to, name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static double decimal(MemorySegment to, String name) {
    try {
      return (double) D.invokeExact(to, checked(to, name));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static boolean flag(MemorySegment to, String name) {
    try {
      return (boolean) Z.invokeExact(to, checked(to, name));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(MemorySegment to, String name) {
    try {
      V.invokeExact(to, checked(to, name));
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(MemorySegment to, String name, MemorySegment a) {
    try {
      V_P.invokeExact(to, checked(to, name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(MemorySegment to, String name, MemorySegment a, MemorySegment b) {
    try {
      V_PP.invokeExact(to, checked(to, name), a, b);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(MemorySegment to, String name, long a) {
    try {
      V_J.invokeExact(to, checked(to, name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(MemorySegment to, String name, long a, MemorySegment b) {
    try {
      V_JP.invokeExact(to, checked(to, name), a, b);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(
      MemorySegment to,
      String name,
      MemorySegment a,
      MemorySegment b,
      MemorySegment c,
      MemorySegment d) {
    try {
      V_PPPP.invokeExact(to, checked(to, name), a, b, c, d);
    } catch (Throwable e) {
      throw failure(e);
    }
  }

  static void run(MemorySegment to, String name, boolean a) {
    try {
      V_Z.invokeExact(to, checked(to, name), a);
    } catch (Throwable e) {
      throw failure(e);
    }
  }
}
