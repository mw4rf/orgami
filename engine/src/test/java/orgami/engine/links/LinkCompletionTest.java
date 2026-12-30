package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.links.LinkCompletion.Candidate;

class LinkCompletionTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final LinkCompletion ALL =
      LinkCompletion.of(
          WorkspaceIndex.of(
              Map.of(
                      "a.org",
                      "* \u00C9clair recipe\n:PROPERTIES:\n:ID: ecl-1\n:END:\n* Old eclair\n*  \n",
                      "sub/eclair.org",
                      "#+title: Pastry notes\n* eclair\n* Reclaim\n* Eclair shop\n")
                  .entrySet()
                  .stream()
                  .map(text ->
                      FileIndex.of(
                          Files.file(ROOT.resolve(text.getKey()).toString(), "", text.getValue())))
                  .toList()),
          List.of(ROOT));

  /** A path is shown as the system writes it. */
  private static final String ECLAIR = Path.of("sub", "eclair.org").toString();

  private static List<String> found(String typed, String from, int limit) {
    return ALL.candidates(typed, ROOT.resolve(from), limit).stream().map(Candidate::text).toList();
  }

  @Test
  void theOrder() {
    assertEquals(
        List.of("eclair", "\u00C9clair recipe", "Eclair shop", "Old eclair", ECLAIR),
        found("eclair", "a.org", 10));
    assertEquals(
        List.of("eclair", "Eclair shop", "\u00C9clair recipe", ECLAIR, "Old eclair"),
        found(" ECLAIR ", "sub/eclair.org", 10));
    assertEquals(
        List.of(
            "\u00C9clair recipe",
            "ecl-1",
            "eclair",
            "Eclair shop",
            "Old eclair",
            ECLAIR,
            "Reclaim"),
        found("ecl", "a.org", 10));
    assertEquals(List.of("\u00C9clair recipe"), found("recipe ecl", "a.org", 10), "all the words");
    assertEquals(List.of(), found("eclair x", "a.org", 10));
  }

  @Test
  void theKinds() {
    assertEquals(List.of("ecl-1"), found("id:ECL", "a.org", 10));
    assertEquals(List.of(ECLAIR), found("file:pastry", "a.org", 10), "by its title");
    assertEquals(List.of(ECLAIR, "a.org"), found("file:", "sub/x.org", 10).reversed());
    assertEquals(List.of(ECLAIR), found("file:sub/ec", "a.org", 10), "as a link has it");
    assertEquals(
        List.of(ECLAIR), found("file:" + ECLAIR.substring(0, 6), "a.org", 10), "as it is shown");
    assertEquals(List.of("Reclaim"), found("* recl", "a.org", 10));
  }

  @Test
  void theLimit() {
    List<String> all = found("", "a.org", 100);
    assertEquals(8, all.size(), "an entry without title is no candidate");
    for (int limit = 0; limit < all.size(); limit++) {
      assertEquals(all.subList(0, limit), found("", "a.org", limit));
    }
  }

  @Test
  void whatACandidateIs() {
    Candidate heading = ALL.candidates("*old", ROOT.resolve("a.org"), 1).getFirst();
    assertEquals(4, heading.entry().orElseThrow().line());
    Candidate file = ALL.candidates("file:sub", ROOT.resolve("a.org"), 1).getFirst();
    assertEquals(Optional.empty(), file.entry());
    assertEquals(ROOT.resolve("sub/eclair.org"), file.file());
    assertFalse((ALL + " " + heading).contains("clair"));
  }
}
