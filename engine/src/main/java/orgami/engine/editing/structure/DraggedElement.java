package orgami.engine.editing.structure;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import orgami.engine.editing.structure.Obstacle.OfEditor;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Comment;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.FootnoteDefinition;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Section;
import orgami.orgcore.tree.Trees;
import orgami.orgcore.tree.ZerothSection;

/**
 * Puts the element of the caret in the place of its neighbour, as {@code org-drag-element-backward}
 * and {@code org-drag-element-forward} do. The blank lines between the two and after them stay
 * where they are.
 */
final class DraggedElement {
  /** {@code org-element-affiliated-keywords}: they belong to the element below them. */
  private static final Set<String> AFFILIATED =
      Set.of(
          "CAPTION", "DATA", "HEADER", "HEADERS", "LABEL", "NAME", "PLOT", "RESNAME", "RESULT",
          "RESULTS", "SOURCE", "SRCNAME", "TBLNAME");

  /** Elements that Org has and orgami reads as paragraphs. */
  private static final Pattern UNKNOWN = Pattern.compile("(?m)^[ \\t]*\\\\begin\\{|^%%\\(");

  private final Frame frame;
  private final Lines lines;
  private final SourceText source;
  private final boolean up;

  /**
   * An element with the keyword lines that belong to it.
   *
   * @param end after its last line, without the line ending
   */
  private record Unit(int start, int end, boolean clear) {}

  DraggedElement(Frame frame, boolean up) {
    this.frame = frame;
    this.lines = frame.lines();
    this.source = frame.document().source();
    this.up = up;
  }

  /**
   * @param entry moves the entry, for a caret on the blank lines under its headline (oracle {@code
   *     edit-structure-move-blank-under-headline})
   */
  EditResult result(Supplier<EditResult> entry) {
    int caret = frame.caret();
    // At the end of a text without final newline the caret is on its last line.
    int inside = caret == source.length() && !lines.isStart(caret) ? caret - 1 : caret;
    List<Node> path = Trees.path(frame.document(), inside);
    Container container = null;
    for (int i = 0; i + 1 < path.size(); i++) {
      if (path.get(i + 1) instanceof Element && isHolder(path.get(i))) {
        container = (Container) path.get(i);
      }
    }
    if (container == null) {
      return frame.refused(OfEditor.UNCLEAR_ELEMENT, caret);
    }
    List<Unit> units = units(container);
    int at = units.size() - 1;
    while (at >= 0 && units.get(at).start() > inside) {
      at--;
    }
    if (at < 0) {
      return up && isUnderHeadline(container)
          ? entry.get()
          : frame.refused(OfEditor.UNCLEAR_ELEMENT, caret);
    }
    int other = up ? at - 1 : at + 1;
    if (other < 0 || other == units.size()) {
      return frame.refused(OfEditor.NO_ELEMENT_TO_PASS, units.get(at).start());
    }
    return swap(container, units.get(Math.min(at, other)), units.get(Math.max(at, other)));
  }

  private static boolean isHolder(Node node) {
    return node instanceof Section
        || node instanceof ZerothSection
        || node instanceof Drawer
        || node instanceof Block
        || node instanceof FootnoteDefinition;
  }

  private boolean isUnderHeadline(Container container) {
    int index = frame.entryOf(frame.caret());
    if (!(container instanceof Section) || index < 0) {
      return false;
    }
    Entry entry = frame.entries().get(index);
    return entry.planning().isEmpty() && entry.propertyDrawer().isEmpty();
  }

  private EditResult swap(Container container, Unit first, Unit second) {
    boolean unknown =
        UNKNOWN.matcher(source.text(new Span(container.span().start(), second.end()))).find();
    if (!first.clear() || !second.clear() || unknown) {
      return frame.refused(OfEditor.UNCLEAR_ELEMENT, first.start());
    }
    Span one = new Span(first.start(), first.end());
    Span other = new Span(second.start(), second.end());
    int caret =
        up
            ? first.start() + frame.caret() - second.start()
            : frame.caret() + other.length() + second.start() - first.end();
    List<TextEdit> edits = Moves.swapped(frame, one, other);
    Shape shape = Shape.of(frame.document());
    return frame.edits(edits, caret, file -> Shape.of(file).equals(shape));
  }

  private List<Unit> units(Container container) {
    List<Element> elements = new ArrayList<>();
    for (Node child : container.children()) {
      if (child instanceof Element element) {
        elements.add(element);
      }
    }
    List<Unit> units = new ArrayList<>();
    for (int i = 0; i < elements.size(); i++) {
      if (elements.get(i) instanceof BlankLines) {
        continue;
      }
      int start = elements.get(i).span().start();
      while (isAffiliated(elements.get(i))
          && i + 1 < elements.size()
          && !(elements.get(i + 1) instanceof BlankLines)) {
        i++;
      }
      Element last = elements.get(i);
      boolean named = start < last.span().start();
      int content = lines.skipSpaceBack(last.span().end());
      // In a text with mixed line endings a line may be nothing but a carriage return.
      boolean clear =
          content > start
              && lines.isStart(start)
              && !(last instanceof PropertyDrawer)
              && !(named
                  && (last instanceof KeywordLine
                      || last instanceof Comment
                      || last instanceof Clock));
      int end = content > start ? lines.contentEnd(content) : last.span().end();
      units.add(new Unit(start, end, clear));
    }
    return units;
  }

  private boolean isAffiliated(Element element) {
    if (!(element instanceof KeywordLine line) || line.key().isEmpty()) {
      return false;
    }
    String key = source.text(line.key().get()).toUpperCase(Locale.ROOT);
    int option = key.indexOf('[');
    String name = option < 0 ? key : key.substring(0, option);
    return AFFILIATED.contains(name) || name.startsWith("ATTR_");
  }
}
