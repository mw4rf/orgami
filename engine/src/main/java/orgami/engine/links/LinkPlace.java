package orgami.engine.links;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import orgami.engine.index.FileOutline;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Comment;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.Table;
import orgami.orgcore.tree.Trees;

/**
 * A link that Emacs opens where it is written, also where Org sees no objects: in the value of a
 * keyword line or of a property, and in a comment (oracle {@code links/places}). Such a link is no
 * {@link FoundLink}: it shows nowhere, but it must not lead elsewhere when a file is moved.
 *
 * @param isObject whether Org sees it as an object of the text. Elsewhere, no abbreviation of the
 *     file counts
 */
record LinkPlace(Link link, boolean isObject, Hold hold) {
  /** What a change of the link would do besides. */
  enum Hold {
    /** Nothing. */
    NONE,
    /** It is in an archive location, where a percent sign has a meaning. */
    LOCATION,
    /** It is what an abbreviation stands for, on which other links depend. */
    ABBREVIATION,
    /** It is in a line {@code #+INCLUDE:} or {@code #+SETUPFILE:}. */
    INCLUDED,
    /** Other links look for this very text, or the line is not read as Org does. */
    FIXED
  }

  /** The lines that belong to the element after them, beside those that start with ATTR. */
  private static final Set<String> AFFILIATED =
      Set.of(
          "CAPTION", "DATA", "HEADER", "HEADERS", "LABEL", "NAME", "PLOT", "RESNAME", "RESULT",
          "RESULTS", "SOURCE", "SRCNAME", "TBLNAME");

  private static final String CAPTION = "CAPTION";

  /** Returns those of a file; the order depends on the structure of the file only. */
  static List<LinkPlace> all(FileOutline outline) {
    List<LinkPlace> found = new ArrayList<>();
    FoundLink.all(outline).forEach(one -> found.add(new LinkPlace(one.link(), true, Hold.NONE)));
    SourceText source = outline.file().document().source();
    outline
        .file()
        .document()
        .zerothSection()
        .ifPresent(section -> add(found, source, section, section.span()));
    for (Entry entry : outline.file().document().allEntries()) {
      entry.propertyDrawer().ifPresent(drawer -> add(found, source, drawer, drawer.span()));
      entry.section().ifPresent(section -> add(found, source, section, section.span()));
    }
    return List.copyOf(found);
  }

  private static void add(List<LinkPlace> found, SourceText source, Node part, Span span) {
    if (!FoundLink.mayHaveLink(source, span)) {
      return;
    }
    Trees.walk(
        part,
        node -> {
          switch (node) {
            case NodeProperty property ->
                property
                    .value()
                    .ifPresent(value -> written(found, source, value, hold(source, property)));
            case Comment comment -> written(found, source, comment.span(), Hold.NONE);
            case Block block when isComment(source, block) -> {
              paragraphs(source, block.contents())
                  .forEach(text -> written(found, source, text, Hold.NONE));
              return false;
            }
            // Its formulas are a part of it.
            case Table _ -> {
              return false;
            }
            case Container container -> keywords(found, source, container.children());
            default -> {}
          }
          return true;
        });
  }

  private static Hold hold(SourceText source, NodeProperty property) {
    return switch (property.name(source).map(source::text).orElse("").toUpperCase(Locale.ROOT)) {
      case "ARCHIVE" -> Hold.LOCATION;
      case "ID", "CUSTOM_ID" -> Hold.FIXED;
      default -> Hold.NONE;
    };
  }

  private static boolean isComment(SourceText source, Block block) {
    return block.name().map(source::text).filter("comment"::equalsIgnoreCase).isPresent();
  }

  /** Org looks no further than the blank lines around. */
  private static List<Span> paragraphs(SourceText source, Span lines) {
    List<Span> found = new ArrayList<>();
    if (lines.isEmpty()) {
      return found;
    }
    int start = lines.start();
    int last = source.positionAt(lines.end() - 1).line();
    for (int line = source.positionAt(lines.start()).line(); line <= last; line++) {
      Span span = source.lineSpan(line);
      if (source.text(span).isBlank()) {
        found.add(new Span(start, span.start()));
        start = span.end();
      }
    }
    found.add(new Span(start, lines.end()));
    return found;
  }

  private static void keywords(
      List<LinkPlace> found, SourceText source, List<? extends Node> nodes) {
    for (int i = 0; i < nodes.size(); i++) {
      if (!(nodes.get(i) instanceof KeywordLine line) || line.value().isEmpty()) {
        continue;
      }
      Span value = line.value().get();
      String key = key(source, line);
      if (key.startsWith(CAPTION + "[")) {
        // A short caption with a link: its colon was taken for the end of the key.
        Span both = new Span(line.key().orElseThrow().start() + CAPTION.length() + 1, value.end());
        objects(found, source, both, Hold.FIXED);
      } else if (isAffiliated(key) && isAttached(source, nodes, i)) {
        // Org reads the objects of a caption, and nothing in the other ones.
        if (key.equals(CAPTION)) {
          objects(found, source, value, Hold.NONE);
        }
      } else {
        switch (key) {
          // A call, and the first line of a dynamic block, are no keyword lines for Org.
          case "CALL", "BEGIN" -> {}
          case "LINK" -> written(found, source, value, Hold.ABBREVIATION);
          case "INCLUDE", "SETUPFILE" -> written(found, source, value, Hold.INCLUDED);
          case "ARCHIVE" -> written(found, source, value, Hold.LOCATION);
          default -> written(found, source, value, Hold.NONE);
        }
      }
    }
  }

  private static String key(SourceText source, KeywordLine line) {
    return line.key().map(source::text).orElse("").toUpperCase(Locale.ROOT);
  }

  private static boolean isAffiliated(String key) {
    return AFFILIATED.contains(key) || key.startsWith("ATTR_");
  }

  /** Returns whether an element follows a line, with nothing in between but lines of its kind. */
  private static boolean isAttached(SourceText source, List<? extends Node> nodes, int line) {
    int next = line + 1;
    while (next < nodes.size()
        && nodes.get(next) instanceof KeywordLine other
        && isAffiliated(key(source, other))) {
      next++;
    }
    return next < nodes.size()
        && nodes.get(next) instanceof Element
        && !(nodes.get(next) instanceof BlankLines);
  }

  private static void written(List<LinkPlace> found, SourceText source, Span span, Hold hold) {
    if (FoundLink.mayHaveLink(source, span)) {
      InlineParser.links(source, span).forEach(link -> found.add(new LinkPlace(link, false, hold)));
    }
  }

  private static void objects(List<LinkPlace> found, SourceText source, Span span, Hold hold) {
    if (FoundLink.mayHaveLink(source, span)) {
      InlineParser.all(source, span).stream()
          .filter(Link.class::isInstance)
          .map(Link.class::cast)
          .forEach(link -> found.add(new LinkPlace(link, true, hold)));
    }
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "LinkPlace[span=" + link.span() + ", hold=" + hold + "]";
  }
}
