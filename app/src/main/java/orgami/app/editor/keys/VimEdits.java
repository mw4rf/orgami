package orgami.app.editor.keys;

import java.util.Optional;
import orgami.app.editor.EditorControl;
import orgami.app.editor.keys.KillRing.Clip;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;

/**
 * The changes that the Vim profile makes, each from the cursor given and leaving the caret where
 * the command does. They answer false when they changed nothing. The caller makes one undo step of
 * them, and never calls them in a read-only editor, {@link #copy} excepted.
 */
final class VimEdits {
  private final EditorControl editor;
  private final TextDocument document;
  private final VimText text;
  private final KillRing register;

  VimEdits(EditorControl editor, VimText text, KillRing register) {
    this.editor = editor;
    this.document = editor.document();
    this.text = text;
    this.register = register;
  }

  /** Whole lines with those that their folds hide, and inside the text; others as they are. */
  private VimRange complete(VimRange range) {
    if (!range.lines()) {
      return range;
    }
    int first = Lines.header(document, range.start().line());
    int last = Lines.endOfFold(document, range.end().line());
    return VimRange.lines(first, Math.max(first, Math.min(last, Lines.last(document))));
  }

  /** Puts a range in the register. */
  void copy(VimRange wanted) {
    VimRange range = complete(wanted);
    if (range.lines()) {
      int last = range.end().line();
      boolean ends = last < document.lineCount() - 1;
      TextPoint end = ends ? new TextPoint(last + 1, 0) : document.endOf(last);
      register.add(new Clip(document.text(range.start(), end) + (ends ? "" : "\n"), true));
    } else if (!range.isEmpty()) {
      register.add(new Clip(document.text(range.start(), range.end()), false));
    }
    editor.tellHidden(range.start(), range.end(), false);
  }

  boolean delete(VimRange wanted) {
    VimRange range = complete(wanted);
    int first = range.start().line();
    if (range.isEmpty() || (range.lines() && first > Lines.last(document))) {
      return false;
    }
    copy(range);
    removeWithoutCopy(range);
    return true;
  }

  private void removeWithoutCopy(VimRange range) {
    editor.tellHidden(range.start(), range.end(), true);
    if (!range.lines()) {
      editor.replace(range.start(), range.end(), "");
      editor.moveTo(text.onCharacter(range.start()));
      return;
    }
    int first = range.start().line();
    int last = range.end().line();
    if (last < document.lineCount() - 1) {
      editor.replace(range.start(), new TextPoint(last + 1, 0), "");
    } else {
      TextPoint start = first == 0 ? TextPoint.START : document.endOf(first - 1);
      editor.replace(start, document.endOf(last), "");
    }
    int line = Math.min(first, Lines.last(document));
    editor.moveTo(text.firstText(Lines.header(document, line)));
  }

  /** Deletes what is to be typed again: of whole lines, one empty line stays. */
  void clear(VimRange wanted) {
    VimRange range = complete(wanted);
    copy(range);
    TextPoint end = range.lines() ? document.endOf(range.end().line()) : range.end();
    editor.tellHidden(range.start(), end, true);
    editor.replace(range.start(), end, "");
    editor.moveTo(range.start());
  }

  /** Begins an empty line below the cursor and what its fold hides, or above it. */
  void open(TextPoint cursor, boolean below) {
    int line = below ? Lines.endOfFold(document, cursor.line()) + 1 : cursor.line();
    // Before the next line, not after this one, which so keeps its own line break.
    TextPoint at = line < document.lineCount() ? new TextPoint(line, 0) : document.end();
    editor.replace(at, at, document.newLineAt(cursor.line()));
    editor.moveTo(new TextPoint(line, 0));
  }

  boolean replaceCharacters(TextPoint cursor, int count, String character) {
    TextPoint end = text.after(cursor, count);
    if (end.equals(cursor) || text.countBetween(cursor, end) < count) {
      return false;
    }
    boolean lineBreak = character.equals("\n");
    String replacement = lineBreak ? document.newLineAt(cursor.line()) : character.repeat(count);
    editor.replace(cursor, end, replacement);
    TextPoint after = cursor.after(replacement);
    editor.moveTo(lineBreak ? text.onCharacter(after) : text.before(after));
    return true;
  }

