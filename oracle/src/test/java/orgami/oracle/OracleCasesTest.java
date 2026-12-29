package orgami.oracle;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Compares orgami with the committed expectations. Needs no Emacs. */
class OracleCasesTest {
  /** {@code org-tags-column} under each profile, until orgami reads preferences (DEC-018). */
  private static final Map<String, Integer> TAGS_COLUMN =
      Map.of("org-defaults", -77, "sample-preferences", 0);

  @ParameterizedTest
  @ValueSource(strings = {"org-defaults", "sample-preferences"})
  void finishesTaskAndLogsTime(String profile) throws IOException {
    OracleCase oracleCase =
        new OracleCase(OracleFiles.directory().resolve("cases/todo-done-log-time"));
    assertEquals("org-todo", oracleCase.command());
    assertTrue(oracleCase.profiles().contains(profile));

    String actual =
        SetTodoStateStub.apply(
            oracleCase.input(),
            oracleCase.target().orElseThrow(),
            (String) oracleCase.arguments().getFirst(),
            oracleCase.time(),
            TAGS_COLUMN.get(profile));

    assertEquals(oracleCase.expected(profile), actual);
  }

  @Test
  void findsCases() throws IOException {
    assertFalse(OracleFiles.cases().isEmpty());
  }

  @ParameterizedTest
  @MethodSource("orgami.oracle.OracleFiles#cases")
  void unchangedSaysThatNothingIsWritten(OracleCase oracleCase) throws IOException {
    for (String profile : oracleCase.profiles()) {
      List<?> before = List.of(oracleCase.input(), oracleCase.files());
      List<?> after = List.of(oracleCase.expected(profile), oracleCase.expectedFiles(profile));
      if (oracleCase.unchanged()) {
        assertEquals(before, after);
      } else {
        assertNotEquals(before, after);
      }
    }
  }

  /** {@code cases/INDEX.md} says what each case settles. */
  @Test
  void indexListsEveryCaseOnce() throws IOException {
    List<String> listed =
        Files.readAllLines(OracleFiles.directory().resolve("cases/INDEX.md")).stream()
            .filter(line -> line.startsWith("| `"))
            .map(line -> line.substring(3, line.indexOf('`', 3)))
            .sorted()
            .toList();

    assertEquals(OracleFiles.cases().stream().map(OracleCase::name).sorted().toList(), listed);
  }

  @ParameterizedTest
  @MethodSource("orgami.oracle.OracleFiles#cases")
  void caseIsComplete(OracleCase oracleCase) throws IOException {
    assertAll(
        oracleCase::input,
        () ->
            assertTrue(
                oracleCase
                    .expectedFiles(oracleCase.profiles().getFirst())
                    .keySet()
                    .containsAll(oracleCase.files().keySet())),
        () -> assertFalse(oracleCase.profiles().isEmpty()),
        () -> assertTrue(Files.exists(oracleCase.directory().resolve("expected.org"))),
        oracleCase::settings,
        oracleCase::ids,
        oracleCase::variables,
        () -> assertFalse(oracleCase.steps().isEmpty()));
  }

  @Test
  void recordsTheBuildThatProducedTheExpectations() throws IOException {
    List<String> names =
        Files.readAllLines(OracleFiles.directory().resolve("cases/versions.txt")).stream()
            .filter(line -> !line.startsWith("#"))
            .map(line -> line.substring(0, line.indexOf(": ")))
            .toList();

    assertEquals(
        List.of(
            "emacs-version",
            "emacs-build-time",
            "emacs-repository-version",
            "system-configuration",
            "org-version"),
        names);
  }
}
