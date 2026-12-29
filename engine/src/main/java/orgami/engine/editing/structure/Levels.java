package orgami.engine.editing.structure;

import java.util.ArrayList;
import java.util.List;
import orgami.engine.operations.Demote;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Promote;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/** Gives headlines another level, with the operations {@link Promote} and {@link Demote}. */
final class Levels {
  private final Frame frame;
  private final Lines lines;

  Levels(Frame frame) {
    this.frame = frame;
    this.lines = frame.lines();
  }

  /**
   * Changes headlines without what they contain. With a selection that starts on a headline, those
   * whose line starts in it (oracle {@code edit-structure-demote-region-mid-line}).
   */
  EditResult headlines(boolean up) {
    Selection selection = frame.selection();
    int first = frame.headlineAt(selection.start());
    if (first < 0) {
      return new EditResult.NothingToDo();
    }
    List<Integer> chosen = new ArrayList<>();
    if (selection.isEmpty()) {
      chosen.add(first);
    } else {
      for (int i = first; i < frame.entries().size(); i++) {
        int start = frame.entries().get(i).span().start();
        if (selection.start() <= start && start < selection.end()) {
          chosen.add(i);
        }
      }
    }
    return change(up ? new Promote(false) : new Demote(false), chosen, !selection.isEmpty());
  }

  EditResult subtree(boolean up) {
    int entry = frame.entryOf(frame.caret());
    return entry < 0
        ? new EditResult.NothingToDo()
        : change(up ? new Promote(true) : new Demote(true), List.of(entry), false);
  }

  private EditResult change(Operation operation, List<Integer> chosen, boolean keepsSelection) {
    List<TextEdit> edits = new ArrayList<>();
    for (int entry : chosen) {
      Outcome outcome = frame.run(operation, entry);
      if (!(outcome instanceof Outcome.Planned(EditPlan plan))) {
        return frame.without(outcome);
      }
      edits.addAll(frame.edits(plan));
    }
    if (edits.isEmpty()) {
      return new EditResult.NothingToDo();
    }
    edits.sort((a, b) -> Integer.compare(a.start(), b.start()));
    Document after = frame.after(edits);
    int caret = moved(frame.caret(), after);
    int anchor = moved(frame.selection().anchor(), after);
    // As org-fix-position-after-promote: a caret after the keyword goes past the space, which is
    // written if there is none (oracle edit-structure-demote-keyword-only).
    int entry = frame.headlineAt(frame.caret());
    if (entry >= 0 && isAfterKeyword(entry)) {
      if (frame.caret() == lines.contentEnd(frame.caret())) {
        edits.add(TextEdit.insert(frame.caret(), " "));
        anchor += anchor > caret ? 1 : 0;
        caret++;
      } else if (frame.document().source().charAt(frame.caret()) == ' ') {
        caret++;
      }
    }
    int count = frame.entries().size();
    return frame.edits(
        edits, keepsSelection ? anchor : caret, caret, file -> file.allEntries().size() == count);
  }

  private boolean isAfterKeyword(int entry) {
    return frame
        .entries()
        .get(entry)
        .headline()
        .keyword()
        .filter(word -> word.end() == frame.caret())
        .isPresent();
  }

  /** The lines stay the same ones, and only their starts and their tags are written again. */
  private int moved(int offset, Document after) {
    SourceText old = frame.document().source();
    SourceText now = after.source();
    int line = old.positionAt(offset).line();
    if (line >= now.lineCount()) {
      return now.length();
    }
    int nowStart = now.lineStart(line) + lines.start(offset) - old.lineStart(line);
    int index = frame.headlineAt(offset);
    Lines nowLines = new Lines(now);
    if (index >= 0) {
      Entry entry = frame.entries().get(index);
      HeadlineParts parts = HeadlineParts.of(entry, old, lines);
      if (entry.level() == after.allEntries().get(index).level()) {
        return nowStart + offset - parts.start();
      }
      if (offset <= parts.starsEnd()) {
        // Oracle edit-structure-promote-caret-stars, edit-structure-promote-caret-afterstars.
        return nowStart;
      }
      HeadlineParts nowParts = HeadlineParts.of(after.allEntries().get(index), now, nowLines);
      if (offset <= parts.afterKeyword() && offset <= parts.textEnd()) {
        return nowParts.starsEnd() + offset - parts.starsEnd();
      }
      return parts.moved(offset, nowParts, old.text(), now.text());
    }
    int text = lines.blanksEnd(lines.start(offset));
    int nowText = nowLines.blanksEnd(nowStart);
    return offset <= text
        ? nowStart + Math.min(offset - lines.start(offset), nowText - nowStart)
        : nowText + offset - text;
  }
}
