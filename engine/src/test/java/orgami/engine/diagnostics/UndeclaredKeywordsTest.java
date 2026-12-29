package orgami.engine.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileOutline;

class UndeclaredKeywordsTest {
  @Test
  void aCapitalisedFirstWordIsReportedWhenItIsRepeated() {
    Map<String, List<Diagnostic>> one =
        candidates("one.org", "* WAIT One\n* TODO Two\n* TODO WAIT Three\n* ONCE Four\n");
    Map<String, List<Diagnostic>> two =
        candidates(
            "two.org", "#+TODO: HELD | OVER\n* WAIT One\n* TODO Two\n* HELD Three\n* TODO\n");

    Map<String, List<Diagnostic>> found = UndeclaredKeywords.repeated(List.of(one, two));

    assertEquals(Set.of("WAIT", "TODO"), found.keySet());
    assertEquals(
        List.of("one.org", "two.org"),
        found.get("WAIT").stream().map(d -> d.file().toString()).toList());
    assertEquals(2, found.get("TODO").size(), "a keyword elsewhere, not in the second file");
    assertEquals(Set.of(), UndeclaredKeywords.repeated(List.of(one)).keySet());
  }

  @Test
  void otherFirstWordsAreNotCandidates() {
    assertEquals(
        Set.of("ÉTÉ", "A-B_C1"),
        candidates(
                "x.org",
                """
                * Wait
                * NO
                * WAITs
                * WAIT:
                * [#A] WAIT
                * COMMENT WAIT
                * 2024
                * ÉTÉ :tag:
                * A-B_C1 x
                * WAIT\tx
                * DISMISSED x
                """)
            .keySet());
  }

  /** The rule cannot tell an acronym that starts several headings from a keyword. */
  @Test
  void repeatedAcronymsAreReported() {
    assertEquals(
        Set.of("ALBA", "CNALBA", "CPH"),
        UndeclaredKeywords.repeated(
                List.of(UndeclaredKeywords.candidates(FileOutline.of(Files.demo()), List.of())))
            .keySet());
  }

  private static Map<String, List<Diagnostic>> candidates(String path, String text) {
    return UndeclaredKeywords.candidates(
        FileOutline.of(Files.file(path, "", text)), List.of("DISMISSED"));
  }
}
