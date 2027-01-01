package orgami.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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

  /**
   * The corpus command reads real files, so it must not reach the one class that A4 lets write: it
   * uses no class of {@code store}, and none of those that its classes name, one after the other,
   * is that writer.
   */
  @Test
  void theCorpusCommandCannotReachAFileWriter() {
    List<ClassReferences> classes =
        ProductionModule.CLI.classes().stream()
            .filter(type -> type.className().startsWith("orgami.cli.corpus."))
            .toList();
    ClassRule rule =
        new ClassRule(
            "A4",
            "the corpus command only reads, plan/TESTING.md §10",
            Set.of(ProductionModule.CLI),
            Set.of(),
            List.of("orgami.store.*"),
            List.of());

    assertFalse(classes.isEmpty(), "no class");
    for (ClassReferences type : classes) {
      assertEquals(List.of(), rule.check(ProductionModule.CLI, type));
    }
    assertEquals(Set.of("orgami.store/orgami.store.RealFileOps"), ArchitectureRules.FILE_WRITERS);
    Set<String> reached = reachable(classes.stream().map(ClassReferences::className).toList());
    assertTrue(reached.contains("orgami.engine.view.WorkspaceAgenda"), "the engine is reached");
    assertFalse(reached.contains("orgami.store.RealFileOps"));
    // The search finds the writer from where it can be reached.
    assertTrue(reachable(List.of("orgami.store.Workspace")).contains("orgami.store.RealFileOps"));
  }

  /** A11 names methods and classes of orgami, which a change of name would leave idle. */
  @Test
  void theRuleOfTheSettingsFileNamesWhatExists() {
    ClassRule everywhere =
        new ClassRule(
            "A11",
            "without its exemptions",
            Set.of(ProductionModule.ENGINE),
            Set.of(),
            ArchitectureRules.A11_STYLE_SHEETS.forbidden(),
            List.of());

    assertEquals(
        Set.of("palette", "stylesheet"),
        ProductionModule.ENGINE.classes().stream()
            .flatMap(type -> everywhere.check(ProductionModule.ENGINE, type).stream())
            .map(violation -> violation.offence().replaceAll(".*ApplicationFile\\.|\\(.*", ""))
            .collect(Collectors.toSet()));
    Set<String> engine =
        ProductionModule.ENGINE.classes().stream()
            .map(type -> ProductionModule.ENGINE.moduleName + "/" + type.className())
            .collect(Collectors.toSet());
    assertTrue(engine.containsAll(ArchitectureRules.SETTINGS_FILE_PURE));
  }

  /** Returns the production classes that some classes name, directly or through others. */
  private static Set<String> reachable(List<String> from) {
    Map<String, ClassReferences> production =
        Stream.of(ProductionModule.values())
            .flatMap(module -> module.classes().stream())
            .collect(Collectors.toMap(ClassReferences::className, type -> type));
    Set<String> reached = new HashSet<>();
    Deque<String> waiting = new ArrayDeque<>(from);
    while (!waiting.isEmpty()) {
      String name = waiting.pop();
      if (production.containsKey(name) && reached.add(name)) {
        for (Reference reference : production.get(name).references()) {
          if (reference instanceof Reference.Type(String type)) {
            waiting.push(type);
          }
        }
      }
    }
    return reached;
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
