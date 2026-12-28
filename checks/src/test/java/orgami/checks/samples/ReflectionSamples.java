package orgami.checks.samples;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandleProxies;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.ServiceLoader;
import java.util.function.Function;

/** One offence against A3 per nested class. Never executed: the tests read the class files. */
final class ReflectionSamples {
  private ReflectionSamples() {}

  static final class ImportsReflectionType {
    static boolean isFinal(int modifiers) {
      return Modifier.isFinal(modifiers);
    }
  }

  static final class CallsForName {
    static Class<?> load(String name) throws ClassNotFoundException {
      return Class.forName(name);
    }
  }

  static final class ForNameAsMethodReference {
    interface Loader {
      Class<?> load(String name) throws ClassNotFoundException;
    }

    static final Loader LOADER = Class::forName;
  }

  static final class CallsNewInstance {
    @SuppressWarnings("deprecation")
    static Object create(Class<?> type) throws ReflectiveOperationException {
      return type.newInstance();
    }
  }

  static final class UsesServiceLoader {
    static Object first() {
      return ServiceLoader.load(Runnable.class).iterator().next();
    }
  }

  /** The type is only declared: no instruction refers to it. */
  static final class DeclaresServiceLoader {
    ServiceLoader<Runnable> unused;
  }

  /** The type is only a type argument, which erasure removes from the descriptor. */
  static final class ServiceLoaderAsTypeArgument {
    List<ServiceLoader<Runnable>> unused;
  }

  static final class ExtendsClassLoader extends ClassLoader {
    Class<?> define(byte[] bytes) {
      return defineClass(null, bytes, 0, bytes.length);
    }
  }

  static final class CallsLoadClass {
    static Class<?> load(String name) throws ClassNotFoundException {
      return ClassLoader.getSystemClassLoader().loadClass(name);
    }
  }

  static final class UsesLookup {
    static MethodHandle find() throws ReflectiveOperationException {
      return MethodHandles.lookup()
          .findVirtual(String.class, "length", MethodType.methodType(int.class));
    }
  }

  static final class BindsMethod {
    static MethodHandle find(String receiver) throws ReflectiveOperationException {
      return MethodHandles.lookup().bind(receiver, "length", MethodType.methodType(int.class));
    }
  }

  static final class BindAsMethodReference {
    interface Finder {
      MethodHandle find(Object receiver, String name, MethodType type)
          throws ReflectiveOperationException;
    }

    static final Finder FINDER = MethodHandles.lookup()::bind;
  }

  /** No pattern names the method: its descriptor names a type of {@code java.lang.reflect}. */
  static final class ReflectsHandle {
    static Object reflect(MethodHandle handle) {
      return MethodHandles.reflectAs(Method.class, handle);
    }
  }

  static final class ImplementsInterfaceWithHandle {
    static Runnable create(MethodHandle handle) {
      return MethodHandleProxies.asInterfaceInstance(Runnable.class, handle);
    }
  }

  static final class HiddenInLambda {
    static final Function<Class<?>, Object> METHODS = type -> type.getDeclaredMethods().length;
  }
}
