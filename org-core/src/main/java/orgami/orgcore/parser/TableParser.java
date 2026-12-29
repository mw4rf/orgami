package orgami.orgcore.parser;

import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.TableRow;
import orgami.orgcore.tree.TokenKind;

/** Reads the lines of a table that start with a bar. */
final class TableParser {
  private final Lines lines;
  private final SourceText source;

  TableParser(Lines lines) {
    this.lines = lines;
    this.source = lines.source();
  }

  boolean isRow(int line) {
    int start = lines.indentEnd(line);
    return start < lines.contentEnd(line) && source.charAt(start) == '|';
  }

  /** Splits a row at its bars. A rule, which starts with {@code |-}, is one delimiter. */
  TableRow row(int line) {
    int contentEnd = lines.contentEnd(line);
    int textEnd = Blanks.skipBack(source, lines.start(line), contentEnd);
    LineTokens tokens = new LineTokens(source, lines.start(line)).takeBlanks(contentEnd);
    if (source.text().startsWith("|-", tokens.at())) {
      tokens.take(TokenKind.DELIMITER, textEnd);
    }
    while (tokens.at() < textEnd) {
      tokens.take(TokenKind.DELIMITER, tokens.at() + 1).takeBlanks(textEnd);
      int cellEnd = tokens.at();
      while (cellEnd < textEnd && source.charAt(cellEnd) != '|') {
        cellEnd++;
      }
      tokens
          .take(TokenKind.TEXT, Blanks.skipBack(source, tokens.at(), cellEnd))
          .take(TokenKind.WHITESPACE, cellEnd);
    }
    int end = lines.end(line);
    return new TableRow(new Span(lines.start(line), end), tokens.finish(contentEnd, end));
  }
}
