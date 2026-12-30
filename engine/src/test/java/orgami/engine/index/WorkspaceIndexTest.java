package orgami.engine.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.diagnostics.Diagnostic;
import orgami.engine.diagnostics.Diagnostic.Kind;
import orgami.engine.diagnostics.WorkspaceDiagnostics;
import orgami.engine.preferences.Preferences;

class WorkspaceIndexTest {
  private static final String ONE =
      """
      :PROPERTIES:
      :ID: file-one
      :END:
      #+FILETAGS: :all:
      Before the first headline: id:two-a.
      * TODO First :tag:
      :PROPERTIES:
      :ID:       one-a
      :Owner: anna
      :END:
      ** Child [[id:two-a::*Search][of the]] first
      - term id:one-a :: text /[[id:file-one]]/
      | cell | id:nowhere |
      """;
  private static final String TWO =
      """
      * DONE Second :tag:other:
      :PROPERTIES:
      :ID: two-a
      :CATEGORY: cat
      :END:
      # id:one-a
      #+begin_src text
      id:one-a
      #+end_src
      #+begin_quote
      [[ID:one-a]]
      #+end_quote
      """;

  @Test
  void entriesAreFoundByTheirKeys() {
    WorkspaceIndex index = index(Map.of("b/two.org", TWO, "a/one.org", ONE));

    assertEquals(List.of("one:6", "two:1"), places(index.entries(Facet.OWN_TAG, "tag")));
    assertEquals(List.of("one:6", "one:11", "two:1"), places(index.entries(Facet.TAG, "tag")));
    assertEquals(List.of("one:6", "one:11"), places(index.entries(Facet.TAG, "all")));
    assertEquals(List.of("two:1"), places(index.entries(Facet.KEYWORD, "DONE")));
    assertEquals(List.of("two:1"), places(index.entries(Facet.CATEGORY, "cat")));
    assertEquals(List.of("one:6"), places(index.entries(Facet.PROPERTY, "OWNER")));
    assertEquals(List.of(), index.entries(Facet.TAG, "TAG"));
    assertEquals(Map.of("other", 1, "tag", 2), index.counts(Facet.OWN_TAG));
    assertEquals(Map.of("cat", 1, "one", 2), index.counts(Facet.CATEGORY));
    assertEquals(Map.of("CATEGORY", 1, "ID", 2, "OWNER", 1), index.counts(Facet.PROPERTY));
  }

  @Test
  void aRepeatedTagCountsOnce() {
    WorkspaceIndex index =
        WorkspaceIndex.EMPTY.with(
            FileIndex.of(Files.file("x.org", "tags.inherit = false\n", "* A :x:x:\n")));

    assertEquals(Map.of("x", 1), index.counts(Facet.OWN_TAG));
  }

  @Test
  void duplicateIdentifiersAcrossFiles() {
    String same = "* A\n:PROPERTIES:\n:ID: same\n:END:\n";
    String blank = "* A\n:PROPERTIES:\n:ID:\n:END:\n* B\n:PROPERTIES:\n:ID:\n:END:\n";
    WorkspaceIndex index =
        index(Map.of("a.org", same, "b.org", same + "* B\n", "c.org", "* X\n", "d.org", blank));

    assertEquals(List.of("a", "b"), duplicates(index));
    assertEquals(
        List.of("a", "b"),
        diagnostics(index, Kind.DUPLICATE_ID).stream()
            .map(diagnostic -> name(diagnostic.file()))
            .toList());

    WorkspaceIndex repaired = index.without(Path.of("b.org"));
    assertEquals(List.of(), duplicates(repaired));
    assertEquals(List.of("a", "b"), duplicates(index), "the former index is unchanged");
  }

  private static List<String> duplicates(WorkspaceIndex index) {
    return index.duplicateIds().stream().map(holder -> name(holder.file())).toList();
  }

