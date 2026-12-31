package orgami.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.checks.OtherProgramGuard.Allowed;
import orgami.checks.OtherProgramGuard.Report;
import orgami.checks.OtherProgramGuard.Way;

/** Runs {@link OtherProgramGuard} on the code, and shows on small sources what it finds. */
class OtherProgramGuardTest {
  /** What may start another program. Each new line is a door out of the application. */
  private static final List<Allowed> ALLOWED =
      List.of(
          new Allowed(
              "app/src/main/java/orgami/app/platform/LinkOpener.java",
              Way.HOST_SERVICES,
              "opens an address that WebAddress has made or a file that AttachedFile lets through:"
                  + " LinkOpener.checked sees to it"),
          new Allowed(
              "app/src/main/java/orgami/app/platform/FileRevealer.java",
              Way.PROCESS_BUILDER,
              "shows a file or a folder in the file manager, which opens nothing of it:"
                  + " FileRevealer.checked looks that the folder is one"),
          new Allowed(
              "engine/src/main/java/orgami/engine/git/GitEnvironment.java",
              Way.PROCESS_BUILDER,
              "asks the user's login shell for ten variables, with a line of the code"),
          new Allowed(
              "engine/src/main/java/orgami/engine/git/GitProcess.java",
              Way.PROCESS_BUILDER,
              "describes a run of git, with the arguments of the code"),
          new Allowed(
              "engine/src/main/java/orgami/engine/git/ProcessStarter.java",
              Way.PROCESS_BUILDER,
              "starts what GitProcess describes; tests replace it"));

  @TempDir private Path directory;

  @Test
  void onlyTheReviewedFilesStartAnotherProgram() throws IOException {
    Report report =
        new OtherProgramGuard(ALLOWED)
            .scan(
                Repository.root(),
                Stream.concat(
                        Stream.of(ProductionModule.values()).map(module -> module.project),
                        Stream.of("checks"))
                    .toList());

    if (!report.findings().isEmpty()) {
      fail(
          "Another program could be started here (AGENTS.md §4):\n  "
              + report.findings().stream()
                  .map(Object::toString)
                  .collect(Collectors.joining("\n  ")));
    }
    // It does not pass on nothing.
    assertTrue(report.files() > 500, () -> report.files() + " files");
    Set<Allowed> unused = new HashSet<>(ALLOWED);
    unused.removeAll(report.used());
    assertEquals(Set.of(), unused, "remove them from ALLOWED");
  }

  private List<String> scan(String sources, String text) throws IOException {
    Path file = directory.resolve("m/src/" + sources + "/java/A.java");
    Files.createDirectories(file.getParent());
    Files.writeString(file, text);
    return new OtherProgramGuard(
            List.of(new Allowed("m/src/main/java/B.java", Way.PROCESS_BUILDER, "test")))
        .scan(directory, List.of("m")).findings().stream().map(Object::toString).toList();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "class A {\n  Object a = getHostServices(); }",
        "class A {\n  void a(X x) { x.showDocument(\"a\"); } }",
        "class A {\n  X a = services::showDocument; }",
        "class A {\n  javafx.application.HostServices a; }",
        "\nimport java.awt.Desktop; class A {}",
        "\nimport java.awt.*; class A {}",
        "class A {\n  Object a = java.awt.Desktop.getDesktop(); }",
        "class A {\n  Object a = new ProcessBuilder(\"a\"); }",
        "class A {\n  Object a = new java.lang.ProcessBuilder(\"a\"); }",
        "class A {\n  X a = ProcessBuilder::start; }",
        "class A {\n  Object a = Runtime.getRuntime().exec(\"a\"); }",
        "class A {\n  void a(Runtime r) { r.exec(\"a\"); } }",
        "class A {\n  X a = Runtime.getRuntime()::exec; }"
      })
  void whatStartsAProgramIsFoundInProductionCode(String text) throws IOException {
    assertEquals(List.of("m/src/main/java/A.java:2"), scan("main", text));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "class A {\n  Object a = LinkOpener.SYSTEM; }",
        "class A {\n  Object a = orgami.app.platform.LinkOpener.SYSTEM; }",
        "\nimport static orgami.app.platform.LinkOpener.SYSTEM; class A {}",
        "\nimport static orgami.app.platform.LinkOpener.*; class A {}",
        "class A {\n  Object a = FileRevealer.SYSTEM; }",
        "\nimport static orgami.app.platform.FileRevealer.*; class A {}",
        "class A {\n  Object a = new LinkOpener.Host().getHostServices(); }"
      })
  void theOpenerOfTheSystemIsFoundInTestCode(String text) throws IOException {
    assertEquals(List.of("m/src/test/java/A.java:2"), scan("test", text));
  }

  @Test
  void otherNamesAndWordsPass() throws IOException {
    assertEquals(
        List.of(),
        scan(
            "main",
            "/** getHostServices */ class A { String a = \"ProcessBuilder\";"
                + " Object b = LinkOpener.SYSTEM; int execute; java.awt.Color c; }"));
    assertEquals(
        List.of(),
        scan(
            "test",
            "class A { Object a = new ProcessBuilder(\"git\"); Object b = ProcessStarter.SYSTEM; }"));
  }
}
