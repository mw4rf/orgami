package orgami.engine.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.Files;
import orgami.engine.diagnostics.Diagnostic.Kind;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/** Places are written "line:column-column", from 1 for the line and from 0 for the columns. */
class DiagnosticsTest {
  /** The columns were counted by a script that shares nothing with the engine. */
  @Test
  void eachDiagnosticHasItsPlace() {
    List<Diagnostic> found =
        found(
            Files.resource("/synthetic/diagnostics.toml"),
            Files.resource("/synthetic/diagnostics.org"));

    assertEquals(
        List.of(
            "INVALID_PROPERTY 2:8-12",
            "SETUP_FILE_IGNORED 6:13-29",
            "INVALID_PROPERTY 8:18-22",
            "INVALID_PROPERTY 11:20-24",
            "PROBABLE_KEYWORD 13:2-6",
            "PROBABLE_KEYWORD 14:2-6",
            "UNKNOWN_TAG 14:68-75",
            "INVALID_PROPERTY 19:8-11",
            "DAY_NAME_MISMATCH 23:23-26",
            "DAY_NAME_MISMATCH 25:43-46",
            "DAY_NAME_MISMATCH 27:21-24",
            "DAY_NAME_MISMATCH 27:57-61",
            "PLANNING_IN_BODY 31:2-37",
            "DUPLICATE_ID 36:5-41",
            "DUPLICATE_ID 40:5-41"),
        found.stream().map(DiagnosticsTest::place).toList());
    assertEquals(
        EnumSet.allOf(Kind.class),
        found.stream().map(Diagnostic::kind).collect(Collectors.toSet()));
  }

  /** plan/examples/DEMO-NOTES.md: one line shaped like planning, and six French day names. */
  @Test
  void theDemoFileHasTheDiagnosticsOfItsNotes() {
    List<Diagnostic> found =
        found(Files.resource("/demo/preferences.toml"), Files.resource("/demo/demo.org"));

    assertEquals(List.of(419), lines(found, Kind.PLANNING_IN_BODY));
    assertEquals(List.of(284, 290, 290, 1124, 1129, 1129), lines(found, Kind.DAY_NAME_MISMATCH));
    assertEquals(
        Set.of(Kind.PLANNING_IN_BODY, Kind.DAY_NAME_MISMATCH, Kind.PROBABLE_KEYWORD),
        found.stream().map(Diagnostic::kind).collect(Collectors.toSet()));
  }

  @Test
  void aDismissedWordIsNoProbableKeyword() {
    String preferences = Files.resource("/demo/preferences.toml");
    String dismissed = "\n[diagnostics]\nnot_keywords = [\"ALBA\", \"CPH\"]\n";
    String demo = Files.resource("/demo/demo.org");

    Set<String> words =
        found(preferences + dismissed, demo).stream()
            .filter(diagnostic -> diagnostic.kind() == Kind.PROBABLE_KEYWORD)
            .map(d -> demo.substring(d.span().start(), d.span().end()))
            .collect(Collectors.toSet());

    assertEquals(Set.of("CNALBA"), words);
  }

  /** 2026-12-02 is a Wednesday. */
  @ParameterizedTest
  @CsvSource({
    "en, Wed, true",
    "en, wed., true",
    "en, mer., false",
    "en, Wednesday, false",
    "fr, mer., true",
    "fr, Mer, true",
    "fr, Wed, false",
    "de, Mi, true",
  })
  void aDayNameIsThatOfTheLanguage(String language, String name, boolean right) {
    List<Diagnostic> found =
        found(
            "format.day_names = \"" + language + "\"",
            "* a <2026-12-02 " + name + ">\n* b <2026-12-02>\n* c <2026-12-02 10:00 +1w>\n");

    assertEquals(right ? List.of() : List.of(1), lines(found, Kind.DAY_NAME_MISMATCH));
  }

  /** Java has no data for this one, and would give English names. */
  @Test
  void nothingIsSaidOfALanguageThatJavaDoesNotKnow() {
    assertEquals(List.of(), found("format.day_names = \"tlh\"", "* a <2026-12-02 Ven>\n"));
  }

  @Test
  void aTextThatIsNoTimestampHasNoWrongDayName() {
    assertEquals(
        List.of(),
        found(
            "",
            """
            #+DATE: <2026-12-02 Mon>
            # <2026-12-02 Mon>
            #+begin_example
            <2026-12-02 Mon>
            DEADLINE: <2026-12-02 Mon>
            #+end_example
            * a =<2026-12-02 Mon>=
            """));
  }

  @Test
  void theDatesBeforeTheFirstHeadlineAreRead() {
    assertEquals(
        List.of(
            "DAY_NAME_MISMATCH 1:12-15", "PLANNING_IN_BODY 2:0-27", "DAY_NAME_MISMATCH 2:23-26"),
        found("", "<2026-12-02 Mon>\nSCHEDULED: <2026-12-02 Tue> \n").stream()
            .map(DiagnosticsTest::place)
            .toList());
  }

  @Test
  void aDiagnosticHasNoContentAndAKeyThatExplainsIt() {
    Diagnostic found = found("", "SCHEDULED: <2026-12-02 Secret>\n").getFirst();

    assertFalse(found.toString().contains("Secret"));
    assertEquals("diagnostic.planning-in-body", found.kind().key());
    assertEquals(Kind.values().length, Stream.of(Kind.values()).map(Kind::key).distinct().count());
  }

  private static List<Diagnostic> found(String preferences, String text) {
    Preferences read = Files.preferences(preferences);
    OrgFile file = Files.file("x.org", preferences, text);
    FileIndex index = FileIndex.of(file);
    return WorkspaceDiagnostics.of(WorkspaceIndex.of(List.of(index)), read).all();
  }

  private static String place(Diagnostic diagnostic) {
    assertEquals(diagnostic.start().line(), diagnostic.end().line());
    return diagnostic.kind()
        + " "
        + (diagnostic.start().line() + 1)
        + ":"
        + diagnostic.start().column()
        + "-"
        + diagnostic.end().column();
  }

  private static List<Integer> lines(List<Diagnostic> found, Kind kind) {
    return found.stream()
        .filter(diagnostic -> diagnostic.kind() == kind)
        .map(diagnostic -> diagnostic.start().line() + 1)
        .toList();
  }
}