  /** Replaces every character of a range, but not the line breaks. */
  boolean replaceAll(VimRange wanted, String character) {
    VimRange range = complete(wanted);
    int first = range.start().line();
    int last = range.end().line();
    for (int line = first; line <= last; line++) {
      TextPoint start = !range.lines() && line == first ? range.start() : new TextPoint(line, 0);
      TextPoint end = !range.lines() && line == last ? range.end() : document.endOf(line);
      editor.replace(start, end, character.repeat(text.countBetween(start, end)));
    }
    editor.moveTo(text.onCharacter(range.start()));
    return true;
  }

  /** Joins a line and those after it, with one blank between the texts of two. */
  boolean join(TextPoint cursor, int lines) {
    int line = cursor.line();
    int last = Math.min(line + lines - 1, Lines.last(document));
    if (last <= line || Lines.reveal(editor, line, last)) {
      return false;
    }
    TextPoint at = cursor;
    for (int i = line; i < last; i++) {
      String before = document.line(line);
      String next = document.line(line + 1);
      int indentation = Lines.indentation(next);
      boolean blank =
          indentation < next.length()
              && next.charAt(indentation) != ')'
              && !before.isEmpty()
              && !Character.isWhitespace(before.charAt(before.length() - 1));
      at = document.endOf(line);
      editor.replace(at, new TextPoint(line + 1, indentation), blank ? " " : "");
    }
    editor.moveTo(text.onCharacter(at));
    return true;
  }

  /** Inserts the register after the cursor or before it; whole lines go below or above. */
  boolean put(TextPoint cursor, int count, boolean after) {
    Optional<Clip> clip = register.current();
    if (clip.isEmpty()) {
      return false;
    }
    String inserted = clip.get().text().repeat(count);
    if (clip.get().lines()) {
      putLines(after ? Lines.endOfFold(document, cursor.line()) + 1 : cursor.line(), inserted);
    } else {
      putCharacters(after ? text.after(cursor) : cursor, inserted);
    }
    return true;
  }

  private void putCharacters(TextPoint at, String inserted) {
    String own = Lines.own(document, inserted, at.line());
    editor.replace(at, at, own);
    editor.moveTo(inserted.contains("\n") ? text.onCharacter(at) : text.before(at.after(own)));
  }

  private void putLines(int line, String inserted) {
    // As the line above, below which they go; or as the first one.
    int beside = Math.max(0, line - 1);
    String own = Lines.own(document, inserted, beside);
    if (line < document.lineCount()) {
      editor.replace(new TextPoint(line, 0), new TextPoint(line, 0), own);
    } else {
      // After a last line without a line break: the new last line has none either.
      String newLine = document.newLineAt(beside);
      String moved = newLine + own.substring(0, own.length() - newLine.length());
      editor.replace(document.end(), document.end(), moved);
    }
    editor.moveTo(text.firstText(line));
  }

  /** Puts the register in place of a range, which goes in the register. */
  boolean exchange(VimRange wanted, int count) {
    VimRange range = complete(wanted);
    Optional<Clip> clip = register.current();
    if (clip.isEmpty()) {
      return false;
    }
    int line = range.start().line();
    String own = Lines.own(document, clip.get().text().repeat(count), line);
    String newLine = document.newLineAt(line);
    copy(range);
    editor.tellHidden(range.start(), range.end(), true);
    TextPoint start = range.start();
    if (range.lines()) {
      String lines = clip.get().lines() ? own.substring(0, own.length() - newLine.length()) : own;
      editor.replace(start, document.endOf(range.end().line()), lines);
      editor.moveTo(text.firstText(start.line()));
    } else if (clip.get().lines()) {
      editor.replace(start, range.end(), newLine + own);
      editor.moveTo(text.firstText(start.line() + 1));
    } else {
      editor.replace(start, range.end(), own);
      TextPoint end = start.after(own);
      editor.moveTo(own.contains("\n") || own.isEmpty() ? start : text.before(end));
    }
    return true;
  }
}
