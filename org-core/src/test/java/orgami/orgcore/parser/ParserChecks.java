package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import java.util.Set;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.Leaf;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.NodeVisitor;
import orgami.orgcore.tree.StructureDigest;
import orgami.orgcore.tree.Tiling;
import orgami.orgcore.tree.Trees;

/** What must hold for every text. Failures show a name and offsets, never the text. */
final class ParserChecks {
  /** The keywords of {@code fixtures/demo/preferences.toml}. */
  static final SyntaxSettings DEMO_SETTINGS =
      new SyntaxSettings(
          Set.of(
              "TODO",
              "IMPERATIF",
              "EVENT",
              "ONGOING",
              "AWAITING",
              "NEXT",
              "PAUSED",
              "DONE",
              "CANCELLED",
              "SOMEDAY",
              "FACTURER"));

  private ParserChecks() {}

  static Document parse(String text) {
    return OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS);
  }

  /** Parses a text and checks SAFETY S1 and S2, the nesting of entries and determinism. */
  static Document parseChecked(SourceText source, SyntaxSettings settings, String name) {
    Document document = OrgParser.parse(source, settings);
    assertEquals(Optional.empty(), Tiling.firstDefect(document), name);

    int covered = 0;
    StringBuilder leaves = new StringBuilder(source.length());
    for (Leaf leaf : Trees.leaves(document)) {
      assertEquals(covered, leaf.span().start(), name);
      leaves.append(document.text(leaf));
      covered = leaf.span().end();
    }
    assertEquals(source.length(), covered, name);
    assertTrue(leaves.toString().equals(source.text()), name + ": the leaves differ from the text");
    assertTrue(document.text().equals(source.text()), name + ": text() differs from the text");

    checkNesting(document, name);
    assertEquals(
        StructureDigest.of(document),
        StructureDigest.of(OrgParser.parse(SourceText.of(document.text()), settings)),
        name);
    return document;
  }

  /** Every entry is deeper than the one that contains it. */
  private static void checkNesting(Document document, String name) {
    Trees.walk(
        document,
        new NodeVisitor() {
          private final Deque<Integer> levels = new ArrayDeque<>();

          @Override
          public boolean enter(Node node) {
            if (node instanceof Entry entry) {
              assertTrue(
                  levels.isEmpty() || levels.peek() < entry.level(),
                  () -> name + ": level at " + entry.span().start());
              levels.push(entry.level());
            }
            return true;
          }

          @Override
          public void leave(Container container) {
            if (container instanceof Entry) {
              levels.pop();
            }
          }
        });
  }
}
