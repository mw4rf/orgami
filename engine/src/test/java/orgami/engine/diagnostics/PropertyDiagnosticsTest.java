package orgami.engine.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.diagnostics.Diagnostic.Kind;
import orgami.engine.index.FileOutline;
import orgami.engine.settings.OrgFile;

class PropertyDiagnosticsTest {
  @Test
  void valuesThatDoNotMatchTheirTypeAreReported() {
    OrgFile file =
        Files.file(
            "x.org",
            """
            [[property]]
            key = "Hours"
            type = "decimal"
            [[property]]
            key = "Owner"
            """,
            """
            :PROPERTIES:
            :Hours: file
            :END:
            * One
            :PROPERTIES:
            :HOURS: two
            :Effort: soon
            :Owner: anyone
            :END:
            ** Two
            :PROPERTIES:
            :Hours: 0.5
            :Effort: 1:00
            :Unknown: x
            :END:
            * Three
            :PROPERTIES:
            :Hours: nil
            :Effort:
            :END:
            * Four
            :PROPERTIES:
            :Hours: 1
            :Hours+: 2
            :END:
            """);

    List<Diagnostic> found = FileDiagnostics.of(FileOutline.of(file));

    assertEquals(
        List.of("two", "soon", "1"),
        found.stream().map(d -> file.document().source().text(d.span())).toList());
    assertEquals(
        List.of(Kind.INVALID_PROPERTY, Kind.INVALID_PROPERTY, Kind.INVALID_PROPERTY),
        found.stream().map(Diagnostic::kind).toList());
  }

  @Test
  void theDemoFileHasNoInvalidProperty() {
    assertEquals(
        List.of(),
        FileDiagnostics.of(FileOutline.of(Files.demo())).stream()
            .filter(diagnostic -> diagnostic.kind() == Kind.INVALID_PROPERTY)
            .toList());
  }
}
