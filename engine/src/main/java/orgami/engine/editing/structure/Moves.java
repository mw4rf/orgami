package orgami.engine.editing.structure;

import java.util.ArrayList;
import java.util.List;
import orgami.engine.editing.structure.Obstacle.OfEditor;
import orgami.engine.operations.MoveSubtree;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Refusal;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.Table;
import orgami.orgcore.tree.Trees;

/** Moves entries, lines and elements past their neighbour. */
final class Moves {
  private final Frame frame;
  private final Lines lines;
  private final boolean up;

  Moves(Frame frame, boolean up) {
    this.frame = frame;
    this.lines = frame.lines();
    this.up = up;
  }

  EditResult result() {
    Selection selection = frame.selection();
    int first = frame.headlineAt(selection.start());
    if (first >= 0) {
      return subtrees(first, selection.isEmpty() ? selection.end() + 1 : selection.end());
    }
    if (hasOwnCommand(selection.start()) || hasOwnCommand(selection.end())) {
      return new EditResult.NothingToDo();
    }
    return selection.isEmpty() ? element() : selectedLines();
  }

  /** The blank lines after a list are not in it for the commands of lists. */
  private boolean hasOwnCommand(int offset) {
    return !lines.isBlank(offset)
        && Trees.path(frame.document(), lines.start(offset)).stream()
            .anyMatch(node -> node instanceof PlainList || node instanceof Table);
  }

  private EditResult element() {
    return new DraggedElement(frame, up)
        .result(() -> subtrees(frame.entryOf(frame.caret()), frame.caret() + 1));
  }

  /**
   * Moves the entries whose headline is before a place. The entry that they pass goes to their
   * other side, so that one operation does it.
   */
  private EditResult subtrees(int first, int before) {
    List<Entry> entries = frame.entries();
    int level = entries.get(first).level();
    int count = 0;
    int next = first;
    while (next < entries.size() && (count == 0 || entries.get(next).span().start() < before)) {
      if (entries.get(next).level() < level) {
        return frame.refused(Refusal.NO_SIBLING_TO_PASS, entries.get(first).span().start());
      }
      next = end(next);
      count++;
    }
    int passed = up ? previous(first) : next;
    if (passed < 0 || passed == entries.size() || entries.get(passed).level() != level) {
      return frame.refused(Refusal.NO_SIBLING_TO_PASS, entries.get(first).span().start());
    }
    Outcome outcome = frame.run(new MoveSubtree(up ? count : -count), passed);
    Span span = entries.get(passed).span();
    boolean unfinished = !frame.document().source().text(span).endsWith("\n");
    int length = span.length() + (unfinished ? lines.ending().length() : 0);
    int shift = up ? -length : length;
    Selection selection = frame.selection();
    List<TextEdit> edits =
        switch (outcome) {
          case Outcome.Planned(EditPlan plan) -> frame.edits(plan);
          // The two have the same text: only the caret goes with its entry.
          case Outcome.NoChange _ -> List.of();
          case Outcome.NeedsInput _, Outcome.Refused _ -> null;
        };
    return edits == null
        ? frame.without(outcome)
        : frame.edits(
            edits,
            selection.anchor() + shift,
            selection.caret() + shift,
            file -> file.allEntries().size() == entries.size());
  }

  /** Returns the place after the last entry that an entry contains. */
  private int end(int entry) {
    List<Entry> entries = frame.entries();
    int end = entry + 1;
    while (end < entries.size() && entries.get(end).level() > entries.get(entry).level()) {
      end++;
    }
    return end;
  }

  private int previous(int entry) {
    List<Entry> entries = frame.entries();
    int previous = entry - 1;
    while (previous >= 0 && entries.get(previous).level() > entries.get(entry).level()) {
      previous--;
    }
    return previous;
  }

  /** Moves whole lines past one line; afterwards they are selected from end to end. */
  private EditResult selectedLines() {
    Selection selection = frame.selection();
    int start = lines.start(selection.start());
    int last = selection.end();
    if (lines.isStart(last)) {
      last = lines.start(last - 1);
    }
    int end = lines.contentEnd(last);
    int other = up ? start - 1 : lines.next(end);
    if (up ? start <= lines.start(1) : other == frame.document().source().length()) {
      return frame.refused(OfEditor.NO_ELEMENT_TO_PASS, start);
    }
    Span passed = lines.content(other);
    Span chosen = new Span(start, end);
    for (int line = Math.min(start, passed.start());
        line <= Math.max(end, passed.end()) && line < frame.document().source().length();
        line = lines.next(line)) {
      if (frame.headlineAt(line) >= 0) {
        return frame.refused(OfEditor.HEADLINE_IN_LINES, line);
      }
    }
    int now = up ? passed.start() : start + passed.length() + passed.start() - end;
    int nowEnd = now + chosen.length();
    boolean caretFirst = selection.caret() < selection.anchor();
    Shape shape = Shape.of(frame.document());
    return frame.edits(
        swapped(chosen, passed),
        caretFirst ? nowEnd : now,
        caretFirst ? now : nowEnd,
        file -> Shape.of(file).equals(shape));
  }

  /** Returns the edits that put two texts in the place of each other. */
  static List<TextEdit> swapped(Frame frame, Span one, Span other) {
    var source = frame.document().source();
    List<TextEdit> edits = new ArrayList<>();
    if (!source.text(one).equals(source.text(other))) {
      edits.add(TextEdit.replace(one, source.text(other)));
      edits.add(TextEdit.replace(other, source.text(one)));
    }
    return edits;
  }

  private List<TextEdit> swapped(Span one, Span other) {
    return swapped(frame, one, other);
  }
}
