package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.diagnostics.Diagnostic;
import orgami.engine.diagnostics.WorkspaceDiagnostics;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.links.Resolution.Unresolved;
import orgami.engine.links.Resolution.Unresolved.Reason;
import orgami.engine.preferences.Preferences;

/**
 * The list of problems has as duplicates what a link cannot choose from: all of it, and nothing
 * else.
 */
class DuplicateIdentifiersTest {
  private static final Path ROOT = Path.of("/w").toAbsolutePath();

  private static String entry(String title, String... lines) {
    return "* " + title + "\n:PROPERTIES:\n" + String.join("\n", lines) + "\n:END:\n";
  }

  private static String id(String title, String id) {
    return entry(title, ":ID: " + id);
  }

  /** Oracle {@code links/ids}: inside a file, letter case does not tell two of them apart. */
  @Test
  void letterCaseAloneMakesADuplicateInOneFileOnly() {
    assertEquals(
        List.of("a.org:3", "a.org:7"),
        reported(Map.of("a.org", id("A", "case") + id("B", "CASE"), "b.org", id("C", "other"))));
    assertEquals(List.of(), reported(Map.of("a.org", id("A", "case"), "b.org", id("B", "CASE"))));
  }

  @Test
  void theSameTextIsADuplicateEverywhere() {
    assertEquals(
        List.of("a.org:3", "b.org:3"),
        reported(Map.of("a.org", id("A", "x"), "b.org", id("B", "x"))));
    // The one in capitals cannot be told from its neighbour, which is twice there.
    assertEquals(
        List.of("a.org:3", "a.org:7", "b.org:3"),
        reported(Map.of("a.org", id("A", "x") + id("B", "X"), "b.org", id("C", "x"))));
  }

  @Test
  void aFileCountsAsAnEntryDoes() {
    assertEquals(
        List.of("a.org:2", "a.org:6"),
        reported(Map.of("a.org", ":PROPERTIES:\n:ID: x\n:END:\n" + id("A", "X"))));
  }

  /** A link finds each line, although only the last one is the value of the property. */
  @Test
  void eachLineOfADrawerCounts() {
    assertEquals(
        List.of("a.org:3", "a.org:8"),
        reported(Map.of("a.org", entry("A", ":ID: x", ":ID: y") + id("B", "x"))));
    assertEquals(
        List.of(),
        reported(Map.of("a.org", entry("A", ":ID: x", ":ID: X"))),
        "one entry is no duplicate of itself");
    assertEquals(
        List.of(),
        reported(Map.of("a.org", entry("A", ":ID: x", ":ID+: y") + id("B", "x y"))),
        "no link finds the joined value");
  }

  /** Against a link to every identifier as it is written, from its own file. */
  @Test
  void whatIsReportedIsWhatNoLinkCanChoose() {
    List<String> ids = List.of("a", "A", "bc", "Bc", "BC", "d", "e f", "E F");
    int found = 0;
    for (int seed = 0; seed < 500; seed++) {
      Random random = new Random(seed);
      Map<String, String> texts = new TreeMap<>();
      for (String name : List.of("a.org", "b.org", "c.org")) {
        StringBuilder text = new StringBuilder();
        for (int i = random.nextInt(4); i > 0; i--) {
          String first = ":ID: " + ids.get(random.nextInt(ids.size()));
          text.append(
              random.nextInt(4) == 0
                  ? entry("E" + i, first, ":ID: " + ids.get(random.nextInt(ids.size())))
                  : id("E" + i, first.substring(5)));
        }
        texts.put(name, text.toString());
      }
      WorkspaceIndex index = index(texts);
      LinkResolver resolver =
          new LinkResolver(LinkIndex.of(index), List.of(ROOT), ROOT.resolve("home"));
      Set<String> expected = new TreeSet<>();
      for (FileIndex file : index.files()) {
        for (EntryInfo entry : file.outline().entries()) {
          // What a link from its own file, written as it is, cannot reach.
          for (String line : text(entry).lines().filter(one -> one.startsWith(":ID: ")).toList()) {
            if (isDuplicate(resolver, file, line.substring(5))) {
              expected.add(entry.file().path().getFileName() + " " + entry.title());
            }
          }
        }
      }
      Set<String> reported = new TreeSet<>();
      index
          .duplicateIds()
          .forEach(holder ->
              reported.add(
                  holder.file().getFileName() + " " + holder.entry().orElseThrow().title()));
      assertEquals(expected, reported, "seed " + seed);
      found += reported.size();
    }
    assertTrue(found > 500, "the texts are too tame: " + found);
  }

  private static String text(EntryInfo entry) {
    return entry.file().document().source().text(entry.entry().span());
  }

  private static boolean isDuplicate(LinkResolver resolver, FileIndex from, String id) {
    FileIndex link = file("link.org", "[[id:" + id + "]]\n");
    FoundLink found = FoundLink.all(link.outline()).getFirst();
    return resolver
        .resolve(
            from.outline().file().path(), link.outline().file().document().source(), found.link())
        .equals(Unresolved.of(Reason.DUPLICATE_ID));
  }

  /** Returns the file and the line, from 1, of each duplicate in the list of problems. */
  private static List<String> reported(Map<String, String> texts) {
    WorkspaceIndex index = index(texts);
    List<String> places = new ArrayList<>();
    for (Diagnostic diagnostic : WorkspaceDiagnostics.of(index, Preferences.DEFAULTS).all()) {
      if (diagnostic.kind() == Diagnostic.Kind.DUPLICATE_ID) {
        int line =
            index
                .file(diagnostic.file())
                .orElseThrow()
                .outline()
                .file()
                .document()
                .source()
                .positionAt(diagnostic.span().start())
                .line();
        places.add(diagnostic.file().getFileName() + ":" + (line + 1));
      }
    }
    return places;
  }

  private static WorkspaceIndex index(Map<String, String> texts) {
    return WorkspaceIndex.of(
        texts.entrySet().stream().map(text -> file(text.getKey(), text.getValue())).toList());
  }

  private static FileIndex file(String name, String text) {
    return FileIndex.of(Files.file(ROOT.resolve(name).toString(), "", text));
  }
}
