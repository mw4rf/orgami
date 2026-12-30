package orgami.checks.samples;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.DynamicCallSiteDesc;
import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantBootstraps;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandleProxies;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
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

  static final class UnreflectsMethod {
    static MethodHandle find(Method method) throws IllegalAccessException {
      return MethodHandles.lookup().unreflect(method);
    }
  }

  static final class DefinesClassWithLookup {
    static Class<?> define(byte[] bytes) throws IllegalAccessException {
      return MethodHandles.lookup().defineClass(bytes);
    }
  }

  static final class DefinesHiddenClass {
    static Object define(byte[] bytes) throws IllegalAccessException {
      return MethodHandles.lookup().defineHiddenClass(bytes, true);
    }
  }

  static final class LoadsTypesOfDescriptor {
    static MethodType load(String descriptor) {
      return MethodType.fromMethodDescriptorString(descriptor, null);
    }
  }

  static final class ResolvesClassDescription {
    static Class<?> load(String name) throws ReflectiveOperationException {
      return ClassDesc.of(name).resolveConstantDesc(MethodHandles.lookup());
    }
  }

  static final class ResolvesAnyDescription {
    static Object load(ConstantDesc description) throws ReflectiveOperationException {
      return description.resolveConstantDesc(MethodHandles.lookup());
    }
  }

  static final class ResolvesCallSite {
    static CallSite load(DynamicCallSiteDesc description) throws Throwable {
      return description.resolveCallSiteDesc(MethodHandles.lookup());
    }
  }

  static final class GetsStaticFinal {
    static Object get(String name) {
      return ConstantBootstraps.getStaticFinal(MethodHandles.lookup(), name, String.class);
    }
  }

  static final class GetsEnumConstant {
    static Object get(String name) {
      return ConstantBootstraps.enumConstant(MethodHandles.lookup(), name, Thread.State.class);
    }
  }

  static final class FindsField {
    static VarHandle find(String name, Class<?> type) {
      return ConstantBootstraps.fieldVarHandle(
          MethodHandles.lookup(), name, VarHandle.class, type, int.class);
    }
  }

  static final class FindsStaticField {
    static VarHandle find(String name, Class<?> type) {
      return ConstantBootstraps.staticFieldVarHandle(
          MethodHandles.lookup(), name, VarHandle.class, type, int.class);
    }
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
