package orgami.engine.editing.structure;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import orgami.engine.editing.structure.Obstacle.OfEditor;
import orgami.engine.operations.EditorParts;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.CheckboxState;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.NodeVisitor;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.PlanningLine;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Trees;

/** Makes headlines of lines and lines of headlines. */
final class ToggleHeading {
  /** {@code org-at-comment-p}: the look of a line decides, also in a block. */
  private static final Pattern COMMENT = Pattern.compile("[ \\t]*#(?:[ \\t].*)?");

  /**
   * What Emacs writes otherwise when it takes a list apart: blanks after a timestamp are doubled, a
   * snippet disappears, the arguments of a macro or of a call lose blanks (oracle {@code
   * edit-structure-toggle-item-text-*}).
   */
  private static final Pattern REWRITTEN =
      Pattern.compile("@@|<%%|call_|\\{\\{\\{[^}]*\\s|[\\[<]\\d{4}-[^\\]>]*[\\]>][ \\t]");

  /** A timestamp that Emacs writes as it is. */
  private static final Pattern PLAIN_STAMP =
      Pattern.compile(
          "[\\[<]\\d{4}-\\d\\d-\\d\\d [^\\]+0-9>\\s-]+(?: \\d\\d:\\d\\d(?:-\\d\\d:\\d\\d)?)?"
              + "(?: (?:\\+|\\+\\+|\\.\\+)\\d+[hdwmy])?(?: -\\d+[hdwmy])?[\\]>]");

  private static final Pattern ANY_STAMP = Pattern.compile("[\\[<]\\d{4}-[^\\]>]*[\\]>]");

  private final Frame frame;
  private final Lines lines;
  private final SourceText source;
  private final int from;
  private final int to;

  /** The items by the start of their line, each with the number of lists that it is in. */
  private final Map<Integer, Place> items = new HashMap<>();

  private record Place(ListItem item, PlainList outermost, int depth) {}

  ToggleHeading(Frame frame) {
    this.frame = frame;
    this.lines = frame.lines();
    this.source = frame.document().source();
    Selection selection = frame.selection();
    this.from =
        skipBlanks(selection.isEmpty() ? lines.start(selection.caret()) : selection.start());
    this.to =
        !selection.isEmpty() && lines.isStart(selection.end())
            ? selection.end()
            : lines.contentEnd(selection.end());
  }

  /** Returns the start of the first line that is neither a comment nor blank. */
  private int skipBlanks(int offset) {
    int at = offset;
    while (at < source.length() && COMMENT.matcher(lines.text(at)).matches()) {
      at = lines.next(at);
    }
    return lines.start(lines.skipSpace(at));
  }

  EditResult result() {
    if (from >= to) {
      return new EditResult.NothingToDo();
    }
    if (frame.headlineAt(from) >= 0) {
      return headlinesToText();
    }
    findItems();
    return items.containsKey(from) ? itemsToHeadlines() : textToHeadlines();
  }

  private EditResult headlinesToText() {
    List<TextEdit> edits = new ArrayList<>();
    for (int line = from; line < to; line = lines.next(line)) {
      int entry = frame.headlineAt(line);
      if (entry >= 0) {
        int stars = frame.entries().get(entry).level();
        edits.add(TextEdit.delete(new Span(line, line + stars + 1)));
      }
    }
    return frame.edits(edits, moved(frame.caret(), edits), _ -> true);
  }

  private EditResult textToHeadlines() {
    int entry = frame.entryOf(from);
    boolean odd = EditorParts.oddLevels(frame.document());
    int level = entry < 0 ? 1 : frame.entries().get(entry).level() + (odd ? 2 : 1);
    String stars = "*".repeat(level) + " ";
    List<TextEdit> edits = new ArrayList<>();
    for (int line = from; line < to; line = lines.next(line)) {
      if (frame.headlineAt(line) >= 0
          || items.containsKey(line)
          || lines.isBlank(line)
          || COMMENT.matcher(lines.text(line)).matches()) {
        continue;
      }
      if (isFixed(line)) {
        return frame.refused(OfEditor.CUTS_STRUCTURE, line);
      }
      edits.add(TextEdit.replace(new Span(line, lines.blanksEnd(line)), stars));
    }
    return edits.isEmpty()
        ? new EditResult.NothingToDo()
        : frame.edits(edits, moved(frame.caret(), edits), _ -> true);
  }

  /** Returns whether a line belongs to something that a headline would cut. */
  private boolean isFixed(int line) {
    return Trees.path(frame.document(), line).stream()
        .anyMatch(node ->
            node instanceof Block
                || node instanceof Drawer
                || node instanceof PropertyDrawer
                || node instanceof PlanningLine);
  }

