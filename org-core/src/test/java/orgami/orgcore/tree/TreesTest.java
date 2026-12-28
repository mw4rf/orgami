package orgami.orgcore.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class TreesTest {
  private final Document document = HandBuilt.document();

  @Test
  void textIsTheSource() {
    assertSame(HandBuilt.SOURCE.text(), document.text());
    assertEquals(
        document.text(),
        Trees.leaves(document).stream().map(document::text).collect(Collectors.joining()));
  }

  @Test
  void entriesAreFoundInTextOrder() {
    assertEquals(
        List.of("One", "Two", "Three"),
        document.allEntries().stream()
            .map(entry -> document.source().text(entry.headline().title().orElseThrow()))
            .toList());
  }

  @Test
  void entryAtGivesTheInnermostEntry() {
    List<Entry> all = document.allEntries();
    int two = all.get(1).span().start();

    assertEquals(Optional.empty(), document.entryAt(0));
    assertSame(all.get(0), document.entryAt(two - 1).orElseThrow());
    assertSame(all.get(1), document.entryAt(two).orElseThrow());
    assertSame(all.get(2), document.entryAt(document.text().length() - 1).orElseThrow());
    assertEquals(Optional.empty(), document.entryAt(document.text().length()));
  }

  @Test
  void ownSpanStopsAtTheFirstChild() {
    Entry one = document.entries().getFirst();

    assertEquals(one.entries().getFirst().span().start(), one.ownSpan().end());
    assertEquals(document.entries().getLast().span(), document.entries().getLast().ownSpan());
  }

  @Test
  void walkVisitsParentsAroundTheirChildren() {
    List<String> calls = new ArrayList<>();
    Trees.walk(
        document.entries().getLast(),
        new NodeVisitor() {
          @Override
          public boolean enter(Node node) {
            calls.add("enter " + node.getClass().getSimpleName());
            return !(node instanceof HeadlineLine);
          }

          @Override
          public void leave(Container container) {
            calls.add("leave " + container.getClass().getSimpleName());
          }
        });

    assertEquals(
        List.of("enter Entry", "enter HeadlineLine", "leave HeadlineLine", "leave Entry"), calls);
  }

  @Test
  void headlineAccessors() {
    HeadlineLine headline = document.entries().getFirst().headline();

    assertEquals(1, headline.level());
    assertEquals("TODO", document.source().text(headline.keyword().orElseThrow()));
    assertEquals("[#A]", document.source().text(headline.priority().orElseThrow()));
    assertEquals(List.of("x", "y"), headline.tagNames(document.source()));
    assertFalse(headline.commented());
    assertEquals(Optional.empty(), headline.trailingWhitespace());
  }

  @Test
  void descriptionsHaveNoContent() {
    assertEquals("Document[source=" + document.source() + ", entries=2]", document.toString());
    for (Node node : Trees.all(document, Node.class)) {
      assertFalse(node.toString().contains("One"), node.getClass().getSimpleName());
    }
  }
}
