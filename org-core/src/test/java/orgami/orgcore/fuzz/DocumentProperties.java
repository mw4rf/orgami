package orgami.orgcore.fuzz;

import static orgami.orgcore.fuzz.PropertyViolation.require;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.StatisticsCookie;
import orgami.orgcore.logbook.LogRecord;
import orgami.orgcore.logbook.Logbook;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Comment;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.FileKeyword;
import orgami.orgcore.tree.FixedWidth;
import orgami.orgcore.tree.FootnoteDefinition;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.HorizontalRule;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Leaf;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.NodeVisitor;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningLine;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Section;
import orgami.orgcore.tree.StructureDigest;
import orgami.orgcore.tree.Table;
import orgami.orgcore.tree.TableRow;
import orgami.orgcore.tree.Tiling;
import orgami.orgcore.tree.TimestampNode;
import orgami.orgcore.tree.Token;
import orgami.orgcore.tree.TokenKind;
import orgami.orgcore.tree.Trees;
import orgami.orgcore.tree.ZerothSection;

/**
 * What must hold for the document of any text (plan/TESTING.md §3, SAFETY S1 and S2). Every typed
 * accessor of every node is called too, because a parser that is total is of no use if reading its
 * tree is not.
 */
final class DocumentProperties {
  private final BiFunction<SourceText, SyntaxSettings, Document> parser;
  private final InlineProperties inline = new InlineProperties();

  DocumentProperties() {
    this(OrgParser::parse);
  }

  /** Checks another parser, to show that a wrong one is found out. */
  DocumentProperties(BiFunction<SourceText, SyntaxSettings, Document> parser) {
    this.parser = parser;
  }

  Document check(SourceText source, SyntaxSettings settings) {
    Document document =
        TimeBudget.DEFAULT.run("parser", source.length(), () -> parser.apply(source, settings));
    checkTiling(source, document);
    checkOutline(source, document);

    Document again = parser.apply(SourceText.of(document.text()), settings);
    require(shape(document) == shape(again), "determinism", 0);
    require(
        StructureDigest.of(document).equals(StructureDigest.of(again)), "digest idempotence", 0);

    Trees.walk(
        document,
        node -> {
          checkNode(source, settings, node);
          return true;
        });
    for (FileKeyword keyword : FileKeyword.values()) {
      document.fileKeywords(keyword);
    }
    return document;
  }

  /** Independent of {@link Tiling}, which is checked against the same text. */
  private static void checkTiling(SourceText source, Document document) {
    require(document.text().equals(source.text()), "text", 0);
    Optional<Tiling.Defect> defect = Tiling.firstDefect(document);
    require(defect.isEmpty(), "tiling", defect.map(Tiling.Defect::offset).orElse(0));
    int covered = 0;
    for (Leaf leaf : Trees.leaves(document)) {
      Span span = leaf.span();
      require(span.start() == covered && !span.isEmpty(), "leaves", covered);
      require(InlineProperties.notInPair(source, span.end()), "surrogates", span.end());
      covered = span.end();
    }
    require(covered == source.length(), "leaves", covered);
  }

