package orgami.app.editor.keys;

import java.util.Optional;
import java.util.function.Supplier;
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

  /**
   * Replaces a range, and moves the cursor.
   *
   * @param cursor asked once the text is changed
   * @return false if the editor does not make the edit; the cursor stays then
   */
  private boolean replace(
      TextPoint start, TextPoint end, String replacement, Supplier<TextPoint> cursor) {
    boolean done = editor.replace(start, end, replacement);
    if (done) {
      editor.moveTo(cursor.get());
    }
    return done;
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
      register.add(new Clip(editor.textAsShown(range.start(), end) + (ends ? "" : "\n"), true));
    } else if (!range.isEmpty()) {
      register.add(new Clip(editor.textAsShown(range.start(), range.end()), false));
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
    return removeWithoutCopy(range);
  }

  private boolean removeWithoutCopy(VimRange range) {
    editor.tellHidden(range.start(), range.end(), true);
    if (!range.lines()) {
      return replace(range.start(), range.end(), "", () -> text.onCharacter(range.start()));
    }
    int first = range.start().line();
    int last = range.end().line();
    boolean below = last < document.lineCount() - 1;
    TextPoint start = below || first == 0 ? range.start() : document.endOf(first - 1);
    TextPoint end = below ? new TextPoint(last + 1, 0) : document.endOf(last);
    return replace(
        start,
        end,
        "",
        () -> text.firstText(Lines.header(document, Math.min(first, Lines.last(document)))));
  }

  /** Deletes what is to be typed again: of whole lines, one empty line stays. */
  boolean clear(VimRange wanted) {
    VimRange range = complete(wanted);
    copy(range);
    TextPoint end = range.lines() ? document.endOf(range.end().line()) : range.end();
    editor.tellHidden(range.start(), end, true);
    return replace(range.start(), end, "", range::start);
  }

  /** Begins an empty line below the cursor and what its fold hides, or above it. */
  boolean open(TextPoint cursor, boolean below) {
    int line = below ? Lines.endOfFold(document, cursor.line()) + 1 : cursor.line();
    // Before the next line, not after this one, which so keeps its own line break.
    TextPoint at = line < document.lineCount() ? new TextPoint(line, 0) : document.end();
    return replace(at, at, document.newLineAt(cursor.line()), () -> new TextPoint(line, 0));
  }

  boolean replaceCharacters(TextPoint cursor, int count, String character) {
    TextPoint end = text.after(cursor, count);
    if (end.equals(cursor) || text.countBetween(cursor, end) < count) {
      return false;
    }
    boolean lineBreak = character.equals("\n");
    String replacement = lineBreak ? document.newLineAt(cursor.line()) : character.repeat(count);
    TextPoint after = cursor.after(replacement);
    return replace(
        cursor, end, replacement, () -> lineBreak ? text.onCharacter(after) : text.before(after));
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
    boolean joined = false;
    for (int i = line; i < last; i++) {
      String before = document.line(line);
      String next = document.line(line + 1);
      int indentation = Lines.indentation(next);
      boolean blank =
          indentation < next.length()
              && next.charAt(indentation) != ')'
              && !before.isEmpty()
              && !Character.isWhitespace(before.charAt(before.length() - 1));
      TextPoint at = document.endOf(line);
      TextPoint end = new TextPoint(line + 1, indentation);
      if (!replace(at, end, blank ? " " : "", () -> text.onCharacter(at))) {
        break;
      }
      joined = true;
    }
    return joined;
  }

  /** Inserts the register after the cursor or before it; whole lines go below or above. */
  boolean put(TextPoint cursor, int count, boolean after) {
    Optional<Clip> clip = register.current();
    if (clip.isEmpty()) {
      return false;
    }
    String inserted = clip.get().text().repeat(count);
    return clip.get().lines()
        ? putLines(after ? Lines.endOfFold(document, cursor.line()) + 1 : cursor.line(), inserted)
        : putCharacters(after ? text.after(cursor) : cursor, inserted);
  }

  private boolean putCharacters(TextPoint at, String inserted) {
    String own = Lines.own(document, inserted, at.line());
    return replace(
        at,
        at,
        own,
        () -> inserted.contains("\n") ? text.onCharacter(at) : text.before(at.after(own)));
  }

  private boolean putLines(int line, String inserted) {
    // As the line above, below which they go; or as the first one.
    int beside = Math.max(0, line - 1);
    String own = Lines.own(document, inserted, beside);
    TextPoint at = new TextPoint(line, 0);
    if (line >= document.lineCount()) {
      // After a last line without a line break: the new last line has none either.
      String newLine = document.newLineAt(beside);
      own = newLine + own.substring(0, own.length() - newLine.length());
      at = document.end();
    }
    return replace(at, at, own, () -> text.firstText(line));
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
      TextPoint end = document.endOf(range.end().line());
      return replace(start, end, lines, () -> text.firstText(start.line()));
    }
    if (clip.get().lines()) {
      return replace(start, range.end(), newLine + own, () -> text.firstText(start.line() + 1));
    }
    return replace(
        start,
        range.end(),
        own,
        () -> own.contains("\n") || own.isEmpty() ? start : text.before(start.after(own)));
  }
}
