package orgami.orgcore.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Comment;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.FixedWidth;
import orgami.orgcore.tree.FootnoteDefinition;
import orgami.orgcore.tree.HorizontalRule;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.PlanningLine;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Table;
import orgami.orgcore.tree.Trees;

/**
 * Describes the elements of a document as the dumps of Emacs do: type, first line, and last line
 * that is not blank, a container before its contents.
 */
final class ElementLines {
  private ElementLines() {}

  static List<String> beforeFirstHeadline(Document document) {
    List<String> lines = new ArrayList<>();
    document.zerothSection().ifPresent(section -> add(lines, document.source(), section));
    return lines;
  }

  static List<String> of(Document document, Entry entry) {
    List<String> lines = new ArrayList<>();
    entry.planning().ifPresent(line -> add(lines, document.source(), line));
    entry.propertyDrawer().ifPresent(drawer -> add(lines, document.source(), drawer));
    entry.section().ifPresent(section -> add(lines, document.source(), section));
    return lines;
  }

  /** Parses the body of an entry whose first line is number 1, and joins its lines. */
  static String ofBody(String body) {
    Document document =
        ParserChecks.parseChecked(SourceText.of("* a\n" + body), SyntaxSettings.DEFAULTS, "body");
    List<String> lines = new ArrayList<>();
    for (String line : of(document, document.entries().getFirst())) {
      String[] parts = line.split("[ -](?=\\d)");
      lines.add(
          parts[0]
              + " "
              + (Integer.parseInt(parts[1]) - 1)
              + "-"
              + (Integer.parseInt(parts[2]) - 1));
    }
    return String.join("; ", lines);
  }

  private static void add(List<String> lines, SourceText source, Node root) {
    Trees.walk(
        root,
        node -> {
          type(source, node).ifPresent(type -> lines.add(type + " " + range(source, node)));
          // For Emacs the text of a verse block and the formulas of a table are no elements.
          if (node instanceof Table table) {
            table.rows().forEach(row -> lines.add("table-row " + range(source, row)));
            return false;
          }
          return !(node instanceof Block block
              && blockType(source.text(block.name().orElseThrow())).equals("verse-block"));
        });
  }

  private static String range(SourceText source, Node node) {
    int first = source.positionAt(node.span().start()).line();
    int last = source.positionAt(node.span().end() - 1).line();
    while (last > first && source.text(source.lineSpan(last)).isBlank()) {
      last--;
    }
    return (first + 1) + "-" + (last + 1);
  }

  private static Optional<String> type(SourceText source, Node node) {
    return Optional.ofNullable(
        switch (node) {
          case PlanningLine _ -> "planning";
          case PropertyDrawer _ -> "property-drawer";
          case Drawer _ -> "drawer";
          case Clock _ -> "clock";
          case Paragraph _ -> "paragraph";
          case KeywordLine _ -> "keyword";
          case Comment _ -> "comment";
          case FixedWidth _ -> "fixed-width";
          case HorizontalRule _ -> "horizontal-rule";
          case FootnoteDefinition _ -> "footnote-definition";
          case PlainList _ -> "plain-list";
          case ListItem _ -> "item";
          case Table _ -> "table";
          case Block block -> blockType(source.text(block.name().orElseThrow()));
          default -> null;
        });
  }

  private static String blockType(String name) {
    return switch (OrgCharacters.foldCase(name)) {
      case "center", "comment", "example", "export", "quote", "src", "verse" ->
          OrgCharacters.foldCase(name) + "-block";
      default -> "special-block";
    };
  }
}
