package orgami.checks;

import java.lang.constant.MethodTypeDesc;

/**
 * Something that a class file refers to outside itself. Names are binary names with dots, for
 * example {@code java.util.Map$Entry}.
 */
sealed interface Reference {
  /** A class or interface, wherever it is named: code, declaration, generics or annotation. */
  record Type(String name) implements Reference {
    @Override
    public String toString() {
      return name;
    }
  }

  /** The direct superclass or a direct superinterface. */
  record Supertype(String name) implements Reference {
    @Override
    public String toString() {
      return "extends " + name;
    }
  }

  /**
   * A field or method that is used, called or taken as a method reference.
   *
   * @param owner the class named by the compiler, which is the static type of the receiver and not
   *     necessarily the class that declares the member
   * @param name the member name, {@code <init>} for a constructor
   * @param descriptor the descriptor in class-file syntax
   */
  record Member(String owner, String name, String descriptor) implements Reference {
    @Override
    public String toString() {
      String member = owner + "." + name;
      return descriptor.startsWith("(")
          ? member + MethodTypeDesc.ofDescriptor(descriptor).displayDescriptor()
          : member;
    }
  }

  /** A string constant used by the code. */
  record Text(String value) implements Reference {
    @Override
    public String toString() {
      return '"' + value + '"';
    }
  }
}