  /** Emacs writes the start of the line again, and the caret stays before it. */
  private static int moved(int offset, List<TextEdit> edits) {
    int shift = 0;
    for (TextEdit edit : edits) {
      if (offset <= edit.start()) {
        break;
      }
      if (offset <= edit.end()) {
        return edit.start() + shift;
      }
      shift += edit.growth();
    }
    return offset + shift;
  }

  private void findItems() {
    List<PlainList> open = new ArrayList<>();
    Trees.walk(
        frame.document(),
        new NodeVisitor() {
          @Override
          public boolean enter(Node node) {
            if (node instanceof PlainList list) {
              open.add(list);
            } else if (node instanceof ListItem item) {
              items.putIfAbsent(
                  lines.start(item.bullet().start()),
                  new Place(item, open.getFirst(), open.size()));
            }
            return true;
          }

          @Override
          public void leave(Container node) {
            if (node instanceof PlainList) {
              open.removeLast();
            }
          }
        });
  }

  private EditResult itemsToHeadlines() {
    Place first = items.get(from);
    int entry = frame.entryOf(from);
    boolean odd = EditorParts.oddLevels(frame.document());
    int level = entry < 0 ? 0 : frame.entries().get(entry).level();
    int reduced = odd ? (level + 1) / 2 : level;
    List<TextEdit> edits = new ArrayList<>();
    List<Span> blanks = new ArrayList<>();
    Place previous = first;
    int end = from;
    for (int line = from; line < to; line = lines.next(line)) {
      if (lines.isBlank(line)) {
        blanks.add(new Span(line, lines.next(line)));
        continue;
      }
      Place place = items.get(line);
      if (place == null || place.depth() < first.depth() || blanks.size() > 1) {
        return frame.refused(OfEditor.UNUSUAL_ITEM, line);
      }
      // A blank line stays only before the items inside another one (oracle
      // edit-structure-toggle-region-items-spaced-nested).
      if (place.depth() <= previous.depth()) {
        blanks.forEach(blank -> edits.add(TextEdit.delete(blank)));
      }
      blanks.clear();
      int depth = reduced + 1 + place.depth() - first.depth();
      String stars = "*".repeat(odd ? 2 * depth - 1 : depth) + " ";
      if (isRewritten(place.item(), line)) {
        return frame.refused(OfEditor.ITEM_TEXT_REWRITTEN, line);
      }
      edits.add(headline(place.item(), line, stars));
      previous = place;
      end = lines.next(line);
    }
    if (lines.isStart(to) && lines.skipSpaceBack(first.outermost().span().end()) > to) {
      // Emacs takes the start of the next line with it (oracle
      // edit-structure-toggle-region-items-line-start).
      return frame.refused(OfEditor.UNUSUAL_ITEM, to);
    }
    int caret = frame.caret();
    boolean inList =
        from <= caret && (caret < end || end == source.length() && !lines.isStart(end));
    return frame.edits(edits, inList ? from : moved(caret, edits), _ -> true);
  }

  private boolean isRewritten(ListItem item, int line) {
    String text = source.text(new Span(item.bullet().end(), lines.contentEnd(line)));
    return REWRITTEN.matcher(text).find()
        || ANY_STAMP
            .matcher(text)
            .results()
            .anyMatch(stamp -> !PLAIN_STAMP.matcher(stamp.group()).matches());
  }

  /** Writes stars, and the state of the box, in place of all that is before the text of an item. */
  private TextEdit headline(ListItem item, int line, String stars) {
    int end = lines.contentEnd(line);
    int text = item.bullet().end();
    text = Math.max(text, item.counter().map(Span::end).orElse(0));
    text = Math.max(text, item.checkbox().map(Span::end).orElse(0));
    text = Math.min(lines.blanksEnd(text), end);
    String start = stars + item.checkboxState(source).map(this::keyword).orElse("");
    if (item.term().isPresent()) {
      // The term gets a space at both sides, and of the blanks before the colons one goes away
      // (oracle edit-structure-toggle-item-term, edit-structure-toggle-item-text-termspaces).
      int colons = lines.blanksEnd(item.term().get().end());
      int after = Math.min(lines.blanksEnd(colons + "::".length()), end);
      String term = source.text(new Span(item.term().get().start(), colons - 1));
      return TextEdit.replace(new Span(line, after), start + " " + term + " ");
    }
    return TextEdit.replace(new Span(line, text), start);
  }

  private String keyword(CheckboxState box) {
    TodoKeywords keywords = frame.editor().settings().keywords();
    boolean done = box == CheckboxState.CHECKED;
    List<String> words = done ? keywords.done() : keywords.active();
    return (words.isEmpty() ? done ? "DONE" : "TODO" : words.getFirst()) + " ";
  }
}
