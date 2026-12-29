package orgami.orgcore.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.StructureDigest.EntryDigest;
import orgami.orgcore.tree.StructureDigest.Planning;
import orgami.orgcore.tree.StructureDigest.Property;

class StructureDigestTest {
  @Test
  void equalDocumentsHaveEqualDigests() {
    StructureDigest first = StructureDigest.of(HandBuilt.document());
    StructureDigest second = StructureDigest.of(HandBuilt.document());

    assertEquals(first, second);
    assertEquals(first.hashCode(), second.hashCode());
  }

  @Test
  void summarisesEachEntry() {
    StructureDigest digest = StructureDigest.of(HandBuilt.document());
    EntryDigest one = digest.entries().getFirst();

    assertEquals(List.of(1, 2, 1), digest.entries().stream().map(EntryDigest::level).toList());
    assertEquals(Optional.of("TODO"), one.keyword());
    assertEquals(Optional.of("[#A]"), one.priority());
    assertEquals("One", one.title());
    assertEquals(List.of("x", "y"), one.tags());
    assertEquals(
        List.of(new Planning(PlanningKeyword.CLOSED, true, "[2026-12-02 Wed]")), one.planning());
    assertEquals(List.of(new Property("ID", "1")), one.body().properties());
    assertEquals(List.of("LOG"), one.body().drawers());
  }

  /** The hash is defined by its input, so it may be compared across versions and machines. */
  @Test
  void hashIsStable() {
    // printf 'a' | iconv -t UTF-16BE | shasum -a 256
    assertEquals(
        "022a6979e6dab7aa5ae4c3e5e45f7e977112a7e63593820dbec1ec738a24f93c",
        StructureDigest.of(textOnly("a")).zerothSection().textHash());
  }

  @Test
  void everyCharacterCounts() {
    assertNotEquals(StructureDigest.of(textOnly("a\n")), StructureDigest.of(textOnly("a")));
    assertNotEquals(StructureDigest.of(textOnly("a\n")), StructureDigest.of(textOnly("a\r\n")));
    // Both become "?" when they are encoded without care.
    assertNotEquals(StructureDigest.of(textOnly("\uD800")), StructureDigest.of(textOnly("\uD801")));
  }

  @Test
  void letterCaseOfAPlanningWordIsStructure() {
    List<Planning> capitals = planning("DEADLINE: <2026-12-02 Wed>");
    List<Planning> lowerCase = planning("deadline: <2026-12-02 Wed>");

    assertEquals(
        List.of(new Planning(PlanningKeyword.DEADLINE, true, "<2026-12-02 Wed>")), capitals);
    assertEquals(
        List.of(new Planning(PlanningKeyword.DEADLINE, false, "<2026-12-02 Wed>")), lowerCase);
  }

  private static List<Planning> planning(String line) {
    Document document =
        OrgParser.parse(SourceText.of("* a\n" + line + "\n"), SyntaxSettings.DEFAULTS);
    return StructureDigest.of(document).entries().getFirst().planning();
  }

  @Test
  void descriptionHasNoContent() {
    StructureDigest digest = StructureDigest.of(HandBuilt.document());

    assertEquals("StructureDigest[entries=3]", digest.toString());
    EntryDigest one = digest.entries().getFirst();
    assertFalse(one.toString().contains("One"));
    assertFalse(one.planning().toString().contains("2026"));
    assertFalse(one.body().properties().toString().contains("ID"));
  }

  private static Document textOnly(String text) {
    SourceText source = SourceText.of(text);
    return new Document(
        source,
        Optional.empty(),
        Optional.of(
            new ZerothSection(source.lineSpan(0), List.of(new Paragraph(source.lineSpan(0))))),
        List.of());
  }
}