  @Test
  void tagsThatNobodyDeclaresAreReported() {
    String text = "#+TAGS: { here there }\n* A :here:home:new:ARCHIVE:\n** B :new:\n";
    WorkspaceIndex index =
        WorkspaceIndex.EMPTY.with(
            FileIndex.of(Files.file("x.org", "tags.persistent = [\"home\"]\n", text)));

    List<Diagnostic> found = diagnostics(index, Kind.UNKNOWN_TAG);
    assertEquals(
        List.of(text.indexOf("new:"), text.lastIndexOf("new:")),
        found.stream().map(diagnostic -> diagnostic.span().start()).toList());
  }

  @Test
  void withoutAnyListOfTagsNoneIsUnknown() {
    assertEquals(List.of(), diagnostics(index(Map.of("x.org", "* A :new:\n")), Kind.UNKNOWN_TAG));
  }

  @Test
  void theDemoFileHasNoDuplicateAndNoUnknownTag() {
    WorkspaceIndex index = WorkspaceIndex.EMPTY.with(FileIndex.of(Files.demo()));

    assertEquals(269, index.counts(Facet.PROPERTY).get("ID"));
    assertEquals(List.of(), index.duplicateIds());
    assertEquals(List.of(), diagnostics(index, Kind.UNKNOWN_TAG));
    // plan/examples/DEMO-NOTES.md §2.
    assertEquals(27, index.counts(Facet.OWN_TAG).get("procédure"));
    assertEquals(12, index.counts(Facet.OWN_TAG).get("PT"));
    assertEquals(17, index.counts(Facet.KEYWORD).get("FACTURER"));
  }

  /** Any series of changes gives what a rebuild gives, and leaves the other files alone. */
  @ParameterizedTest
  @ValueSource(longs = {1, 2, 3, 4})
  void changesOneByOneGiveTheIndexMadeAtOnce(long seed) {
    Random random = new Random(seed);
    Map<String, String> texts = new HashMap<>();
    WorkspaceIndex index = WorkspaceIndex.EMPTY;
    WorkspaceDiagnostics diagnostics = WorkspaceDiagnostics.of(index, Preferences.DEFAULTS);
    for (int step = 0; step < 60; step++) {
      String path = "f" + random.nextInt(6) + ".org";
      Map<Path, FileIndex> before = new HashMap<>();
      index.files().forEach(file -> before.put(file.outline().file().path(), file));
      if (random.nextInt(5) == 0) {
        texts.remove(path);
        index = index.without(Path.of(path));
      } else {
        texts.put(path, randomText(random));
        index = index.with(FileIndex.of(Files.file(path, "", texts.get(path))));
      }
      diagnostics = diagnostics.update(index);

      WorkspaceIndex rebuilt = index(texts);
      assertEquals(content(rebuilt), content(index));
      assertEquals(WorkspaceDiagnostics.of(rebuilt, Preferences.DEFAULTS).all(), diagnostics.all());
      before.remove(Path.of(path));
      for (Map.Entry<Path, FileIndex> other : before.entrySet()) {
        assertSame(other.getValue(), index.file(other.getKey()).orElseThrow());
      }
    }
    assertFalse(diagnostics.all().isEmpty(), "the texts are too tame");
  }

