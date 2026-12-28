package orgami.orgcore.parser;

import orgami.orgcore.text.SourceText;

/** The lines of a text as the parser sees them: the first one starts after a byte order mark. */
final class Lines {
  private final SourceText source;
  private final int textStart;

  Lines(SourceText source, int textStart) {
    this.source = source;
    this.textStart = textStart;
  }

  SourceText source() {
    return source;
  }

  int count() {
    return source.lineCount();
  }

  int start(int line) {
    return line == 0 ? textStart : source.lineStart(line);
  }

  /** Returns the offset where the line starts, or the end of the text after the last line. */
  int offset(int line) {
    return line == count() ? source.length() : start(line);
  }

  int contentEnd(int line) {
    return source.lineContentEnd(line);
  }

  int end(int line) {
    return source.lineEnd(line);
  }

  /** Returns the offset of the first character of the line that is neither a space nor a tab. */
  int indentEnd(int line) {
    return Blanks.skip(source, start(line), contentEnd(line));
  }

  boolean isBlank(int line) {
    return indentEnd(line) == contentEnd(line);
  }
}
