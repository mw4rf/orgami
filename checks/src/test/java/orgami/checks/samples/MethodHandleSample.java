package orgami.checks.samples;

import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;

/**
 * The neighbours of the look-ups that A3 forbids, allowed everywhere: they take a method handle or
 * a class that the code already holds, and find nothing by name. The native call-backs of DEC-024
 * need the combinators. Never executed: the tests read the class file.
 */
final class MethodHandleSample {
  static final VarHandle ELEMENTS = MethodHandles.arrayElementVarHandle(int[].class);

  private MethodHandleSample() {}

  static MethodHandle combine(MethodHandle target, Object receiver) {
    MethodHandle bound = MethodHandles.insertArguments(target.bindTo(receiver), 0, "a");
    return MethodHandles.dropArguments(MethodHandles.dropReturn(bound), 0, long.class);
  }

  static Class<?> initialize(Class<?> type) throws IllegalAccessException {
    MethodHandles.Lookup lookup = MethodHandles.lookup();
    return lookup.ensureInitialized(lookup.accessClass(type));
  }

  /** A name that is only described, and never looked up. */
  static String describe(String name) {
    return MethodTypeDesc.of(ClassDesc.of(name)).displayDescriptor()
        + MethodType.methodType(int.class).toMethodDescriptorString();
  }
}
