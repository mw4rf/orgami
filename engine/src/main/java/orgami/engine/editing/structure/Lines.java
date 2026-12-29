package orgami.engine.editing.structure;

import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/** The lines of a text, found from any offset in them, that of the end of the text included. */
final class Lines {
  private final String text;
  private final String ending;

  Lines(SourceText source) {
    this.text = source.text();
    this.ending = source.lineEndings().style() == LineEndings.Style.CRLF ? "\r\n" : "\n";
  }

  /** Returns what ends a new line. */
  String ending() {
    return ending;
  }

  /** Returns the start of a line, after a byte order mark. */
  int start(int offset) {
    int start = text.lastIndexOf('\n', offset - 1) + 1;
    return start == 0 && offset > 0 && text.startsWith("\uFEFF") ? 1 : start;
  }

  /** Returns the end of a line without its ending, to which a carriage return belongs. */
  int contentEnd(int offset) {
    int end = text.indexOf('\n', offset);
    if (end < 0) {
      return text.length();
    }
    return end > start(offset) && text.charAt(end - 1) == '\r' ? end - 1 : end;
  }

  /** Returns the start of the next line, or the end of the text. */
  int next(int offset) {
    int end = text.indexOf('\n', offset);
    return end < 0 ? text.length() : end + 1;
  }

  Span content(int offset) {
    return new Span(start(offset), contentEnd(offset));
  }

  String text(int offset) {
    return text.substring(start(offset), contentEnd(offset));
  }

  boolean isStart(int offset) {
    return start(offset) == offset;
  }

  boolean isBlank(int offset) {
    return blanksEnd(start(offset)) == contentEnd(offset);
  }

  /** Returns the offset after the spaces and tabs that start at another one. */
  int blanksEnd(int offset) {
    int at = offset;
    while (at < text.length() && OrgCharacters.isBlank(text.charAt(at))) {
      at++;
    }
    return at;
  }

  /** Returns the offset of the first character that is not white space, or the end of the text. */
  int skipSpace(int offset) {
    int at = offset;
    while (at < text.length() && isSpace(text.charAt(at))) {
      at++;
    }
    return at;
  }

  /** Returns the offset after the last character before another one that is not white space. */
  int skipSpaceBack(int offset) {
    int at = offset;
    while (at > 0 && isSpace(text.charAt(at - 1))) {
      at--;
    }
    return at;
  }

  private static boolean isSpace(char c) {
    return c == ' ' || c == '\t' || c == '\n' || c == '\r';
  }
}
