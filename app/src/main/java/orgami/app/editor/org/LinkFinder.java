package orgami.app.editor.org;

import java.util.List;
import java.util.Optional;
import java.util.function.IntFunction;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.Comment;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.TableRow;
import orgami.orgcore.tree.TimestampNode;
import orgami.orgcore.tree.Trees;

/**
 * The links of a parsed text: those of its paragraphs, titles, terms and cells, where Org has
 * links, and those that a comment, a keyword or a property only looks like having, which can be
 * followed too. Those in a block of code or between equal signs are none. The timestamps are found
 * in the same places.
 */
final class LinkFinder {
  private LinkFinder() {}

  /** Returns the link that has a place, or ends there if none begins. */
  static Optional<Link> at(Document document, int offset) {
    return around(offset, inside -> find(document, inside));
  }

  private static <T> Optional<T> around(int offset, IntFunction<Optional<T>> find) {
    return find.apply(offset).or(() -> offset == 0 ? Optional.empty() : find.apply(offset - 1));
  }

  private static Optional<Link> find(Document document, int inside) {
    return text(document, inside).stream()
        .flatMap(text -> links(document.source(), text).stream())
        .filter(link -> link.span().contains(inside))
        .findFirst();
  }

  /**
   * Returns the timestamp that has a place, or ends there if none begins: one of a text that may
   * have links, or one of a planning line or a clock.
   */
  static Optional<OrgTimestamp> timestampAt(Document document, int offset) {
    return around(offset, inside -> findTimestamp(document, inside));
  }

  private static Optional<OrgTimestamp> findTimestamp(Document document, int inside) {
    return Trees.path(document, inside).stream()
        .filter(TimestampNode.class::isInstance)
        .map(node -> ((TimestampNode) node).value())
        .findFirst()
        .or(() ->
            text(document, inside).stream()
                .flatMap(text -> InlineParser.all(document.source(), text).stream())
                .filter(object -> object.span().contains(inside))
                .filter(InlineTimestamp.class::isInstance)
                .map(object -> ((InlineTimestamp) object).value())
                .findFirst());
  }

  static List<Link> links(SourceText source, Span text) {
    return InlineParser.all(source, text).stream()
        .filter(Link.class::isInstance)
        .map(Link.class::cast)
        .toList();
  }

  private static Optional<Span> text(Document document, int offset) {
    for (Node node : Trees.path(document, offset).reversed()) {
      Optional<Span> text =
          switch (node) {
            case Paragraph paragraph -> Optional.of(paragraph.span());
            case HeadlineLine headline -> holding(headline.title(), offset);
            case ListItem item -> holding(item.term(), offset);
            case TableRow row ->
                row.cells().stream().filter(cell -> cell.contains(offset)).findFirst();
            case Comment comment -> Optional.of(comment.span());
            case KeywordLine line -> Optional.of(line.span());
            case NodeProperty property -> Optional.of(property.span());
            default -> Optional.empty();
          };
      if (text.isPresent()) {
        return text;
      }
    }
    return Optional.empty();
  }

  private static Optional<Span> holding(Optional<Span> text, int offset) {
    return text.filter(span -> span.contains(offset));
  }

  /** Whether a place is in a row of a table. */
  static boolean isInTable(Document document, int offset) {
    return Trees.path(document, offset).stream().anyMatch(TableRow.class::isInstance);
  }

  /** Whether a place is in a comment or in a drawer of properties: no text for a reader. */
  static boolean isAside(Document document, int offset) {
    return Trees.path(document, offset).stream()
        .anyMatch(node -> node instanceof Comment || node instanceof PropertyDrawer);
  }
}
