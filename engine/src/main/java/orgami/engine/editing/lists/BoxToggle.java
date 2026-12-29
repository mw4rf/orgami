package orgami.engine.editing.lists;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import orgami.engine.operations.ItemPlace;
import orgami.engine.operations.ListReading;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.ToggleCheckbox;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.TextPosition;
import orgami.orgcore.tree.Document;

/** The operation {@link ToggleCheckbox} as a command of the editor: it adds the caret. */
final class BoxToggle {
  private BoxToggle() {}

  static ListResult at(ListInput input, int offset, ToggleCheckbox.Change change) {
    Document document = ListCommands.parse(input, input.text());
    SourceText source = document.source();
    int line = source.positionAt(offset).line();
    if (line == source.lineCount()) {
      return new ListResult.NothingToDo();
    }
    OptionalInt entry = ListReading.entryAt(document, offset);
    String text = source.text().substring(source.lineStart(line), source.lineContentEnd(line));
    ItemPlace place;
    if (entry.isPresent()) {
      int start = document.allEntries().get(entry.getAsInt()).span().start();
      place = ItemPlace.inEntry(line - source.positionAt(start).line(), text);
    } else {
      place = ItemPlace.inFile(line, text);
    }
    Outcome outcome =
        new ToggleCheckbox(place, change, false).plan(Cookies.situation(input, document, entry));
    return switch (outcome) {
      case Outcome.Planned planned ->
          result(input, Cookies.withoutFinalNewline(planned.plan().edits(), input.text()));
      case Outcome.NoChange unused -> new ListResult.NothingToDo();
      case Outcome.Refused(Refusal reason, int unused) ->
          reason == Refusal.NOT_AN_ITEM
              ? new ListResult.NothingToDo()
              : ListCommands.refused(reason);
      case Outcome.NeedsInput unused -> throw new IllegalStateException("a box asks nothing");
    };
  }

  private static ListResult result(ListInput input, List<TextEdit> edits) {
    if (edits.isEmpty()) {
      return new ListResult.NothingToDo();
    }
    StringBuilder after = new StringBuilder(input.text());
    for (TextEdit edit : edits.reversed()) {
      after.replace(edit.start(), edit.end(), edit.replacement());
    }
    // No line comes or goes, so that of the caret keeps its number.
    SourceText old = SourceText.of(input.text());
    TextPosition caret = old.positionAt(input.caret());
    SourceText changed = SourceText.of(after.toString());
    if (caret.line() == old.lineCount()) {
      return new ListResult.Edits(joined(edits), changed.length());
    }
    int start = changed.lineStart(caret.line());
    int column =
        caretAfter(content(old, caret.line()), content(changed, caret.line()), caret.column());
    return new ListResult.Edits(joined(edits), start + column);
  }

  /** Makes one edit of those that touch each other. */
  private static List<TextEdit> joined(List<TextEdit> edits) {
    List<TextEdit> joined = new ArrayList<>();
    for (TextEdit edit : edits) {
      if (!joined.isEmpty() && joined.getLast().end() == edit.start()) {
        TextEdit last = joined.removeLast();
        joined.add(new TextEdit(last.start(), edit.end(), last.replacement() + edit.replacement()));
      } else {
        joined.add(edit);
      }
    }
    return joined;
  }

  private static String content(SourceText source, int line) {
    return source.text().substring(source.lineStart(line), source.lineContentEnd(line));
  }

  /** Changes the line as Emacs does, to see where the caret goes. */
  private static int caretAfter(String before, String after, int caret) {
    if (!ItemLine.isItem(before) || !ItemLine.isItem(after) || before.startsWith("*")) {
      return Cookies.caretAfter(before, after, caret);
    }
    ItemLine item = ItemLine.of(after);
    WorkingText line = new WorkingText(before, Math.min(caret, before.length()));
    int column = line.indentation(0);
    // An item whose box changes has one space after its bullet. The command is elsewhere when it
    // writes, so that no blanks after the caret are kept.
    ItemLine old = ItemLine.of(before);
    String bullet = old.box() == item.box() ? old.bullet() : ItemList.oneSpace(old.bullet());
    ItemList.rewrite(line, 0, column, old.bullet(), bullet, item.box(), false);
    return Cookies.caretAfter(line.text(), after, line.caret())
        + Math.max(0, caret - before.length());
  }
}
