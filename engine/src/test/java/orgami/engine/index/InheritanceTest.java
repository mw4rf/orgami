package orgami.engine.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.Files;

/** What the dumps of Emacs do not show, or show only once. */
class InheritanceTest {
  private static final String INHERITED = "[[property]]\nkey = \"Key\"\ninherit = true\n";

  /** plan/M2.md, M2-T04: the headings of lines 536 and 1401 have tags and no keyword. */
  @Test
  void entriesUnderTheTaggedHeadingsOfTheDemoFileInheritTheTag() {
    List<EntryInfo> entries = FileOutline.of(Files.demo()).entries();
    for (int line : List.of(536, 1401)) {
      EntryInfo heading =
          entries.stream().filter(entry -> entry.line() + 1 == line).findFirst().orElseThrow();
      List<EntryInfo> children =
          entries.stream().filter(e -> e.parent().equals(Optional.of(heading))).toList();

      assertFalse(heading.ownTags().isEmpty());
      assertFalse(children.isEmpty());
      for (EntryInfo child : children) {
        assertTrue(child.tags().containsAll(heading.ownTags()));
      }
    }
  }

  @Test
  void ofEqualTagsTheNearestIsKept() {
    List<EntryInfo> entries =
        entries("", "#+FILETAGS: :a:b:a:\n* One :c:a:\n** Two :b:\n*** Three\n");

    assertEquals(List.of("b"), entries.get(0).inheritedTags());
    assertEquals(List.of("c", "a"), entries.get(1).inheritedTags());
    assertEquals(List.of("c", "a", "b"), entries.get(2).inheritedTags());
    assertEquals(List.of("c", "a", "b"), entries.get(2).tags());
  }

  @Test
  void entriesWithoutTagsShareTheListOfTheirParent() {
    List<EntryInfo> entries = entries("", "* One :a:\n** Two\n*** Three\n");

    assertSame(entries.get(1).inheritedTags(), entries.get(2).inheritedTags());
  }

  /** Both hide what is below them, with tag inheritance off as well. */
  @Test
  void archivedAndCommentedSubtrees() {
    String text = "* A :ARCHIVE:\n** B\n* COMMENT C\n** D\n* E :archive:\n";
    for (String preferences : List.of("", "tags.inherit = false\n")) {
      List<EntryInfo> entries = entries(preferences, text);

      assertEquals(
          List.of(true, true, false, false, false),
          entries.stream().map(EntryInfo::archived).toList());
      assertEquals(
          List.of(false, false, true, true, false),
          entries.stream().map(EntryInfo::commented).toList());
      assertEquals(
          List.of(true, true, true, true, false), entries.stream().map(EntryInfo::hidden).toList());
    }
    EntryInfo entry = entries("", "#+FILETAGS: ARCHIVE\n* A\n").getFirst();
    assertFalse(entry.archived());
    assertTrue(entry.hidden());
  }

  @ParameterizedTest
  @CsvSource({
    "a.org, a",
    "a.b.org, a.b",
    "a, a",
    ".org, .org",
    "dir.x/a, a",
    "a., a",
  })
  void categoryFromTheFileName(String path, String category) {
    assertEquals(
        category, FileOutline.of(Files.file(path, "", "* A\n")).entries().getFirst().category());
  }

  @Test
  void categoryLinesAndDrawersOfTheFile() {
    assertEquals("", entries("", "#+CATEGORY:\n* A\n").getFirst().category());
    assertEquals("???", entries("", "#+CATEGORY: nil\n* A\n").getFirst().category());
    assertEquals(
        "line more",
        entries("", ":PROPERTIES:\n:CATEGORY+: more\n:END:\n#+CATEGORY: line\n* A\n")
            .getFirst()
            .category());
  }

  /** The value nil is only a word as soon as something is added to it. */
  @Test
  void nilWithAnAddition() {
    String text =
        """
        #+PROPERTY: Key top
        * One
        :PROPERTIES:
        :Key: nil
        :Other: nil
        :Other+: x
        :END:
        ** Two
        :PROPERTIES:
        :key+: y
        :END:
        """;
    List<EntryInfo> entries = entries(INHERITED, text);

    assertEquals(Optional.empty(), entries.get(0).property("KEY"));
    assertEquals("nil y", entries.get(1).property("KEY").orElseThrow().text());
    assertSame(entries.get(0), entries.get(1).property("KEY").orElseThrow().holder().orElseThrow());
    assertEquals("x", entries.get(0).property("other").orElseThrow().text());
  }

  @Test
  void repeatedLinesOfADrawer() {
    String text =
        """
        * One
        :PROPERTIES:
        :A+: 1
        :A: first
        :A+: 2
        :A: last
        :B+: only
        :END:
        ** Two
        """;
    List<EntryInfo> entries = entries("", text);

    assertEquals("last 1 2", entries.get(0).property("a").orElseThrow().text());
    assertEquals("only", entries.get(0).property("b").orElseThrow().text());
    assertEquals(List.of("A", "B"), List.copyOf(entries.get(0).propertyKeys()));
    assertEquals(Optional.empty(), entries.get(1).property("a"));
    assertEquals("last 1 2", entries.get(1).inheritedProperty("a").orElseThrow().text());
    assertEquals(Optional.empty(), entries.get(1).inheritedProperty("b").orElseThrow().holder());
  }

  @Test
  void aDeepOutlineIsRead() {
    StringBuilder text = new StringBuilder("* Top :a:\n:PROPERTIES:\n:Key: v\n:END:\n");
    for (int level = 2; level <= 3000; level++) {
      text.repeat('*', level).append(" Deeper\n");
    }
    EntryInfo last = entries(INHERITED, text.toString()).getLast();

    assertEquals(List.of("a"), last.tags());
    assertEquals("v", last.property("Key").orElseThrow().text());
    assertEquals(2999, last.outlinePath().size());
  }

  private static List<EntryInfo> entries(String preferences, String text) {
    return FileOutline.of(Files.file("x.org", preferences, text)).entries();
  }
}
