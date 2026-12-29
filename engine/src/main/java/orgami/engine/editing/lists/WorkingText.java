package orgami.engine.editing.lists;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import orgami.engine.operations.Indentation;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.OrgCharacters;

/**
 * The text while a command changes it, as the buffer of Emacs: a newline is one character whatever
 * the line endings are, and the caret moves as a marker does. Each character knows where it comes
 * from, so that in the end only what has changed is replaced and each line keeps its ending. Used
 * by one thread.
 *
 * <p>The characters are in one array with a gap where the last change was, so that a change costs
 * the distance from the one before it: those of a whole list, made from one end to the other, cost
 * the length of the list once.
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

  /** The characters before the gap, the gap, and those after it up to the end of the array. */
  private char[] characters;

  /** Where each character comes from, at the same place as the character. */
  private int[] origins;

  private int gapStart;
  private int gapEnd;
  private int caret;

  WorkingText(String original, int caret) {
    this.original = original;
    this.characters = new char[original.length() + 64];
    this.origins = new int[characters.length];
    this.gapEnd = characters.length;
    boolean everyReturn = true;
    boolean anyReturn = false;
    // Between the two characters of a line ending there is no place for a caret.
    int wanted = caret > 0 && original.startsWith("\r\n", caret - 1) ? caret - 1 : caret;
    for (int at = 0; at < original.length(); at++) {
      if (at == wanted) {
        this.caret = gapStart;
      }
      char c = original.charAt(at);
      if (c == '\r' && original.startsWith("\n", at + 1)) {
        at++;
        c = '\n';
        anyReturn = true;
      } else {
        everyReturn &= c != '\n';
      }
      if (at > 0 || c != BYTE_ORDER_MARK) {
        characters[gapStart] = c;
        origins[gapStart] = at;
        gapStart++;
      }
    }
    if (wanted == original.length()) {
      this.caret = gapStart;
    }
    this.newline = anyReturn && everyReturn ? "\r\n" : "\n";
  }

  String text() {
    return text(0, length());
  }

  int length() {
    return characters.length - (gapEnd - gapStart);
  }

  char charAt(int offset) {
    return characters[place(Objects.checkIndex(offset, length()))];
  }

  String text(int start, int end) {
    Objects.checkFromToIndex(start, end, length());
    if (end <= gapStart || start >= gapStart) {
      return new String(characters, place(start), end - start);
    }
    return new StringBuilder(end - start)
        .append(characters, start, gapStart - start)
        .append(characters, gapEnd, end - gapStart)
        .toString();
  }

  /** Returns the index of a character in the arrays. */
  private int place(int offset) {
    return offset < gapStart ? offset : offset + gapEnd - gapStart;
  }

  /** Returns where a place of the text was in the first text, before any change. */
  int originalOffset(int offset) {
    return offset < length() ? origins[place(offset)] : original.length();
  }

  int caret() {
    return caret;
  }

  void moveCaret(int offset) {
    caret = Math.clamp(offset, 0, length());
  }

  int lineStart(int offset) {
    int at = offset;
    while (at > 0 && characters[place(at - 1)] != '\n') {
      at--;
    }
    return at;
  }

  /** Returns the end of the line of an offset, before its newline. */
  int lineEnd(int offset) {
    int length = length();
    int at = offset;
    while (at < length && characters[place(at)] != '\n') {
      at++;
    }
    return at;
  }

  String line(int offset) {
    return text(lineStart(offset), lineEnd(offset));
  }

  /** Returns the start of the line after that of an offset, or the end of the text. */
  int nextLine(int offset) {
    return Math.min(length(), lineEnd(offset) + 1);
  }

  /** Returns the offset after the last character before another one that is not blank. */
  int skipBlanksBackward(int offset) {
    int at = offset;
    while (at > 0 && " \r\t\n".indexOf(charAt(at - 1)) >= 0) {
      at--;
    }
    return at;
  }

  /** Returns the offset after the spaces and tabs that follow another one. */
  int blanksEnd(int offset) {
    int at = offset;
    while (at < length() && OrgCharacters.isBlank(charAt(at))) {
      at++;
    }
    return at;
  }

  int indentation(int lineStart) {
    int end = blanksEnd(lineStart);
    for (int at = lineStart; at < end; at++) {
      if (charAt(at) == '\t') {
        return Indentation.column(text(lineStart, end));
      }
    }
    return end - lineStart;
  }

  /** Counts the headlines as the parser sees them: stars and a space at the start of a line. */
  int headlines() {
    int count = 0;
    int length = length();
    for (int at = length > 0 && charAt(0) == BYTE_ORDER_MARK ? 1 : 0;
        at < length;
        at = lineEnd(at) + 1) {
      if (charAt(at) == '*') {
        int end = at;
        while (end < length && charAt(end) == '*') {
          end++;
        }
        count += end < length && charAt(end) == ' ' ? 1 : 0;
      }
    }
    return count;
  }

  Piece piece(int start, int end) {
    int[] from = new int[end - start];
    for (int i = 0; i < from.length; i++) {
      from[i] = origins[place(start + i)];
    }
    return new Piece(text(start, end), from);
  }

  void delete(int start, int end) {
    Objects.checkFromToIndex(start, end, length());
    if (start > gapStart) {
      moveGap(start);
    } else if (end < gapStart) {
      moveGap(end);
    }
    gapEnd += end - gapStart;
    gapStart = start;
    if (caret > start) {
      caret = Math.max(start, caret - (end - start));
    }
  }

  private void moveGap(int offset) {
    int moved = Math.abs(offset - gapStart);
    int from = offset < gapStart ? offset : gapEnd;
    int to = offset < gapStart ? gapEnd - moved : gapStart;
    System.arraycopy(characters, from, characters, to, moved);
    System.arraycopy(origins, from, origins, to, moved);
    gapEnd += offset - gapStart;
    gapStart = offset;
  }

  /** Makes the gap longer than a text, and much longer, so that this happens seldom. */
  private void widenGap(int least) {
    int after = characters.length - gapEnd;
    int size = 2 * (length() + least);
    characters = Arrays.copyOf(characters, size);
    origins = Arrays.copyOf(origins, size);
    System.arraycopy(characters, gapEnd, characters, size - after, after);
    System.arraycopy(origins, gapEnd, origins, size - after, after);
    gapEnd = size - after;
  }

  /** Inserts a text; a caret at that place stays before it. */
  void insert(int offset, String inserted) {
    insert(offset, Piece.of(inserted));
  }

  void insert(int offset, Piece piece) {
    Objects.checkIndex(offset, length() + 1);
    int length = piece.length();
    if (length > gapEnd - gapStart) {
      widenGap(length);
    }
    if (offset != gapStart) {
      moveGap(offset);
    }
    piece.text.getChars(0, length, characters, gapStart);
    System.arraycopy(piece.origins, 0, origins, gapStart, length);
    gapStart += length;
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
    String old = text(lineStart, end);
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
      offset += characters[place(at)] == '\n' ? newline(origins[place(at)]).length() : 1;
    }
    return offset;
  }

  /** Returns a newline as the file has it: one that was in the text keeps its form. */
  private String newline(int origin) {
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
    int length = length();
    for (int at = 0; at < length; at++) {
      char c = characters[place(at)];
      int origin = origins[place(at)];
      String ending = c == '\n' ? newline(origin) : "";
      int start = ending.length() == 2 ? origin - 1 : origin;
      if (origin == NEW || start < from) {
        if (c == '\n') {
          added.append(ending);
        } else {
          added.append(c);
        }
        continue;
      }
      if (start > from || !added.isEmpty()) {
        addEdit(edits, from, start, added);
        added.setLength(0);
      }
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
