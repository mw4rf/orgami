package orgami.engine.links;

import java.util.ArrayList;
import java.util.List;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.TableRow;
import orgami.orgcore.tree.Trees;

/** Where Org sees objects in a body: paragraphs, terms of items, cells of tables. */
final class ObjectTexts {
  private ObjectTexts() {}

  /** Returns the texts in the order of the file. */
  static List<Span> of(Node body) {
    List<Span> texts = new ArrayList<>();
    Trees.walk(
        body,
        node -> {
          switch (node) {
            case Paragraph paragraph -> texts.add(paragraph.span());
            case ListItem item -> item.term().ifPresent(texts::add);
            case TableRow row -> texts.addAll(row.cells());
            default -> {}
          }
          return true;
        });
    return texts;
  }
}
