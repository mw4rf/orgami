package orgami.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Runs the architecture rules on the compiled production code (plan/TESTING.md §7). */
class ArchitectureTest {
  @Test
  void productionCodeFollowsTheRules() {
    List<Violation> violations = new ArrayList<>();
    for (ProductionModule module : ProductionModule.values()) {
      violations.addAll(ArchitectureRules.A1_MODULES.check(module, module.descriptor()));
      for (ClassReferences type : module.classes()) {
        for (ClassRule rule : ArchitectureRules.CLASS_RULES) {
          violations.addAll(rule.check(module, type));
        }
      }
    }

    if (!violations.isEmpty()) {
      fail(
          violations.size()
              + " architecture violation(s), see plan/TESTING.md §7:\n  "
              + violations.stream().map(Violation::toString).collect(Collectors.joining("\n  ")));
    }
  }

  // The tests below prove that the one above does not pass on nothing.

  @ParameterizedTest
  @EnumSource
  void moduleIsScanned(ProductionModule module) {
    List<ClassReferences> classes = module.classes();

    assertEquals(module.moduleName, module.descriptor().name());
    assertFalse(classes.isEmpty(), "no class");
    for (ClassReferences type : classes) {
      assertTrue(type.className().startsWith(module.moduleName + "."), type.className());
      assertFalse(type.references().isEmpty(), () -> "nothing read from " + type.className());
    }
  }

  @Test
  void everyProjectWithProductionCodeIsScanned() throws IOException {
    Set<String> projects;
    try (Stream<Path> children = Files.list(Repository.root())) {
      projects =
          children
              .filter(directory -> Files.isDirectory(directory.resolve("src/main")))
              .map(directory -> directory.getFileName().toString())
              .collect(Collectors.toSet());
    }

    assertEquals(
        Stream.of(ProductionModule.values())
            .map(module -> module.project)
            .collect(Collectors.toSet()),
        projects);
  }
}
