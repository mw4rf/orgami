package orgami.engine.editing.lists;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import orgami.engine.operations.Indentation;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.OrgCharacters;

/**
 * The text while a command changes it, as the buffer of Emacs: a newline is one character whatever
 * the line endings are, and the caret moves as a marker does. Each character knows where it comes
 * from, so that in the end only what has changed is replaced and each line keeps its ending. Used
 * by one thread.
 */
final class WorkingText {
  /** The origin of a character that was not in the text. */
  private static final int NEW = -1;

  private static final char BYTE_ORDER_MARK = '\uFEFF';

  /** A part of the text that is moved. */
  static final class Piece {
    private final String text;
    private final int[] origins;

    private Piece(String text, int[] origins) {
      this.text = text;
      this.origins = origins;
    }

    static Piece of(String text) {
      int[] origins = new int[text.length()];
      Arrays.fill(origins, NEW);
      return new Piece(text, origins);
    }

    int length() {
      return text.length();
    }

    Piece withoutBlanksBefore() {
      int start = 0;
      while (start < text.length() && OrgCharacters.isBlank(text.charAt(start))) {
        start++;
      }
      return new Piece(text.substring(start), Arrays.copyOfRange(origins, start, origins.length));
    }
  }

  private final String original;
  private final String newline;
  private final StringBuilder text = new StringBuilder();
  private int[] origins;
  private int caret;

  WorkingText(String original, int caret) {
    this.original = original;
    this.origins = new int[original.length() + 16];
    boolean everyReturn = true;
    boolean anyReturn = false;
    // Between the two characters of a line ending there is no place for a caret.
    int wanted = caret > 0 && original.startsWith("\r\n", caret - 1) ? caret - 1 : caret;
    for (int at = 0; at < original.length(); at++) {
      if (at == wanted) {
        this.caret = text.length();
      }
      if (original.startsWith("\r\n", at)) {
        at++;
        anyReturn = true;
      } else {
        everyReturn &= original.charAt(at) != '\n';
      }
      if (at > 0 || original.charAt(at) != BYTE_ORDER_MARK) {
        origins[text.length()] = at;
        text.append(original.charAt(at));
      }
    }
    if (wanted == original.length()) {
      this.caret = text.length();
    }
    this.newline = anyReturn && everyReturn ? "\r\n" : "\n";
  }

  String text() {
    return text.toString();
  }

  int length() {
    return text.length();
  }

  char charAt(int offset) {
    return text.charAt(offset);
  }

  String text(int start, int end) {
    return text.substring(start, end);
  }

  /** Returns where a place of the text was in the first text, before any change. */
  int originalOffset(int offset) {
    return offset < text.length() ? origins[offset] : original.length();
  }

  int caret() {
    return caret;
  }

  void moveCaret(int offset) {
    caret = Math.clamp(offset, 0, text.length());
  }

  int lineStart(int offset) {
    return offset == 0 ? 0 : text.lastIndexOf("\n", offset - 1) + 1;
  }

  /** Returns the end of the line of an offset, before its newline. */
  int lineEnd(int offset) {
    int end = text.indexOf("\n", offset);
    return end < 0 ? text.length() : end;
  }

  String line(int offset) {
    return text.substring(lineStart(offset), lineEnd(offset));
  }

  /** Returns the start of the line after that of an offset, or the end of the text. */
  int nextLine(int offset) {
    return Math.min(text.length(), lineEnd(offset) + 1);
  }

  /** Returns the offset after the last character before another one that is not blank. */
  int skipBlanksBackward(int offset) {
    int at = offset;
    while (at > 0 && " \r\t\n".indexOf(text.charAt(at - 1)) >= 0) {
      at--;
    }
    return at;
  }

  /** Returns the offset after the spaces and tabs that follow another one. */
  int blanksEnd(int offset) {
    int at = offset;
    while (at < text.length() && OrgCharacters.isBlank(text.charAt(at))) {
      at++;
    }
    return at;
  }

  int indentation(int lineStart) {
    return Indentation.column(text.substring(lineStart, blanksEnd(lineStart)));
  }

  Piece piece(int start, int end) {
    return new Piece(text.substring(start, end), Arrays.copyOfRange(origins, start, end));
  }