  /** The entries start at the lines that begin with stars and a space, and nowhere else. */
  private static void checkOutline(SourceText source, Document document) {
    List<Integer> expected = new ArrayList<>();
    for (int line = 0; line < source.lineCount(); line++) {
      int start = source.lineStart(line);
      if (line == 0 && source.charAt(0) == '\uFEFF') {
        start++;
      }
      int at = start;
      while (at < source.length() && source.charAt(at) == '*') {
        at++;
      }
      if (at > start && at < source.length() && source.charAt(at) == ' ') {
        expected.add(start);
      }
    }
    List<Integer> found = new ArrayList<>();
    Trees.walk(
        document,
        new NodeVisitor() {
          private final Deque<Integer> levels = new ArrayDeque<>();

          @Override
          public boolean enter(Node node) {
            if (node instanceof Entry entry) {
              int start = entry.span().start();
              found.add(start);
              require(levels.isEmpty() || levels.peek() < entry.level(), "nesting", start);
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
    require(found.equals(expected), "outline", 0);
  }

  /** Two trees with the same nodes at the same places have the same shape. */
  private static long shape(Document document) {
    long[] hash = {1};
    Trees.walk(
        document,
        node -> {
          int kind =
              node instanceof Token token ? token.kind().ordinal() : node.getClass().hashCode();
          hash[0] = 1_000_003 * hash[0] + kind;
          hash[0] = 1_000_003 * hash[0] + node.span().start();
          hash[0] = 1_000_003 * hash[0] + node.span().end();
          return true;
        });
    return hash[0];
  }

  private void checkNode(SourceText source, SyntaxSettings settings, Node node) {
    if (node instanceof Element) {
      int end = node.span().end();
      boolean wholeLines = end == source.length() || source.charAt(end - 1) == '\n';
      require(wholeLines, "element ends with a line", end);
    }
    switch (node) {
      case Document document ->
          document.byteOrderMark().ifPresent(mark -> inside(node, mark.span()));
      case ZerothSection section -> section.propertyDrawer();
      case Entry entry -> inside(entry, entry.ownSpan());
      case HeadlineLine headline -> checkHeadline(source, settings, headline);
      case PlanningLine planning -> {
        require(!planning.pairs().isEmpty(), "planning line", node.span().start());
        for (PlanningKeyword keyword : PlanningKeyword.values()) {
          planning.pair(keyword);
        }
      }
      case PlanningPair pair -> pair.timestamp().ifPresent(stamp -> inside(node, stamp.span()));
      case PropertyDrawer drawer -> {
        inside(node, drawer.contents());
        int start = drawer.contents().start();
        for (NodeProperty property : drawer.properties()) {
          require(property.span().start() == start, "property lines", start);
          start = property.span().end();
        }
        require(start == drawer.contents().end(), "property lines", start);
      }
      case NodeProperty property -> {
        inside(node, property.key().orElseThrow());
        inside(property.key().orElseThrow(), property.name(source).orElseThrow());
        inside(node, property.value());
      }
      case Drawer drawer -> {
        inside(node, drawer.name().orElseThrow());
        inside(node, drawer.contents());
        drawer.elements();
        Logbook.clocks(drawer);
        Logbook.records(source, drawer).forEach(record -> checkRecord(source, node, record));
      }
      case Block block -> {
        inside(node, block.name().orElseThrow());
        inside(node, block.parameters());
        inside(node, block.contents());
        block.elements();
      }
      case KeywordLine line -> {
        inside(node, line.key().orElseThrow());
        inside(node, line.value());
        line.fileKeyword(source);
      }
      case PlainList list -> require(!list.items().isEmpty(), "list", node.span().start());
      case ListItem item -> checkItem(source, item);
      case Table table ->
          require(
              table.rows().size() + table.formulas().size() == table.children().size(),
              "table",
              node.span().start());
      case TableRow row -> {
        int at = node.span().start();
        for (Span cell : row.cells()) {
          inside(node, cell);
          require(cell.start() >= at, "cells", cell.start());
          at = cell.end();
          inline.check(source, cell);
        }
      }
      case FootnoteDefinition definition -> inside(node, definition.name().orElseThrow());
      case Clock clock -> {
        clock.start();
        clock.end();
        clock.writtenDuration(source);
        inside(node, clock.duration());
        require(
            clock.timestamp().isPresent() || clock.duration().isPresent(),
            "clock",
            node.span().start());
      }
      case TimestampNode stamp ->
          TimestampProperties.checkValue(
              source.text(node.span()), stamp.value(), node.span().start());
      case Paragraph _ -> inline.check(source, node.span());
      case Token(Span span, TokenKind kind) -> {
        if (kind == TokenKind.TITLE || kind == TokenKind.TERM) {
          inline.check(source, span);
        }
      }
      case Section _, Comment _, FixedWidth _, HorizontalRule _, BlankLines _ -> {}
    }
  }

  private static void checkHeadline(
      SourceText source, SyntaxSettings settings, HeadlineLine headline) {
    int start = headline.span().start();
    int stars = headline.token(TokenKind.STARS).orElseThrow().length();
    require(headline.level() == stars, "level", start);
    headline
        .keyword()
        .ifPresent(keyword ->
            require(settings.todoKeywords().contains(source.text(keyword)), "keyword", start));
    headline.cookieInTitle().ifPresent(cookie -> inside(headline.title().orElseThrow(), cookie));
    headline.commentInTitle().ifPresent(word -> inside(headline.title().orElseThrow(), word));
    inside(headline, headline.priority());
    inside(headline, headline.commentKeyword());
    require(headline.commented() == headline.commentKeyword().isPresent(), "comment", start);
    inside(headline, headline.trailingWhitespace());
    List<Span> tags = headline.tagSpans(source);
    for (Span tag : tags) {
      inside(headline.tags().orElseThrow(), tag);
    }
    require(headline.tagNames(source).size() == tags.size(), "tags", start);
    require(headline.tagNamesWithEmpty(source).size() >= tags.size(), "tags", start);
    headline
        .title()
        .ifPresent(title -> {
          for (StatisticsCookie cookie : StatisticsCookie.findAll(source, title)) {
            inside(title, cookie.span());
          }
        });
  }

  private static void checkItem(SourceText source, ListItem item) {
    inside(item, item.bullet());
    item.ordered(source);
    inside(item, item.counter());
    inside(item, item.checkbox());
    require(
        item.checkbox().isPresent() == item.checkboxState(source).isPresent(),
        "checkbox",
        item.span().start());
    inside(item, item.term());
    inside(item, item.contents());
    item.elements();
    Logbook.record(source, item).ifPresent(record -> checkRecord(source, item, record));
  }

  private static void checkRecord(SourceText source, Node host, LogRecord record) {
    inside(host, record.span());
    inside(record.span(), record.at().span());
    record.note().ifPresent(note -> inside(record.span(), note));
    record.noteText(source);
  }

  private static void inside(Node node, Optional<Span> part) {
    part.ifPresent(span -> inside(node.span(), span));
  }

  private static void inside(Node node, Span part) {
    inside(node.span(), part);
  }

  private static void inside(Span outer, Span inner) {
    require(outer.contains(inner), "part inside node", outer.start());
  }

  /** Returns the objects of every text of a document, for the test of the generator. */
  List<InlineObject> inlineObjects(Document document) {
    List<InlineObject> found = new ArrayList<>();
    Trees.walk(
        document,
        node -> {
          boolean host =
              node instanceof Paragraph
                  || node instanceof Token(Span _, TokenKind kind) && kind == TokenKind.TITLE;
          if (host) {
            found.addAll(inline.check(document.source(), node.span()));
          }
          return true;
        });
    return found;
  }
}
