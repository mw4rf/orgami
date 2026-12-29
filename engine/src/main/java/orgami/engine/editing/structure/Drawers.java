package orgami.engine.editing.structure;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.engine.editing.structure.Obstacle.OfEditor;
import orgami.engine.operations.EditorParts;
import orgami.engine.operations.Refusal;
import orgami.engine.preferences.FormatPreferences;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Section;
import orgami.orgcore.tree.Trees;
import orgami.orgcore.tree.ZerothSection;

/** Writes drawers. */
final class Drawers {
  private static final Pattern COMMENT = Pattern.compile("[ \\t]*#(?:[ \\t].*)?");

  private final Frame frame;
  private final Lines lines;
  private final SourceText source;

  Drawers(Frame frame) {
    this.frame = frame;
    this.lines = frame.lines();
    this.source = frame.document().source();
  }

  EditResult named(String name) {
    boolean valid =
        !name.isEmpty()
            && OrgCharacters.nameEnd(name, 0, name.length()) == name.length()
            && !name.equalsIgnoreCase("END")
            && !name.equalsIgnoreCase("PROPERTIES");
    if (!valid) {
      return frame.refused(Refusal.INVALID_DRAWER_NAME, frame.caret());
    }
    return frame.selection().isEmpty() ? atCaret(name) : around(name);
  }

  /** The drawer has one empty line for the caret, and cuts the line that the caret is in. */
  private EditResult atCaret(String name) {
    int caret = frame.caret();
    String ending = lines.ending();
    String before = lines.isStart(caret) ? "" : ending;
    String opening = ":" + name + ":" + ending;
    int start = caret + before.length();
    return frame.edits(
        List.of(TextEdit.insert(caret, before + opening + ending + ":END:" + ending)),
        start + opening.length(),
        file -> hasDrawer(file, start, name, bodyBefore(start - 1)));
  }

  private EditResult around(String name) {
    Selection selection = frame.selection();
    int from = lines.start(selection.start());
    int to = selection.end();
    if (frame.entries().stream()
        .map(entry -> entry.span().start())
        .anyMatch(start -> from <= start && start < to)) {
      return frame.refused(OfEditor.HEADLINE_IN_DRAWER, from);
    }
    // Blank lines at both ends stay outside.
    int first = lines.start(lines.skipSpace(from));
    int last = lines.skipSpaceBack(to);
    if (last <= first) {
      return frame.refused(OfEditor.NOTHING_SELECTED, from);
    }
    if (last != lines.contentEnd(last)) {
      return frame.refused(OfEditor.PART_OF_LINE, last);
    }
    if (!isAtMargin(first)) {
      return frame.refused(OfEditor.INDENTED_DRAWER, first);
    }
    String opening = ":" + name + ":" + lines.ending();
    return frame.edits(
        List.of(TextEdit.insert(first, opening), TextEdit.insert(last, lines.ending() + ":END:")),
        last + opening.length(),
        file -> hasDrawer(file, first, name, bodyBefore(first)));
  }

  /** Returns the place in {@link Shape#bodies} of the text that an offset is in. */
  private int bodyBefore(int offset) {
    return frame.entryOf(Math.max(offset, 0)) + 1;
  }

  /** Returns whether a drawer starts there, directly in a section, and all else is as before. */
  private boolean hasDrawer(Document file, int start, String name, int body) {
    boolean found =
        Trees.all(file, Drawer.class).stream().anyMatch(drawer -> drawer.span().start() == start);
    return found && Shape.of(file).equals(Shape.of(frame.document()).withDrawer(body, name));
  }

  /**
   * Returns whether Emacs indents a line there by nothing: it looks at the line itself, at the
   * element before it, else at the headline (oracle {@code edit-structure-drawer-region-after-*},
   * {@code edit-structure-drawer-region-indented-first}).
   */
  private boolean isAtMargin(int first) {
    if (isIndented(first)) {
      return false;
    }
    List<? extends Node> elements = List.of();
    for (Node node : Trees.path(frame.document(), first)) {
      if (node instanceof Section || node instanceof ZerothSection) {
        elements = ((Container) node).children();
      }
      boolean encloses =
          node instanceof Block
              || node instanceof Drawer
              || node instanceof PlainList
              || node instanceof PropertyDrawer;
      if (encloses && node.span().start() < first) {
        return false;
      }
    }
    Optional<? extends Node> above =
        elements.stream()
            .filter(node -> node instanceof Element && !(node instanceof BlankLines))
            .filter(node -> node.span().start() < first)
            .reduce((_, last) -> last);
    if (above.isPresent()) {
      return !isIndented(above.get().span().start());
    }
    int index = frame.entryOf(first);
    if (index < 0) {
      return true;
    }
    Entry entry = frame.entries().get(index);
    return !frame.editor().preferences().format().adaptIndentation()
        && entry.planning().filter(line -> isIndented(line.span().start())).isEmpty()
        && entry.propertyDrawer().filter(line -> isIndented(line.span().start())).isEmpty();
  }

  private boolean isIndented(int offset) {
    int start = lines.start(offset);
    return lines.blanksEnd(start) > start;
  }

  EditResult properties() {
    int index = frame.entryOf(frame.caret());
    FormatPreferences format = frame.editor().preferences().format();
    int place;
    String margin;
    if (index >= 0) {
      Entry entry = frame.entries().get(index);
      if (entry.propertyDrawer().isPresent()) {
        return new EditResult.NothingToDo();
      }
      place = Frame.propertiesStart(entry);
      margin = EditorParts.propertyMargin(frame.document(), index, format);
    } else {
      place = lines.start(Math.min(1, source.length()));
      while (place < source.length() && COMMENT.matcher(lines.text(place)).matches()) {
        place = lines.next(place);
      }
      Optional<PropertyDrawer> there =
          frame.document().zerothSection().flatMap(ZerothSection::propertyDrawer);
      if (there.isPresent()) {
        return there.get().span().start() == place
            ? new EditResult.NothingToDo()
            : frame.refused(Refusal.UNUSUAL_PROPERTY_DRAWER, there.get().span().start());
      }
      margin = "";
    }
    return insertProperties(index, place, margin);
  }

  private EditResult insertProperties(int index, int place, String margin) {
    String ending = lines.ending();
    String drawer = margin + ":PROPERTIES:" + ending + margin + ":END:";
    boolean closed = lines.isStart(place);
    String text = closed ? drawer + ending : ending + drawer;
    // The lines are written at the end of the line above, so a caret at the place goes after them;
    // at the start of the file there is no such line (oracle edit-structure-properties-file-start).
    boolean first = lines.start(Math.min(1, source.length())) == place && closed;
    int caret = frame.caret();
    boolean before = caret < place || caret == place && (first || !closed);
    Shape shape = Shape.of(frame.document());
    return frame.edits(
        List.of(TextEdit.insert(place, text)),
        before ? caret : caret + text.length(),
        file ->
            Shape.of(file).equals(shape)
                && (index < 0
                        ? file.zerothSection().flatMap(ZerothSection::propertyDrawer)
                        : file.allEntries().get(index).propertyDrawer())
                    .isPresent());
  }
}
