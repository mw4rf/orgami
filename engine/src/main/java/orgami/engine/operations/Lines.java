package orgami.engine.operations;

import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;

/** Offsets and blanks of the lines of a file. */
final class Lines {
  private Lines() {}

  /**
   * Returns the end of a line without its ending. A carriage return before the newline belongs to
   * the ending also in a file with mixed ones: no edit may reach it.
   */
  static int contentEnd(SourceText source, int offset) {
    int end = source.lineContentEnd(source.positionAt(offset).line());
    return end > 0 && end < source.length() && source.charAt(end - 1) == '\r' ? end - 1 : end;
  }

  /** Returns the end of the line of an offset, ending included. */
  static int end(SourceText source, int offset) {
    return source.lineEnd(source.positionAt(offset).line());
  }

  /** Returns whether the line that starts at an offset has nothing but spaces and tabs. */
  static boolean isBlank(SourceText source, int start) {
    int end = source.lineContentEnd(source.positionAt(start).line());
    for (int at = start; at < end; at++) {
      if (!OrgCharacters.isBlank(source.charAt(at))) {
        return false;
      }
    }
    return true;
  }

  /** Returns the column of the first character of a line that is not a blank. */
  static int indentation(SourceText source, int offset) {
    int start = source.lineStart(source.positionAt(offset).line());
    int at = start;
    while (at < source.length() && OrgCharacters.isBlank(source.charAt(at))) {
      at++;
    }
    return DisplayWidth.column(source.text().substring(start, at));
  }
}
