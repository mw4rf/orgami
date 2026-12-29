package orgami.engine.index;

import java.util.ArrayList;
import java.util.List;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.TableRow;
import orgami.orgcore.tree.Trees;

/**
 * Finds the timestamps of titles, bodies and property values where the agenda of Org reads them
 * (oracle {@code agenda/timestamp-places.org}): in paragraphs, those of items, drawers and quotes
 * included, in terms and in cells of tables; not in keyword lines, comments, raw blocks, verbatim
 * text and links. Those of planning and clock lines are nodes of the tree and are not here.
 */
public final class InlineTimestamps {
  private InlineTimestamps() {}

  /** Returns the timestamps of an entry without its children, active or not, in text order. */
  public static List<InlineTimestamp> of(EntryInfo entry) {
    SourceText source = entry.file().document().source();
    List<InlineTimestamp> found = new ArrayList<>();
    entry.entry().headline().title().ifPresent(title -> read(source, title, found));
    entry.entry().propertyDrawer().ifPresent(drawer -> readBody(source, drawer, found));
    entry.entry().section().ifPresent(section -> readBody(source, section, found));
    return List.copyOf(found);
  }

  /** Returns the timestamps below a node of a document, active or not, in text order. */
  public static List<InlineTimestamp> in(SourceText source, Node body) {
    List<InlineTimestamp> found = new ArrayList<>();
    readBody(source, body, found);
    return List.copyOf(found);
  }

  private static void readBody(SourceText source, Node body, List<InlineTimestamp> found) {
    if (!mayHaveTimestamp(source, body.span())) {
      return;
    }
    Trees.walk(
        body,
        node -> {
          switch (node) {
            case Paragraph paragraph -> read(source, paragraph.span(), found);
            case ListItem item -> item.term().ifPresent(term -> read(source, term, found));
            case TableRow row -> row.cells().forEach(cell -> read(source, cell, found));
            case NodeProperty line -> line.value().ifPresent(value -> read(source, value, found));
            default -> {}
          }
          return true;
        });
  }

  private static void read(SourceText source, Span span, List<InlineTimestamp> found) {
    if (mayHaveTimestamp(source, span)) {
      InlineParser.all(source, span).stream()
          .filter(InlineTimestamp.class::isInstance)
          .map(InlineTimestamp.class::cast)
          .forEach(found::add);
    }
  }

  /** Few texts have a bracket before a digit or a diary expression, and looking is fast. */
  private static boolean mayHaveTimestamp(SourceText source, Span span) {
    String text = source.text();
    for (int at = span.start(); at < span.end() - 1; at++) {
      char c = text.charAt(at);
      if (c == '<' || c == '[') {
        char next = text.charAt(at + 1);
        if (next >= '0' && next <= '9' || next == '%') {
          return true;
        }
      }
    }
    return false;
  }
}
