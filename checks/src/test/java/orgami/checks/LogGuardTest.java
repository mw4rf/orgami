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
import orgami.checks.LogGuard.Key;
import orgami.checks.LogGuard.Report;

/** Runs {@link LogGuard} on the production code, and shows on small sources what it finds. */
class LogGuardTest {
  /**
   * Where a text becomes a value of the log. Add a line only for a text that the program itself has
   * chosen, whatever the user's files and preferences say.
   */
  private static final List<Key> KEYS =
      List.of(
          new Key("Transactions.java", "request.name()", "checked by WriteRequest; a constant"),
          new Key("FileCommands.java", "operation", "name of a FileOperation; a constant"),
          new Key("RefusalCodes.java", "key", "key of an operation's refusal; a constant"),
          new Key("RefusalCodes.java", "reason.key()", "checked by WritePolicy; a constant"),
          new Key("RefusalCodes.java", "exception", "name of a class"),
          new Key("RefusalCodes.java", "reason.getClass().getSimpleName()", "name of a class"),
          new Key("Incident.java", "finished.operation()", "name of an operation; a constant"),
          new Key("Incident.java", "rehearsed.operation()", "name of an operation; a constant"),
          new Key("Incident.java", "\"\"", "no operation"),
          new Key("Address.java", "key", "12 hexadecimal digits of a hash"),
          new Key(
              "GitProcess.java",
              "GitCommand.of(arguments).word()",
              "word of a command of the closed list; a constant"));

  @TempDir private Path directory;

  @Test
  void noLineOfTheLogCanHoldATextOfAFile() throws IOException {
    Report report =
        new LogGuard(KEYS)
            .scan(
                Repository.root(),
                Stream.of(ProductionModule.values()).map(module -> module.project).toList());

    if (!report.findings().isEmpty()) {
      fail(
          "Log lines that could hold a text of a file (AGENTS.md §2 rule 2):\n  "
              + report.findings().stream()
                  .map(Object::toString)
                  .collect(Collectors.joining("\n  ")));
    }
    // It does not pass on nothing.
    assertTrue(report.logCalls() > 25, () -> report.logCalls() + " lines");
    Set<Key> unused = new HashSet<>(KEYS);
    unused.removeAll(report.usedKeys());
    assertEquals(Set.of(), unused, "remove them from KEYS");
  }

  private Report scan(String body) throws IOException {
    Path file = directory.resolve("m/src/main/java/A.java");
    Files.createDirectories(file.getParent());
    Files.writeString(
        file, "class A {\n  private static final Log LOG = Log.of(A.class);\n" + body);
    return new LogGuard(List.of(new Key("A.java", "request.name()", "test")))
        .scan(directory, List.of("m"));
  }

  @Test
  void aLineOfFixedWordsAndValuesPasses() throws IOException {
    Report report =
        scan(
            """
              void a(Request request) {
                LOG.info("{0}: " + "written, {1} bytes", LogValue.key(request.name()), number(3));
                LOG.debug("nothing");
              }
            }
            """);

    assertEquals(List.of(), report.findings());
    assertEquals(2, report.logCalls());
    assertEquals(1, report.usedKeys().size());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "void a(String title) { LOG.info(\"wrote \" + title); }",
        "void a(String title) { LOG.info(title); }",
        "void a(String title) { LOG.info(\"wrote %s\".formatted(title)); }",
        "void a(String title) { A.LOG.info(title); }",
        "void a(String title) { Log.of(A.class).error(title); }",
        "void a(Log other, String title) { other.warning(title); }",
        "void a(java.util.List<String> titles) { titles.forEach(LOG::info); }",
        "void a(String title) { LOG.info(\"wrote {0}\", LogValue.key(title)); }",
        "Object a(java.util.List<String> t) { return t.stream().map(LogValue::key).toList(); }",
        "void a() { LOG.info(\"wrote {0}\"); }",
        "void a() { LOG.info(\"wrote\", number(1)); }",
        "void a() { LOG.info(\"wrote {1}\", number(1)); }",
        "Object a() { return System.getLogger(\"a\"); }",
        "System.Logger a;",
        "java.util.logging.Logger a;",
      })
  void whatCouldHoldATextIsFound(String member) throws IOException {
    Report report = scan("\n  " + member + "\n}\n");

    assertTrue(!report.findings().isEmpty());
    assertTrue(
        report.findings().stream()
            .allMatch(finding -> finding.toString().startsWith("m/src/main/java/A.java:4: ")),
        () -> "" + report.findings());
  }
}