  @Test
  void theIndexIsBuiltOnTheThreadsOfTheExecutor() {
    Set<Thread> threads = ConcurrentHashMap.newKeySet();
    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
      Executor watched =
          task ->
              pool.execute(() -> {
                threads.add(Thread.currentThread());
                task.run();
              });
      Map<String, String> texts = Map.of("one.org", ONE, "two.org", TWO);

      WorkspaceIndex built =
          WorkspaceIndex.build(
                  texts.entrySet().stream()
                      .map(text -> Files.file(text.getKey(), "", text.getValue()))
                      .toList(),
                  watched)
              .join();

      assertEquals(content(index(texts)), content(built));
      assertFalse(threads.isEmpty());
      assertFalse(threads.contains(Thread.currentThread()));
    }
  }

  /** File content never reaches a log (plan/TESTING.md §7). */
  @Test
  void descriptionsHaveNoContent() {
    WorkspaceIndex index = index(Map.of("one.org", ONE));
    FileIndex file = index.files().iterator().next();
    String all =
        index
            + " "
            + file
            + file.ids().values().stream().flatMap(List::stream).map(IdHolder::toString).toList()
            + file.outline()
            + file.outline().entries()
            + file.outline().file();

    for (String content : List.of("one-a", "two-a", "First", "tag", "anna")) {
      assertFalse(all.contains(content), content);
    }
  }

  @Test
  void whatItReturnsCannotBeChanged() {
    WorkspaceIndex index = index(Map.of("one.org", ONE));

    assertThrows(UnsupportedOperationException.class, () -> index.files().clear());
    assertThrows(UnsupportedOperationException.class, () -> index.counts(Facet.TAG).clear());
    assertThrows(UnsupportedOperationException.class, () -> index.duplicateIds().clear());
    assertThrows(
        UnsupportedOperationException.class, () -> index.entries(Facet.TAG, "tag").clear());
  }

  private static String randomText(Random random) {
    List<String> lines =
        List.of(
            "* TODO A :t1:\n",
            "** WAIT B :t2:t1:\n",
            "*** HOLD id:i1\n",
            "* DONE C id:i2::x\n",
            "#+FILETAGS: :t3:\n",
            "#+TODO: WAIT | DONE\n",
            "Text id:i3 and [[id:i1]].\n",
            "#+CATEGORY: c\n",
            "#+TAGS: t1\n");
    StringBuilder text = new StringBuilder();
    for (int n = 1 + random.nextInt(8); n > 0; n--) {
      String line = lines.get(random.nextInt(lines.size()));
      text.append(line);
      if (line.startsWith("*") && random.nextBoolean()) {
        text.append(":PROPERTIES:\n:ID: i" + random.nextInt(12) + "\n:END:\n");
      }
    }
    return text.toString();
  }

  /** Writes all that an index says, as places: trees are not compared. */
  private static List<String> content(WorkspaceIndex index) {
    List<String> content = new ArrayList<>();
    for (Facet facet : Facet.values()) {
      index
          .counts(facet)
          .forEach((key, count) ->
              content.add(
                  facet + " " + key + " " + count + " " + places(index.entries(facet, key))));
    }
    Set<String> ids = new TreeSet<>();
    for (FileIndex file : index.files()) {
      ids.addAll(file.ids().keySet());
    }
    for (String id : ids) {
      content.add(
          id
              + " "
              + index.withId(id).stream()
                  .map(holder -> place(holder.file(), holder.entry()))
                  .toList());
    }
    content.add(index.duplicateIds().toString());
    return content;
  }

  private static WorkspaceIndex index(Map<String, String> texts) {
    return WorkspaceIndex.of(
        texts.entrySet().stream()
            .map(text -> FileIndex.of(Files.file(text.getKey(), "", text.getValue())))
            .toList());
  }

  private static List<Diagnostic> diagnostics(WorkspaceIndex index, Kind kind) {
    return WorkspaceDiagnostics.of(index, Preferences.DEFAULTS).all().stream()
        .filter(diagnostic -> diagnostic.kind() == kind)
        .toList();
  }

  private static List<String> places(List<EntryInfo> entries) {
    return entries.stream().map(entry -> place(entry.file().path(), Optional.of(entry))).toList();
  }

  /** Writes the name of the file and the line of the headline, 0 for the file itself. */
  private static String place(Path file, Optional<EntryInfo> entry) {
    return name(file) + ":" + entry.map(found -> found.line() + 1).orElse(0);
  }

  private static String name(Path file) {
    return file.getFileName().toString().replace(".org", "");
  }
}
