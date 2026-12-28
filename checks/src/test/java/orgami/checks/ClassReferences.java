package orgami.checks;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.classfile.constantpool.StringEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Everything that one class file refers to, read from its bytes without loading the class.
 *
 * <p>The constant pool is read rather than the instructions, because it is the complete list: it
 * also holds method references, annotations, generic signatures and the declared types of members
 * that no instruction uses. What the compiler drops cannot be seen: an unused import (removed by
 * the formatter anyway) and the origin of an inlined constant.
 *
 * @param className binary name of the class
 * @param references what it refers to, in the order of the constant pool
 */
record ClassReferences(String className, Set<Reference> references) {
  /** A class name with a package inside a descriptor or a generic signature. */
  private static final Pattern CLASS_IN_DESCRIPTOR =
      Pattern.compile("L([^;<>:.\\[(/]+(?:/[^;<>:.\\[(/]+)+)");

  static ClassReferences parse(byte[] classFile) {
    ClassModel model = ClassFile.of().parse(classFile);
    Set<Reference> references = new LinkedHashSet<>();
    model.superclass().ifPresent(type -> references.add(new Reference.Supertype(name(type))));
    model.interfaces().forEach(type -> references.add(new Reference.Supertype(name(type))));

    // Descriptors, signatures and annotations are plain UTF-8 entries, but so is the text of the
    // string constants, which must not be mistaken for them.
    Set<Utf8Entry> texts = new HashSet<>();
    for (PoolEntry entry : model.constantPool()) {
      if (entry instanceof StringEntry string) {
        texts.add(string.utf8());
      }
    }
    for (PoolEntry entry : model.constantPool()) {
      switch (entry) {
        case ClassEntry type -> {
          String internalName = type.asInternalName();
          if (internalName.startsWith("[")) {
            addTypes(internalName, references);
          } else {
            references.add(new Reference.Type(name(type)));
          }
        }
        case MemberRefEntry member ->
            references.add(
                new Reference.Member(
                    name(member.owner()),
                    member.name().stringValue(),
                    member.type().stringValue()));
        case StringEntry string -> references.add(new Reference.Text(string.stringValue()));
        case Utf8Entry utf8 when !texts.contains(utf8) -> addTypes(utf8.stringValue(), references);
        default -> {
          // The other entries only combine the ones above, or are numbers.
        }
      }
    }
    return new ClassReferences(name(model.thisClass()), references);
  }

  private static void addTypes(String descriptor, Set<Reference> references) {
    Matcher matcher = CLASS_IN_DESCRIPTOR.matcher(descriptor);
    while (matcher.find()) {
      references.add(new Reference.Type(matcher.group(1).replace('/', '.')));
    }
  }

  private static String name(ClassEntry type) {
    return type.asInternalName().replace('/', '.');
  }
}
