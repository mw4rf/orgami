package orgami.engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.Files;
import orgami.engine.index.FileOutline;
import orgami.engine.oracle.GroupsDump;
import orgami.engine.preferences.Preferences;

/** What a search for a tag finds, against the tags view of Emacs. */
class TagGroupsTest {
  /** What orgami does otherwise, on purpose (plan/FIDELITY.md). */
  private static final Map<String, Map<String, List<String>>> OTHERWISE =
      Map.of(
          // A regular expression matches nothing.
          "expressions",
          Map.of(
              "projects", List.of("expressions.org:3", "expressions.org:5"),
              "only", List.of("expressions.org:6")),
          // A group that contains itself is none.
          "itself",
          Map.of(
              "self", List.of("itself.org:5"),
              "first", List.of("itself.org:7"),
              "second", List.of("itself.org:8"),
              "third", List.of("itself.org:9"),
              "above", List.of("itself.org:7", "itself.org:11", "itself.org:12")));

  static List<GroupsDump> dumps() {
    return GroupsDump.all();
  }

  @ParameterizedTest
  @MethodSource("dumps")
  void aSearchFindsWhatItFindsInEmacs(GroupsDump dump) {
    Map<String, List<String>> org = new LinkedHashMap<>(dump.found());
    // Emacs reads such a name as an expression.
    org.keySet().removeIf(tag -> tag.startsWith("{"));
    org.putAll(OTHERWISE.getOrDefault(dump.name(), Map.of()));

    Map<String, List<String>> here = new LinkedHashMap<>();
    for (String tag : org.keySet()) {
      here.put(tag, found(new Query.Tag(tag), dump.files(), dump.preferences()));
    }
    assertEquals(org, here);
  }

  /** Emacs joins the lines, and then fails on the end of the first one. */
  @Test
  void aGroupGoesOnInTheNextLine() {
    GroupsDump dump =
        dumps().stream().filter(run -> run.name().equals("lines")).findFirst().orElseThrow();
    assertEquals(Map.of(), dump.found());

    assertEquals(
        List.of("lines.org:6", "lines.org:7", "lines.org:8"),
        found(new Query.Tag("wide"), dump.files(), dump.preferences()));
    assertEquals(
        List.of("lines.org:9", "lines.org:10"),
        found(new Query.Tag("late"), dump.files(), dump.preferences()));
  }

  @ParameterizedTest
  @CsvSource({
    "not tag:tool, 'x:5'",
    "tag:tool, 'x:2 x:3 x:4'",
    "tag:tool and not tag:saw, 'x:2 x:3'",
  })
  void aGroupIsTheSameWhereverATagIsAskedFor(String query, String lines) {
    FileOutline file =
        FileOutline.of(
            Files.file(
                "x", "", "#+TAGS: { tool : saw(s) }\n* a :tool:\n** b\n* c :saw:\n* d :other:\n"));
    Query parsed = ((ParsedQuery.Valid) QueryParser.parse(query, List.of())).query();

    assertEquals(List.of(lines.split(" ")), found(parsed, List.of(file), Preferences.DEFAULTS));
  }

  @Test
  void theParentsAreKnownWithTheirTags() {
    TagGroups groups =
        TagGroups.of(
            List.of(
                FileOutline.of(Files.file("a", "", "#+TAGS: [ g : x ] [ me : me ]\n")),
                FileOutline.of(Files.file("b", "", "#+TAGS: [ g : y g2 ] [ g2 : ]\n"))),
            Preferences.DEFAULTS);

    assertEquals(Map.of("g", Set.of("x", "y", "g2"), "g2", Set.of()), groups.members());
    assertEquals(Set.of("me"), groups.endless());
  }

  private static List<String> found(Query query, List<FileOutline> files, Preferences preferences) {
    QueryMatcher matcher =
        new QueryMatcher(
            query, preferences, TagGroups.of(files, preferences), LocalDate.of(2024, 2, 29));
    return files.stream()
        .flatMap(file ->
            file.entries().stream()
                .filter(matcher)
                .map(entry -> file.file().path().getFileName() + ":" + (entry.line() + 1)))
        .toList();
  }
}
