package orgami.app.editor;

import java.util.List;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextLine;
import orgami.app.editor.text.TextPoint;
import orgami.app.model.ParagraphLines;

/**
 * The text that one row of the editor shows: a line of the document or, on a page, the lines that
 * make one paragraph. It is the only place where a character of a row and a place of the document
 * are made from each other.
 *
 * <p>A place of a row is the number of characters before it. The line break between two lines
 * counts for one character, the space that it is shown as, whatever it is in the file: so each
 * place of the lines is one of the row, and back.
 */
final class RowText {
  private final int first;
  private final List<TextLine> lines;

  /** Where each line starts in the row. */
  private final int[] starts;

  private RowText(int first, List<TextLine> lines) {
    this.first = first;
    this.lines = lines;
    starts = new int[lines.size()];
    for (int i = 1; i < starts.length; i++) {
      starts[i] = starts[i - 1] + lines.get(i - 1).content().length() + 1;
    }
  }

  /** The text of some lines of a document as they are now. */
  static RowText of(TextDocument document, int first, int count) {
    if (count == 1) {
      return new RowText(first, List.of(document.lineAt(first)));
    }
    TextLine[] lines = new TextLine[count];
    for (int i = 0; i < count; i++) {
      lines[i] = document.lineAt(first + i);
    }
    return new RowText(first, List.of(lines));
  }

  int firstLine() {
    return first;
  }

  int lastLine() {
    return first + lines.size() - 1;
  }

  boolean has(int line) {
    return line >= first && line <= lastLine();
  }

  /** Whether the lines are the same ones, which may have other numbers now. */
  boolean isSameText(RowText other) {
    return lines.equals(other.lines);
  }

  /** Whether some lines of a document, as they are now, are the same ones. */
  boolean isTextOf(TextDocument document, int from, int count) {
    if (count != lines.size()) {
      return false;
    }
    for (int i = 0; i < count; i++) {
      if (lines.get(i) != document.lineAt(from + i)) {
        return false;
      }
    }
    return true;
  }

  /** The characters of one of its lines. */
  String content(int line) {
    return lines.get(line - first).content();
  }

  /** The number of characters of the row. */
  int length() {
    return starts[starts.length - 1] + lines.getLast().content().length();
  }

  /** What is shown: as many characters as the row has. */
  String shown() {
    if (lines.size() == 1) {
      return DisplayText.of(lines.getFirst().content());
    }
    StringBuilder shown = new StringBuilder(length());
    for (int i = 0; i < lines.size(); i++) {
      if (i > 0) {
        shown.append(ParagraphLines.JOIN);
      }
      shown.append(DisplayText.of(lines.get(i).content()));
    }
    return shown.toString();
  }

  /** Where one of its lines starts. */
  int start(int line) {
    return starts[line - first];
  }

  /** The line that a place is in; the one before for the place of a line break. */
  int lineOf(int place) {
    int index = starts.length - 1;
    while (index > 0 && starts[index] > place) {
      index--;
    }
    return first + index;
  }

  /** The place of a point of one of its lines. */
  int place(TextPoint point) {
    return start(point.line()) + point.column();
  }

  TextPoint point(int place) {
    int line = lineOf(place);
    return new TextPoint(line, place - start(line));
  }

  /** Without the text, which never goes to a log. */
  @Override
  public String toString() {
    return "RowText[first=" + first + ", lines=" + lines.size() + "]";
  }
}
