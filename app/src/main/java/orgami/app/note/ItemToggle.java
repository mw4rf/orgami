package orgami.app.note;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.engine.editing.lists.ListCommands;
import orgami.engine.editing.lists.ListInput;
import orgami.engine.editing.lists.ListResult;
import orgami.engine.operations.ToggleCheckbox.Change;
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
 * nothing else ({@code org-toggle-item}). The new bullet is always a hyphen. Unlike in Emacs, a
 * blank line becomes an item to write, and a heading, a table, a block and a keyword line stay as
 * they are.
 */
final class ItemToggle {
  private static final String BULLET = "- ";
  private static final String EMPTY_BOX = "[ ]";

  /**
   * The line of the caret.
   *
   * @param first its first character that is not blank, or its end
   * @param end without the line break
   * @param item the one that begins there
   * @param isPlain whether an item can begin there
   */
  private record Line(int first, int end, Optional<ListItem> item, boolean isPlain) {
    static Line of(ListInput input) {
      String text = input.text();
      int start = text.lastIndexOf('\n', input.caret() - 1) + 1;
      int lineFeed = text.indexOf('\n', start);
      int end = lineFeed < 0 ? text.length() : lineFeed;
      if (end > start && text.charAt(end - 1) == '\r') {
        end--;
      }
      int first = start;
      while (first < end && isBlank(text.charAt(first))) {
        first++;
      }
      int at = first;
      List<Node> path =
          Trees.path(OrgParser.parse(SourceText.of(text), input.settings().syntax()), first);
      return new Line(
          first,
          end,
          path.stream()
              .filter(ListItem.class::isInstance)
              .map(ListItem.class::cast)
              .filter(one -> one.bullet().start() == at)
              .findFirst(),
          path.stream().allMatch(ItemToggle::isPlain));
    }
  }

  private ItemToggle() {}

  private static boolean isBlank(char character) {
    return character == ' ' || character == '\t';
  }

  static ListResult of(ListInput input) {
    Line line = Line.of(input);
    if (line.item().isPresent()) {
      int after = line.item().get().bullet().end();
      while (after < line.end() && isBlank(input.text().charAt(after))) {
        after++;
      }
      return edit(new Span(line.first(), after), "", input.caret());
    }
    return line.isPlain()
        ? edit(new Span(line.first(), line.first()), BULLET, input.caret())
        : new ListResult.NothingToDo();
  }

  /**
   * Has the line be an item with a box: an empty one comes where there is none, and one that is
   * there is checked or emptied. The bytes are those of {@code org-toggle-item} and then {@code C-u
   * org-toggle-checkbox}; unlike there, a blank line becomes an item too, to be written.
   */
  static ListResult box(ListInput input) {
    Line line = Line.of(input);
    if (line.item().isPresent()) {
      return line.item().get().checkbox().isPresent()
          ? ListCommands.toggleCheckbox(input, Change.TOGGLE)
          : withBox(input, input.text());
    }
    if (!line.isPlain()) {
      return new ListResult.NothingToDo();
    }
    int first = line.first();
    String text = input.text();
    return withBox(
        new ListInput(
            text.substring(0, first) + BULLET + text.substring(first),
            Math.max(input.caret(), first) + BULLET.length(),
            input.settings(),
            input.preferences()),
        text);
  }

  /**
   * Adds a box to an item, and puts the caret after it.
   *
   * @param before what the text was before it had the item: it has the same lines
   */
  private static ListResult withBox(ListInput input, String before) {
    if (!(ListCommands.toggleCheckbox(input, Change.PRESENCE)
        instanceof ListResult.Edits(List<TextEdit> edits, int caret))) {
      // The box cannot be there, so there is no new item either.
      return ListCommands.toggleCheckbox(input, Change.PRESENCE);
    }
    StringBuilder after = new StringBuilder(input.text());
    edits.reversed().forEach(one -> after.replace(one.start(), one.end(), one.replacement()));
    int box = after.indexOf(EMPTY_BOX, after.lastIndexOf("\n", caret - 1) + 1) + EMPTY_BOX.length();
    int words = box < after.length() && after.charAt(box) == ' ' ? box + 1 : box;
    return new ListResult.Edits(between(before, after.toString()), Math.max(caret, words));
  }

  /** What makes a text of another one with as many lines: in each line, what is not the same. */
  private static List<TextEdit> between(String before, String after) {
    String[] old = before.split("\n", -1);
    String[] now = after.split("\n", -1);
    List<TextEdit> edits = new ArrayList<>();
    int start = 0;
    for (int i = 0; i < old.length; i++) {
      if (!old[i].equals(now[i])) {
        int shorter = Math.min(old[i].length(), now[i].length());
        int same = 0;
        while (same < shorter && old[i].charAt(same) == now[i].charAt(same)) {
          same++;
        }
        int end = 0;
        while (end < shorter - same
            && old[i].charAt(old[i].length() - 1 - end)
                == now[i].charAt(now[i].length() - 1 - end)) {
          end++;
        }
        edits.add(
            new TextEdit(
                start + same,
                start + old[i].length() - end,
                now[i].substring(same, now[i].length() - end)));
      }
      start += old[i].length() + 1;
    }
    return edits;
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
