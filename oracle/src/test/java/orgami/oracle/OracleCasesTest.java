package orgami.oracle;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Checks the committed cases themselves; the engine replays them. Needs no Emacs. */
class OracleCasesTest {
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
