package orgami.app.editor.keys;

import java.util.Optional;
import orgami.app.editor.EditorControl;
import orgami.app.editor.Motion;
import orgami.app.editor.keys.KillRing.Clip;
import orgami.app.editor.text.Boundaries;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;

/**
 * The commands that the profiles without modes share: kill and yank, transpose, open a line. Each
 * is one step of the undo history, and does nothing in a read-only editor.
 */
final class Kills {
  private enum Last {
    OTHER,
    KILL,
    YANK
  }

  private final EditorControl editor;
  private final TextDocument document;
  private final KillRing ring;
  private Last previous = Last.OTHER;
  private Last last = Last.OTHER;

  /** Where the text of the last yank is, while it is the last command. */
  private TextPoint yankStart = TextPoint.START;

  private TextPoint yankEnd = TextPoint.START;

  Kills(EditorControl editor, KillRing ring) {
    this.editor = editor;
    this.document = editor.document();
    this.ring = ring;
  }

  /** To be called for each key, before its command: kills are joined only when they follow. */
  void nextCommand() {
    previous = last;
    last = Last.OTHER;
  }

  /** Nothing follows what was done so far. */
  void forget() {
    previous = Last.OTHER;
    last = Last.OTHER;
  }

  /** Kills from the caret to the end of the line, or the line break when it is there already. */
  void killLine() {
    TextPoint caret = editor.selection().caret();
    TextPoint end = document.endOf(caret.line());
    if (caret.equals(end) && caret.line() < document.lineCount() - 1) {
      end = new TextPoint(caret.line() + 1, 0);
    }
    kill(caret, end, false);
  }

  void killWord(boolean back) {
    TextPoint caret = editor.selection().caret();
    TextPoint to = editor.target(back ? Motion.WORD_BACK : Motion.WORD_FORWARD);
    kill(back ? to : caret, back ? caret : to, back);
  }

  /** Kills from the caret to a place; opens a fold instead when it would reach hidden lines. */
  private void kill(TextPoint start, TextPoint end, boolean back) {
    if (editor.isEditable()
        && !start.equals(end)
        && !Lines.reveal(editor, start.line(), end.line())) {
      killRange(start, end, back);
    }
  }

  /** Kills a range that the user chose, hidden lines included. */
  void killRange(TextPoint start, TextPoint end, boolean back) {
    if (!editor.isEditable() || start.equals(end)) {
      return;
    }
    String text = document.text(start, end);
    if (previous == Last.KILL) {
      ring.join(text.replace("\r\n", "\n"), back);
    } else {
      ring.add(new Clip(text, false));
    }
    editor.tellHidden(start, end, true);
    if (editor.replace(start, end, "")) {
      editor.moveTo(start);
    }
    last = Last.KILL;
  }

  void copy(TextPoint start, TextPoint end) {
    if (!start.equals(end)) {
      ring.add(new Clip(editor.textAsShown(start, end), false));
      editor.tellHidden(start, end, false);
    }
  }

  /**
   * Inserts the last text of the ring in place of the selection.
   *
   * @return where it begins, or empty if there is nothing to insert
   */
  Optional<TextPoint> yank() {
    Optional<Clip> clip = editor.isEditable() ? ring.current() : Optional.empty();
    if (clip.isEmpty()) {
      return Optional.empty();
    }
    Selection selection = editor.selection();
    yankStart = selection.start();
    editor.tellHidden(selection.start(), selection.end(), true);
    insertYanked(selection.end(), clip.get());
    return Optional.of(yankStart);
  }

  /** Puts the text before it in the ring in place of the one just yanked. */
  void yankOlder() {
    if (previous == Last.YANK && editor.isEditable()) {
      ring.older().ifPresent(clip -> insertYanked(yankEnd, clip));
    }
  }

  private void insertYanked(TextPoint end, Clip clip) {
    String text = Lines.own(document, clip.text(), yankStart.line());
    if (!editor.replace(yankStart, end, text)) {
      return;
    }
    yankEnd = yankStart.after(text);
    editor.moveTo(yankEnd);
    last = Last.YANK;
  }

  /** Exchanges the characters around the caret, or the last two of a line at its end. */
  void transposeCharacters() {
    TextPoint caret = editor.selection().caret();
    String line = document.line(caret.line());
    int middle =
        caret.column() == line.length()
            ? Boundaries.previousCluster(line, caret.column())
            : caret.column();
    if (editor.isEditable() && middle > 0) {
      int start = Boundaries.previousCluster(line, middle);
      int end = Boundaries.nextCluster(line, middle);
      exchange(caret.line(), start, middle, middle, end);
    }
  }

  /** Exchanges the word at the caret or before it with the next one of the line. */
  void transposeWords() {
    TextPoint caret = editor.selection().caret();
    String line = document.line(caret.line());
    int before = Boundaries.wordStart(line, caret.column());
    int firstEnd = Boundaries.wordEnd(line, Math.max(before, 0));
    int secondEnd = firstEnd < 0 ? -1 : Boundaries.wordEnd(line, firstEnd);
    if (editor.isEditable() && secondEnd >= 0) {
      int firstStart = Boundaries.wordStart(line, firstEnd);
      int secondStart = Boundaries.wordStart(line, secondEnd);
      exchange(caret.line(), firstStart, firstEnd, secondStart, secondEnd);
    }
  }

  private void exchange(int line, int start, int end, int otherStart, int otherEnd) {
    String text = document.line(line);
    String exchanged =
        text.substring(otherStart, otherEnd)
            + text.substring(end, otherStart)
            + text.substring(start, end);
    TextPoint after = new TextPoint(line, otherEnd);
    if (editor.replace(new TextPoint(line, start), after, exchanged)) {
      editor.moveTo(after);
    }
  }

  /** Breaks the line and leaves the caret before the break. */
  void openLine() {
    if (editor.isEditable()) {
      Selection selection = editor.selection();
      editor.tellHidden(selection.start(), selection.end(), true);
      String newLine = document.newLineAt(selection.start().line());
      if (editor.replace(selection.start(), selection.end(), newLine)) {
        editor.moveTo(selection.start());
      }
    }
  }
}
