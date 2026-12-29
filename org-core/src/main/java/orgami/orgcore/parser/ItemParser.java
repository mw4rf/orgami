package orgami.orgcore.parser;

import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.TokenKind;

/** Reads the first line of a list item (plan/ORG-FORMAT.md §10). */
final class ItemParser {
  private static final int TAB_WIDTH = 8;
  private static final String TERM_MARK = "::";

  private final Lines lines;
  private final SourceText source;

  ItemParser(Lines lines) {
    this.lines = lines;
    this.source = lines.source();
  }

  boolean isItem(int line) {
    return bulletEnd(line) >= 0;
  }

  /** Returns the column of the first character that is not blank. Tabs go to multiples of 8. */
  int indentation(int line) {
    int column = 0;
    int end = lines.indentEnd(line);
    for (int at = lines.start(line); at < end; at++) {
      column = source.charAt(at) == '\t' ? (column / TAB_WIDTH + 1) * TAB_WIDTH : column + 1;
    }
    return column;
  }

  /**
   * Returns the end of the bullet of a line, or -1 if the line is not an item. A bullet is {@code
   * -}, {@code +}, {@code *} when it is indented, or a number and {@code .} or {@code )}; a space,
   * a tab or the end of the line follows it. Org's option for letters as bullets is off by default.
   */
  private int bulletEnd(int line) {
    int start = lines.indentEnd(line);
    int contentEnd = lines.contentEnd(line);
    if (start == contentEnd) {
      return -1;
    }
    int end = start;
    switch (source.charAt(start)) {
      case '-', '+' -> end++;
      case '*' -> {
        if (start > lines.start(line)) {
          end++;
        }
      }
      default -> {
        int digitsEnd = digitsEnd(start, contentEnd);
        if (digitsEnd > start
            && digitsEnd < contentEnd
            && (source.charAt(digitsEnd) == '.' || source.charAt(digitsEnd) == ')')) {
          end = digitsEnd + 1;
        }
      }
    }
    return end > start && isBlankOrEnd(end, contentEnd) ? end : -1;
  }

  /**
   * Returns the parts that come before the text of the item: bullet, counter, checkbox and term,
   * with the space after them unless it ends the line.
   */
  LineTokens firstLine(int line) {
    int contentEnd = lines.contentEnd(line);
    int bulletEnd = bulletEnd(line);
    LineTokens tokens =
        new LineTokens(source, lines.start(line))
            .takeBlanks(contentEnd)
            .take(TokenKind.BULLET, bulletEnd);
    takeSpace(tokens, contentEnd);
    int counterEnd = counterEnd(tokens.at(), contentEnd);
    if (counterEnd > tokens.at()) {
      tokens.take(TokenKind.COUNTER, counterEnd);
      takeSpace(tokens, contentEnd);
    }
    if (isCheckbox(tokens.at(), contentEnd)) {
      tokens.take(TokenKind.CHECKBOX, tokens.at() + 3);
      takeSpace(tokens, contentEnd);
    }
    char last = source.charAt(bulletEnd - 1);
    int mark = last == '.' || last == ')' ? -1 : termMark(tokens.at(), contentEnd);
    if (mark >= 0) {
      tokens
          .take(TokenKind.TERM, Blanks.skipBack(source, tokens.at(), mark))
          .take(TokenKind.WHITESPACE, mark)
          .take(TokenKind.DELIMITER, mark + TERM_MARK.length());
      takeSpace(tokens, contentEnd);
    }
    return tokens;
  }

  private void takeSpace(LineTokens tokens, int contentEnd) {
    int end = Blanks.skip(source, tokens.at(), contentEnd);
    if (end < contentEnd) {
      tokens.take(TokenKind.WHITESPACE, end);
    }
  }

  /** The counter sets the number of the item: {@code [@5]} or {@code [@start:5]}, or a letter. */
  private int counterEnd(int start, int contentEnd) {
    String text = source.text();
    if (!text.startsWith("[@", start)) {
      return start;
    }
    int valueStart = start + (text.startsWith("start:", start + 2) ? 8 : 2);
    int valueEnd = digitsEnd(valueStart, contentEnd);
    if (valueEnd == valueStart && valueStart < contentEnd && isLetter(source.charAt(valueStart))) {
      valueEnd++;
    }
    boolean counter =
        valueEnd > valueStart && valueEnd < contentEnd && source.charAt(valueEnd) == ']';
    return counter ? valueEnd + 1 : start;
  }

  private boolean isCheckbox(int start, int contentEnd) {
    return start + 3 <= contentEnd
        && source.charAt(start) == '['
        && source.charAt(start + 2) == ']'
        && " X-".indexOf(source.charAt(start + 1)) >= 0
        && isBlankOrEnd(start + 3, contentEnd);
  }

  /** Returns the offset of the last {@code ::} of the line that follows a term, or -1. */
  private int termMark(int start, int contentEnd) {
    for (int at = contentEnd - TERM_MARK.length(); at > start; at--) {
      if (source.text().startsWith(TERM_MARK, at)
          && Blanks.isBlank(source.charAt(at - 1))
          && isBlankOrEnd(at + TERM_MARK.length(), contentEnd)) {
        return Blanks.skip(source, start, at) < at ? at : -1;
      }
    }
    return -1;
  }

  private boolean isBlankOrEnd(int at, int contentEnd) {
    return at == contentEnd || Blanks.isBlank(source.charAt(at));
  }

  private int digitsEnd(int start, int limit) {
    int at = start;
    while (at < limit && source.charAt(at) >= '0' && source.charAt(at) <= '9') {
      at++;
    }
    return at;
  }

  private static boolean isLetter(char c) {
    return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
  }
}
