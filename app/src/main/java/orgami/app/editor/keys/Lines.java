package orgami.app.editor.keys;

import orgami.app.editor.EditorControl;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;

/** The lines of a document as the commands count them: those that no fold hides. */
final class Lines {
  private Lines() {}

  /** The visible line after a line, or -1. */
  static int after(TextDocument document, int line) {
    int row = document.rowOfLine(line) + 1;
    return row < document.rowCount() ? document.lineOfRow(row) : -1;
  }

  /** The visible line before a line, or -1. */
  static int before(TextDocument document, int line) {
    int row = document.rowOfLine(line) - 1;
    return row >= 0 ? document.lineOfRow(row) : -1;
  }

  /** The visible line that a number of rows separates from a line, or the nearest one. */
  static int beside(TextDocument document, int line, int rows) {
    long row = (long) document.rowOfLine(line) + rows;
    return document.lineOfRow(Math.clamp(row, 0, document.rowCount() - 1));
  }

  /** The visible line that stands for a line: itself, or the header of its fold. */
  static int header(TextDocument document, int line) {
    return document.lineOfRow(document.rowOfLine(line));
  }

  /** The last line that is shown as a line: the last one that its fold hides, or itself. */
  static int endOfFold(TextDocument document, int line) {
    int after = after(document, line);
    return (after < 0 ? document.lineCount() : after) - 1;
  }

  /** The last line, without the empty one after a line break at the end of the text. */
  static int last(TextDocument document) {
    int last = document.lineCount() - 1;
    return last > 0 && document.line(last).isEmpty() ? last - 1 : last;
  }

  static boolean isBlank(TextDocument document, int line) {
    return document.line(line).isBlank();
  }

  /** The first character of a line that is not blank, or its end. */
  static int indentation(String line) {
    int at = 0;
    while (at < line.length() && Character.isWhitespace(line.charAt(at))) {
      at++;
    }
    return at;
  }

  /**
   * The start of the blank line that ends a paragraph, going forward or back over the visible lines
   * from anywhere in it or before it; the end or the start of the text if there is none.
   *
   * @param last the line where the text ends
   * @param blanks whether a line of blanks separates paragraphs as an empty one does
   */
  static TextPoint paragraph(
      TextDocument document, TextPoint from, boolean forward, int last, boolean blanks) {
    boolean text = false;
    int line = from.line();
    while (true) {
      boolean separates = blanks ? isBlank(document, line) : document.line(line).isEmpty();
      if (separates && text) {
        return new TextPoint(line, 0);
      }
      text |= !separates;
      int next = forward ? after(document, line) : before(document, line);
      if (next < 0 || next > last) {
        return forward ? document.endOf(line) : TextPoint.START;
      }
      line = next;
    }
  }

  /**
   * Opens the folds that hide a line of a range other than its first. A command that would change
   * hidden lines which nobody selected does only that, as Delete does in the editor.
   */
  static boolean reveal(EditorControl editor, int first, int last) {
    TextDocument document = editor.document();
    boolean found = false;
    for (int line = first + 1; line <= last; line++) {
      while (document.isHidden(line)) {
        editor.unfold(header(document, line));
        found = true;
      }
    }
    return found;
  }

  /** A text with {@code \n}, with the line breaks that go in a line of the document. */
  static String own(TextDocument document, String text, int line) {
    String newLine = document.newLineAt(line);
    return newLine.equals("\n") ? text : text.replace("\n", newLine);
  }
}
