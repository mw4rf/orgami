package orgami.checks;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.module.ModuleDescriptor;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * The modules that carry production code (plan/ARCHITECTURE.md §1) and their compiled classes.
 *
 * <p>The classes are only read here as bytes, from paths that the build gives. Those of {@code app}
 * and {@code cli} are not on the class path of the tests; those of {@code engine} and below are,
 * for the readers that {@link SampleNames} uses.
 */
enum ProductionModule {
  ORG_CORE("org-core", "orgami.orgcore"),
  STORE("store", "orgami.store"),
  ENGINE("engine", "orgami.engine"),
  APP("app", "orgami.app"),
  CLI("cli", "orgami.cli");

  private static final String CLASSES_PROPERTY_PREFIX = "orgami.classes.";
  private static final String DESCRIPTOR_FILE = "module-info.class";

  /** Name of the Gradle project, which is also its directory. */
  final String project;

  /** Name of the Java module. */
  final String moduleName;

  ProductionModule(String project, String moduleName) {
    this.project = project;
    this.moduleName = moduleName;
  }

  /** Parses every class of the module except its descriptor. */
  List<ClassReferences> classes() {
    return classFiles().stream()
        .filter(file -> !file.endsWith(DESCRIPTOR_FILE))
        .map(file -> ClassReferences.parse(read(file)))
        .toList();
  }

  /** Reads the module descriptor. Fails unless the module has exactly one. */
  ModuleDescriptor descriptor() {
    List<Path> files =
        classFiles().stream().filter(file -> file.endsWith(DESCRIPTOR_FILE)).toList();
    if (files.size() != 1) {
      throw new IllegalStateException(files.size() + " module descriptors in " + project);
    }
    return ModuleDescriptor.read(ByteBuffer.wrap(read(files.getFirst())));
  }

  private List<Path> classFiles() {
    String property = CLASSES_PROPERTY_PREFIX + project;
    String directories = System.getProperty(property);
    if (directories == null) {
      throw new IllegalStateException(property + " is not set; run the tests with ./og");
    }
    List<Path> files = new ArrayList<>();
    for (String directory : directories.split(File.pathSeparator)) {
      try (Stream<Path> tree = Files.walk(Path.of(directory))) {
        tree.filter(file -> file.toString().endsWith(".class")).sorted().forEach(files::add);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
    return files;
  }

  private static byte[] read(Path file) {
    try {
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