  void delete(int start, int end) {
    System.arraycopy(origins, end, origins, start, text.length() - end);
    text.delete(start, end);
    if (caret > start) {
      caret = Math.max(start, caret - (end - start));
    }
  }

  /** Inserts a text; a caret at that place stays before it. */
  void insert(int offset, String inserted) {
    insert(offset, Piece.of(inserted));
  }

  void insert(int offset, Piece piece) {
    int length = piece.length();
    if (text.length() + length > origins.length) {
      origins = Arrays.copyOf(origins, 2 * (text.length() + length));
    }
    System.arraycopy(origins, offset, origins, offset + length, text.length() - offset);
    System.arraycopy(piece.origins, 0, origins, offset, length);
    text.insert(offset, piece.text);
    if (caret > offset) {
      caret += length;
    }
  }

  /** Inserts a text; a caret at that place goes after it. */
  void insertBeforeCaret(int offset, String inserted) {
    boolean here = caret == offset;
    insert(offset, inserted);
    if (here) {
      caret += inserted.length();
    }
  }

  /** Gives a line another indentation, as {@code indent-line-to}. */
  void indent(int lineStart, int column) {
    int end = blanksEnd(lineStart);
    String old = text.substring(lineStart, end);
    String blanks = Indentation.to(old, column);
    int kept = 0;
    while (kept < Math.min(old.length(), blanks.length())
        && old.charAt(kept) == blanks.charAt(kept)) {
      kept++;
    }
    delete(lineStart + kept, end);
    insert(lineStart + kept, blanks.substring(kept));
  }

  /** Returns the caret as an offset of the text with the edits. */
  int finalCaret() {
    int offset = original.startsWith("" + BYTE_ORDER_MARK) ? 1 : 0;
    for (int at = 0; at < caret; at++) {
      offset += text.charAt(at) == '\n' ? written(at).length() : 1;
    }
    return offset;
  }

  /** Returns a character as the file has it: a newline that was in the text keeps its form. */
  private String written(int at) {
    char c = text.charAt(at);
    if (c != '\n') {
      return String.valueOf(c);
    }
    int origin = origins[at];
    if (origin == NEW) {
      return newline;
    }
    return origin > 0 && original.charAt(origin - 1) == '\r' ? "\r\n" : "\n";
  }

  /** Returns what makes the text of the first one, in the smallest pieces that its origin tells. */
  List<TextEdit> edits() {
    List<TextEdit> edits = new ArrayList<>();
    StringBuilder added = new StringBuilder();
    int from = original.startsWith("" + BYTE_ORDER_MARK) ? 1 : 0;
    for (int at = 0; at < text.length(); at++) {
      int origin = origins[at];
      String written = written(at);
      int start = origin - written.length() + 1;
      if (origin == NEW || start < from) {
        added.append(written);
        continue;
      }
      addEdit(edits, from, start, added);
      added.setLength(0);
      from = origin + 1;
    }
    addEdit(edits, from, original.length(), added);
    return edits;
  }

  private void addEdit(List<TextEdit> edits, int start, int end, CharSequence added) {
    if (start == end && added.isEmpty()) {
      return;
    }
    String replacement = added.toString();
    int limit = Math.min(end - start, replacement.length());
    int head = 0;
    while (head < limit && original.charAt(start + head) == replacement.charAt(head)) {
      head++;
    }
    head -= splits(original, start + head) || splits(replacement, head) ? 1 : 0;
    int tail = 0;
    while (tail < limit - head
        && original.charAt(end - 1 - tail) == replacement.charAt(replacement.length() - 1 - tail)) {
      tail++;
    }
    tail -=
        tail > 0
                && (splits(original, end - tail)
                    || splits(replacement, replacement.length() - tail))
            ? 1
            : 0;
    if (head + tail < Math.max(end - start, replacement.length())) {
      edits.add(
          new TextEdit(
              start + head, end - tail, replacement.substring(head, replacement.length() - tail)));
    }
  }

  /** Returns whether an offset is inside a character or a line ending. */
  private static boolean splits(String text, int at) {
    return at > 0
        && at < text.length()
        && (Character.isSurrogatePair(text.charAt(at - 1), text.charAt(at))
            || text.charAt(at - 1) == '\r' && text.charAt(at) == '\n');
  }
}
