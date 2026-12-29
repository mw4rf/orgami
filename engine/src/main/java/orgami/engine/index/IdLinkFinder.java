package orgami.engine.index;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.TableRow;
import orgami.orgcore.tree.Trees;

/**
 * Finds the {@code id:} links of one file where Org sees objects: titles, paragraphs, those of
 * items and drawers included, terms and cells of tables. Properties, keyword lines, comments and
 * the blocks that hold no Org text have no link.
 */
final class IdLinkFinder {
  private final OrgFile file;
  private final SourceText source;
  private final List<IdLink> found = new ArrayList<>();

  private IdLinkFinder(OrgFile file) {
    this.file = file;
    this.source = file.document().source();
  }

  /** Returns the links in text order. */
  static List<IdLink> links(FileOutline outline) {
    IdLinkFinder finder = new IdLinkFinder(outline.file());
    outline.file().document().zerothSection().ifPresent(s -> finder.readBody(s, Optional.empty()));
    for (EntryInfo entry : outline.entries()) {
      Optional<EntryInfo> holder = Optional.of(entry);
      entry.entry().headline().title().ifPresent(title -> finder.readText(title, holder));
      entry.entry().section().ifPresent(section -> finder.readBody(section, holder));
    }
    return List.copyOf(finder.found);
  }

  private void readBody(Node body, Optional<EntryInfo> holder) {
    if (!mayHaveLink(body.span())) {
      return;
    }
    Trees.walk(
        body,
        node -> {
          switch (node) {
            case Paragraph paragraph -> readText(paragraph.span(), holder);
            case ListItem item -> item.term().ifPresent(term -> readText(term, holder));
            case TableRow row -> row.cells().forEach(cell -> readText(cell, holder));
            default -> {}
          }
          return true;
        });
  }

  private void readText(Span span, Optional<EntryInfo> holder) {
    if (!mayHaveLink(span)) {
      return;
    }
    InlineParser.all(source, span).stream()
        .filter(Link.class::isInstance)
        .map(Link.class::cast)
        .filter(link -> link.kind() == Link.Kind.ID)
        .forEach(link -> found.add(new IdLink(file.path(), holder, link, link.pathText(source))));
  }

  /** Returns whether a text has {@code id:}, in any letter case: few have, and looking is fast. */
  private boolean mayHaveLink(Span span) {
    String text = source.text();
    int colon = text.indexOf(':', span.start(), span.end());
    while (colon >= 0) {
      if (colon - 2 >= span.start() && text.regionMatches(true, colon - 2, "id", 0, 2)) {
        return true;
      }
      colon = text.indexOf(':', colon + 1, span.end());
    }
    return false;
  }
}
