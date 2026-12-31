package orgami.cli.apply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.ConstantInstruction;
import java.net.URISyntaxException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import orgami.engine.operations.InTurn;
import orgami.engine.operations.Operation;
import orgami.engine.operations.RefileToNote;
import orgami.engine.operations.Unchanged;
import orgami.engine.operations.WithIdentifiers;

class OperationTableTest {
  /** They run other operations, and have the name of what they run. */
  private static final Set<String> CARRIERS =
      Set.of(
          internalName(InTurn.class),
          internalName(RefileToNote.class),
          internalName(Unchanged.class),
          internalName(WithIdentifiers.class));

  private static final String OPERATION = internalName(Operation.class);

  /**
   * Looks at the compiled classes of the engine, so that an operation that somebody adds is seen
   * without being declared anywhere.
   */
  @Test
  void everyOperationOfTheEngineIsInTheTable() throws IOException, URISyntaxException {
    Path engine =
        Path.of(Operation.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    TreeMap<String, String> names = new TreeMap<>();
    if (Files.isDirectory(engine)) {
      addNames(engine, names);
    } else {
      try (FileSystem jar = FileSystems.newFileSystem(engine)) {
        addNames(jar.getPath("/"), names);
      }
    }
    // It is a part of rename-file, and of no use without the file that moves.
    assertTrue(names.remove("change-paths") != null);
    assertTrue(names.size() > 30, "operations found: " + names.size());
    assertEquals(new TreeSet<>(names.keySet()), new TreeSet<>(OperationTable.BY_NAME.keySet()));
  }

  private static void addNames(Path root, TreeMap<String, String> names) throws IOException {
    try (Stream<Path> tree = Files.walk(root)) {
      for (Path file : tree.filter(path -> path.toString().endsWith(".class")).toList()) {
        ClassModel type = ClassFile.of().parse(Files.readAllBytes(file));
        if (CARRIERS.contains(type.thisClass().asInternalName())) {
          assertEquals(List.of(), constants(type));
        } else if (type.interfaces().stream()
            .anyMatch(it -> it.asInternalName().equals(OPERATION))) {
          String other = names.put(name(type), type.thisClass().asInternalName());
          assertEquals(null, other, "two operations with one name");
        }
      }
    }
  }

  private static String internalName(Class<?> type) {
    return type.getName().replace('.', '/');
  }

  /** Returns the only constant that the method {@code name} has. */
  private static String name(ClassModel type) {
    List<String> constants = constants(type);
    assertEquals(1, constants.size(), type.thisClass().asInternalName());
    return constants.getFirst();
  }

  private static List<String> constants(ClassModel type) {
    return type.methods().stream()
        .filter(method -> method.methodName().equalsString("name"))
        .filter(method -> method.methodType().equalsString("()Ljava/lang/String;"))
        .flatMap(OperationTableTest::constants)
        .toList();
  }

  private static Stream<String> constants(MethodModel method) {
    return method
        .code()
        .orElseThrow()
        .elementStream()
        .filter(ConstantInstruction.class::isInstance)
        .map(element -> ((ConstantInstruction) element).constantValue())
        .filter(String.class::isInstance)
        .map(String.class::cast);
  }
}
