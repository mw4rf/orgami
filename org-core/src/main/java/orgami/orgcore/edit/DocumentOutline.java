package orgami.orgcore.edit;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.StructureDigest;
import orgami.orgcore.tree.StructureDigest.Body;
import orgami.orgcore.tree.StructureDigest.EntryDigest;
import orgami.orgcore.tree.StructureDigest.Property;
import orgami.orgcore.tree.Token;
import orgami.orgcore.tree.TokenKind;
import orgami.orgcore.tree.Trees;

/**
 * The structure of a whole document, as an {@link EditPlan} states it.
 *
 * @param zerothSection what precedes the first headline, also when there is nothing
 * @param entries every entry at any depth, in the order of {@code Document.allEntries}
 */
public record DocumentOutline(BodyOutline zerothSection, List<EntryOutline> entries) {
  private static final String BEGIN = "#+begin_";
  private static final String END = "#+end_";

  public DocumentOutline {
    entries = List.copyOf(entries);
  }

  public static DocumentOutline of(Document document) {
    StructureDigest digest = StructureDigest.of(document);
    List<Entry> entries = document.allEntries();
    List<EntryOutline> outlines = new ArrayList<>(entries.size());
    for (int i = 0; i < entries.size(); i++) {
      EntryDigest entry = digest.entries().get(i);
      outlines.add(
          new EntryOutline(
              entry.level(),
              entry.keyword(),
              entry.priority(),
              entry.commented(),
              entry.title(),
              entry.tags(),
              entry.planning(),
              body(document.source(), entry.body(), entries.get(i).section())));
    }
    return new DocumentOutline(
        body(document.source(), digest.zerothSection(), document.zerothSection()), outlines);
  }

  /**
   * Returns where the lines of {@link BodyOutline#unbalanced} are, in the same order.
   *
   * @param section of an entry, or before the first headline
   */
  public static List<Span> unbalanced(SourceText source, Container section) {
    List<Span> found = new ArrayList<>();
    Trees.walk(
        section,
        node -> {
          found.addAll(unbalancedIn(source, node));
          return true;
        });
    return found;
  }

  private static List<Span> unbalancedIn(SourceText source, Node node) {
    return switch (node) {
      case Block block -> openingsInside(source, block);
      case Paragraph paragraph -> delimiters(source, paragraph.span());
      default -> List.of();
    };
  }

  private static BodyOutline body(
      SourceText source, Body digest, Optional<? extends Container> elements) {
    List<String> blocks = new ArrayList<>();
    List<Property> keywords = new ArrayList<>();
    List<String> unbalanced = new ArrayList<>();
    elements.ifPresent(root ->
        Trees.walk(
            root,
            node -> {
              unbalancedIn(source, node).forEach(line -> unbalanced.add(source.text(line)));
              switch (node) {
                case Block block -> blocks.add(text(source, block.name()));
                case KeywordLine line ->
                    keywords.add(
                        new Property(text(source, line.key()), text(source, line.value())));
                default -> {}
              }
              return true;
            }));
    return new BodyOutline(digest.properties(), digest.drawers(), blocks, keywords, unbalanced);
  }

  private static String text(SourceText source, Optional<Span> span) {
    return span.map(source::text).orElse("");
  }

  /**
   * Returns the lines of literal text that open a block with the name of the block around them. The
   * outer opening then has the end that was meant for the inner one.
   */
  private static List<Span> openingsInside(SourceText source, Block block) {
    String opening = BEGIN + text(source, block.name());
    List<Span> found = new ArrayList<>();
    for (Node child : block.children()) {
      if (child instanceof Token(Span span, TokenKind kind) && kind == TokenKind.TEXT) {
        for (Span place : lines(source, span)) {
          String line = source.text(place);
          if (startsWith(line, opening)
              && (line.length() == opening.length()
                  || OrgCharacters.isWhitespace(line.charAt(opening.length())))) {
            found.add(place);
          }
        }
      }
    }
    return found;
  }

  /** Returns the lines of a paragraph that have the shape of a delimiter. */
  private static List<Span> delimiters(SourceText source, Span paragraph) {
    return lines(source, paragraph).stream()
        .filter(line -> isDelimiter(source.text(line)))
        .toList();
  }

  private static boolean isDelimiter(String line) {
    if (startsWith(line, BEGIN) || startsWith(line, END)) {
      return true;
    }
    int last = line.length() - 1;
    return last > 1
        && line.charAt(0) == ':'
        && line.charAt(last) == ':'
        && OrgCharacters.nameEnd(line, 1, last) == last;
  }

  private static boolean startsWith(String line, String prefix) {
    return line.regionMatches(true, 0, prefix, 0, prefix.length());
  }

  /**
   * Returns the lines that a span touches, whole, without the blanks around them. The text of a
   * list item starts inside a line, which begins with the bullet and so is no delimiter.
   */
  private static List<Span> lines(SourceText source, Span span) {
    List<Span> lines = new ArrayList<>();
    int first = source.positionAt(span.start()).line();
    for (int line = first;
        line < source.lineCount() && source.lineStart(line) < span.end();
        line++) {
      int start = contentStart(source, line);
      int end = source.lineContentEnd(line);
      while (start < end && OrgCharacters.isBlank(source.charAt(start))) {
        start++;
      }
      while (end > start && OrgCharacters.isBlank(source.charAt(end - 1))) {
        end--;
      }
      lines.add(new Span(start, end));
    }
    return lines;
  }

  /** The parser reads the first line as if the byte order mark were not there. */
  private static int contentStart(SourceText source, int line) {
    int start = source.lineStart(line);
    return start == 0 && source.charAt(0) == '\uFEFF' ? 1 : start;
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "DocumentOutline[entries=" + entries.size() + "]";
  }
}
