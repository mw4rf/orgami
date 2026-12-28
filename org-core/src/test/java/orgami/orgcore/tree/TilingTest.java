package orgami.orgcore.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Tiling.Defect;
import orgami.orgcore.tree.Tiling.Fault;

class TilingTest {
  @Test
  void acceptsTreesThatTile() {
    assertEquals(Optional.empty(), Tiling.firstDefect(HandBuilt.document()));
    assertEquals(Optional.empty(), Tiling.firstDefect(section(2, 9, leaf(2, 5), leaf(5, 9))));
    assertEquals(Optional.empty(), Tiling.firstDefect(leaf(3, 4)));
  }

  @Test
  void acceptsTheEmptyDocument() {
    assertEquals(Optional.empty(), Tiling.firstDefect(document("")));
  }

  @Test
  void rejectsGaps() {
    assertDefect(Fault.GAP, 2, section(2, 9, leaf(3, 9)));
    assertDefect(Fault.GAP, 5, section(2, 9, leaf(2, 5), leaf(6, 9)));
    assertDefect(Fault.GAP, 8, section(2, 9, leaf(2, 8)));
    assertDefect(Fault.GAP, 2, section(2, 9));
    assertDefect(Fault.GAP, 0, document("text without a node"));
  }

  @Test
  void rejectsOverlaps() {
    assertDefect(Fault.OVERLAP, 4, section(2, 9, leaf(2, 5), leaf(4, 9)));
    assertDefect(Fault.OVERLAP, 1, section(2, 9, leaf(1, 9)));
    // Children that would tile in another order.
    assertDefect(Fault.GAP, 2, section(2, 9, leaf(5, 9), leaf(2, 5)));
    assertDefect(Fault.OVERLAP, 2, section(2, 9, leaf(2, 5), leaf(2, 5), leaf(5, 9)));
  }

  @Test
  void rejectsOverflows() {
    assertDefect(Fault.OVERFLOW, 9, section(2, 9, leaf(2, 10)));
    assertDefect(Fault.OVERFLOW, 9, section(2, 9, leaf(2, 9), leaf(9, 10)));
  }

  @Test
  void rejectsEmptyNodes() {
    assertDefect(Fault.EMPTY_NODE, 5, section(2, 9, leaf(2, 5), leaf(5, 5), leaf(5, 9)));
    assertDefect(Fault.EMPTY_NODE, 9, section(2, 9, leaf(2, 9), leaf(9, 9)));
    assertDefect(Fault.EMPTY_NODE, 2, section(2, 2, leaf(2, 2)));
  }

  @Test
  void findsADefectBelowSoundContainers() {
    ListItem item = new ListItem(new Span(4, 9), List.of(leaf(4, 6), leaf(7, 9)));
    Section root = section(2, 9, leaf(2, 4), new PlainList(new Span(4, 9), List.of(item)));

    assertEquals(Optional.of(new Defect(Fault.GAP, new Span(4, 9), 6)), Tiling.firstDefect(root));
  }

  /** Each part of an entry is checked, not only its headline. */
  @Test
  void rejectsAnEntryWithoutItsPlanningLine() {
    Document sound = HandBuilt.document();
    Entry one = sound.entries().getFirst();
    Entry broken =
        new Entry(
            one.span(),
            one.headline(),
            Optional.empty(),
            one.propertyDrawer(),
            one.section(),
            one.entries());

    assertDefect(Fault.GAP, one.headline().span().end(), broken);
  }

  @Test
  void deepTreesNeedNoStack() {
    int depth = 100_000;
    Node node = leaf(depth, depth + 1);
    for (int i = depth - 1; i >= 0; i--) {
      node = new ListItem(new Span(i, depth + 1), List.of(leaf(i, i + 1), node));
    }

    assertEquals(Optional.empty(), Tiling.firstDefect(node));
    assertEquals(depth + 1, Trees.leaves(node).size());
    assertEquals(depth + 1, Trees.path(node, depth).size());
  }

  private static void assertDefect(Fault fault, int offset, Node root) {
    Defect found = Tiling.firstDefect(root).orElseThrow(() -> new AssertionError("no defect"));
    assertEquals(new Defect(fault, root.span(), offset), found);
  }

  private static Section section(int start, int end, Element... elements) {
    return new Section(new Span(start, end), List.of(elements));
  }

  private static Paragraph leaf(int start, int end) {
    return new Paragraph(new Span(start, end));
  }

  private static Document document(String text) {
    return new Document(SourceText.of(text), Optional.empty(), Optional.empty(), List.of());
  }
}
