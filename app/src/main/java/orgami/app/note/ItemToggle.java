package orgami.app.note;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.editing.lists.ListInput;
import orgami.engine.editing.lists.ListResult;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.Section;
import orgami.orgcore.tree.Trees;
import orgami.orgcore.tree.ZerothSection;

/**
 * Makes a list item of the line of the caret, and a line of text of an item, whose bullet goes and
 * nothing else ({@code org-toggle-item}). Below an item of the same level the new one goes on with
 * its bullet, as Enter does; elsewhere it gets a hyphen. A heading, a table and a block stay.
 */
final class ItemToggle {
  /** The indentation, then a bullet without letters: the engine alone knows when these count. */
  private static final Pattern ITEM =
      Pattern.compile("([ \\t]*)(?:([-+*])|(\\d{1,8})([.)]))(?:[ \\t].*)?");

  private ItemToggle() {}

  static ListResult of(ListInput input) {
    String text = input.text();
    SourceText source = SourceText.of(text);
    int start = text.lastIndexOf('\n', input.caret() - 1) + 1;
    int lineFeed = text.indexOf('\n', start);
    int end = lineFeed < 0 ? text.length() : lineFeed;
    int first = start;
    while (first < end && " \t".indexOf(text.charAt(first)) >= 0) {
      first++;
    }
    Document document = OrgParser.parse(source, input.settings().syntax());
    int at = first;
    Optional<ListItem> item =
        Trees.path(document, first).stream()
            .filter(ListItem.class::isInstance)
            .map(ListItem.class::cast)
            .filter(one -> one.bullet().start() == at)
            .findFirst();
    if (item.isPresent()) {
      int after = item.get().bullet().end();
      while (after < end && " \t".indexOf(text.charAt(after)) >= 0) {
        after++;
      }
      return edit(new Span(first, after), "", input.caret());
    }
    if (!Trees.path(document, first).stream().allMatch(ItemToggle::isPlain)) {
      return new ListResult.NothingToDo();
    }
    return edit(new Span(first, first), bullet(text, start, first) + " ", input.caret());
  }

  /** Whether an item can begin in it: a line of text or a blank one, in a list or not. */
  private static boolean isPlain(Node node) {
    return switch (node) {
      case Document _,
          orgami.orgcore.tree.Entry _,
          Section _,
          ZerothSection _,
          PlainList _,
          ListItem _,
          Paragraph _,
          BlankLines _ ->
          true;
      default -> false;
    };
  }

  private static String bullet(String text, int start, int first) {
    if (start > 0) {
      String above = text.substring(text.lastIndexOf('\n', start - 2) + 1, start - 1);
      Matcher item = ITEM.matcher(above.stripTrailing());
      if (item.matches() && item.group(1).equals(text.substring(start, first))) {
        return item.group(2) == null
            ? Integer.parseInt(item.group(3)) + 1 + item.group(4)
            // At the start of a line a star makes a headline.
            : item.group(2).equals("*") && first == start ? "-" : item.group(2);
      }
    }
    return "-";
  }

  private static ListResult edit(Span span, String replacement, int caret) {
    int moved =
        caret >= span.end()
            ? caret + replacement.length() - span.length()
            : Math.min(caret, span.start());
    return new ListResult.Edits(
        List.of(TextEdit.replace(span, replacement)),
        Math.max(moved, span.start() + replacement.length()));
  }
}
