package orgami.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OracleCaseTest {
  private static final LocalDateTime TIME = LocalDateTime.of(2024, 2, 29, 14, 5);

  @TempDir Path directory;

  @Test
  void caseWithoutStepsIsItsOnlyStep() throws IOException {
    OracleCase oracleCase =
        read(
            """
            (:time "2024-02-29 14:05" :target "Walk" :at "o|ne" :command org-x
             :arguments (nil 65 "b") :prefix (4) :input "a RET" :note "Fine.\\nTwo" :file "other.org" :type "New" :fails "No"
             :ids ("i" "j") :settings "a = 1" :unchanged t :profiles (org-defaults))
            """);

    assertEquals(
        List.of(
            new OracleCase.Step(
                TIME,
                "other.org",
                Optional.of("Walk"),
                Optional.of("o|ne"),
                "org-x",
                Optional.of(List.of(new LispReader.Symbol("nil"), 65L, "b")),
                Optional.of(List.of(4L)),
                Optional.of("a RET"),
                Optional.of(new OracleCase.Note(Optional.of("Fine.\nTwo"))),
                Optional.of("New"),
                Optional.of("No"))),
        oracleCase.steps());
    assertEquals(List.of("i", "j"), oracleCase.ids());
    assertEquals(Optional.of("a = 1"), oracleCase.settings());
    assertTrue(oracleCase.unchanged());
  }

  @Test
  void stepsInheritTargetAndTime() throws IOException {
    OracleCase oracleCase =
        read(
            """
            (:time "2024-02-29 14:05" :target "Walk"
             :steps ((:command a)
                     (:command b :arguments nil :time "2024-03-01 09:00" :target "Run" :prefix -3)
                     (:command c :arguments () :target nil :note cancel))
             :profiles (org-defaults))
            """);
    LocalDateTime later = LocalDateTime.of(2024, 3, 1, 9, 0);

    assertEquals(
        List.of(
            step(TIME, Optional.of("Walk"), "a", Optional.empty(), Optional.empty(), false),
            step(later, Optional.of("Run"), "b", Optional.of(List.of()), Optional.of(-3L), false),
            step(later, Optional.empty(), "c", Optional.of(List.of()), Optional.empty(), true)),
        oracleCase.steps());
  }

  @Test
  void absentKeysAreEmpty() throws IOException {
    OracleCase oracleCase =
        read("(:time \"2024-02-29 14:05\" :target nil :command a :profiles (org-defaults))");

    assertEquals(
        List.of(step(TIME, Optional.empty(), "a", Optional.empty(), Optional.empty(), false)),
        oracleCase.steps());
    assertEquals(List.of(), oracleCase.ids());
    assertEquals(Optional.empty(), oracleCase.settings());
    assertFalse(oracleCase.unchanged());
  }

  @Test
  void variablesKeepTheirLispValue() throws IOException {
    OracleCase oracleCase = read("(:variables ((org-a t) (org-b \"x\")))");

    assertEquals(Map.of("org-a", new LispReader.Symbol("t"), "org-b", "x"), oracleCase.variables());
  }

  @Test
  void otherFilesAreReadPerProfile() throws IOException {
    write("files/target.org", "* T\n");
    write("expected/target.org", "* T\n** Walk\n");
    write("expected/sub/new.org", "* New\n");
    write("expected.other/sub/new.org", "* Other\n");
    OracleCase oracleCase = new OracleCase(directory);

    assertEquals(Map.of("target.org", "* T\n"), oracleCase.files());
    assertEquals(
        Map.of("target.org", "* T\n** Walk\n", "sub/new.org", "* New\n"),
        oracleCase.expectedFiles("first"));
    assertEquals(
        Map.of("target.org", "* T\n** Walk\n", "sub/new.org", "* Other\n"),
        oracleCase.expectedFiles("other"));
  }

  @Test
  void caseWithOneFileHasNoOtherFiles() throws IOException {
    assertEquals(Map.of(), new OracleCase(directory).files());
    assertEquals(Map.of(), new OracleCase(directory).expectedFiles("any"));
  }

  private void write(String name, String text) throws IOException {
    Path file = directory.resolve(name);
    Files.createDirectories(file.getParent());
    Files.writeString(file, text);
  }

  private static OracleCase.Step step(
      LocalDateTime time,
      Optional<String> target,
      String command,
      Optional<List<?>> arguments,
      Optional<Object> prefix,
      boolean cancelled) {
    return new OracleCase.Step(
        time,
        "input.org",
        target,
        Optional.empty(),
        command,
        arguments,
        prefix,
        Optional.empty(),
        cancelled ? Optional.of(new OracleCase.Note(Optional.empty())) : Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  private OracleCase read(String form) throws IOException {
    Files.writeString(directory.resolve("case.el"), form);
    return new OracleCase(directory);
  }
}
