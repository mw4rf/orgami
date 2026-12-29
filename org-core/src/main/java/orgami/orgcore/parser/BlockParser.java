package orgami.orgcore.parser;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.TokenKind;

/** Reads the lines that start with {@code #+}: those of blocks, and keyword lines. */
final class BlockParser {
  private static final String MARK = "#+";
  private static final String BEGIN = "#+begin_";
  private static final String END = "#+end_";
  private static final List<String> KEYS_WITH_BRACKETS = List.of("caption", "results");
  private static final int KEY_WITH_BRACKETS_LENGTH = 7;
  private static final String TABLE_FORMULA = "#+tblfm: ";

  private final Lines lines;
  private final SourceText source;

  BlockParser(Lines lines) {
    this.lines = lines;
    this.source = lines.source();
  }

  /**
   * Returns the name after {@code #+begin_} with its letter case folded, as names are compared
   * without it.
   */
  Optional<String> beginName(int line) {
    return name(line, BEGIN);
  }

  /** Returns the name after {@code #+end_} folded alike, if nothing follows it on the line. */
  Optional<String> endName(int line) {
    return name(line, END)
        .filter(_ -> {
          int contentEnd = lines.contentEnd(line);
          int nameEnd = wordEnd(lines.indentEnd(line) + END.length(), contentEnd);
          return Blanks.skip(source, nameEnd, contentEnd) == contentEnd;
        });
  }

  private Optional<String> name(int line, String mark) {
    int start = lines.indentEnd(line);
    if (!OrgCharacters.startsWithIgnoringCase(source.text(), start, mark)) {
      return Optional.empty();
    }
    int nameStart = start + mark.length();
    int nameEnd = wordEnd(nameStart, lines.contentEnd(line));
    return nameStart < nameEnd
        ? Optional.of(OrgCharacters.foldCase(source.text(new Span(nameStart, nameEnd))))
        : Optional.empty();
  }

  /** Returns the parts of a line that opens or closes a block. */
  List<Node> blockLine(int line, boolean opening) {
    int contentEnd = lines.contentEnd(line);
    LineTokens tokens = new LineTokens(source, lines.start(line)).takeBlanks(contentEnd);
    tokens
        .take(TokenKind.DELIMITER, tokens.at() + (opening ? BEGIN : END).length())
        .take(TokenKind.NAME, wordEnd(tokens.at(), contentEnd));
    return takeValue(tokens, contentEnd).finish(contentEnd, lines.end(line));
  }

  /**
   * Returns whether a line is {@code #+KEY: value}. The key ends at the first colon that is not its
   * first character, and holds no white space.
   */
  boolean isKeywordLine(int line) {
    return keyEnd(line) >= 0;
  }

  /**
   * Returns whether a keyword line ends the paragraph before it. A key with a value in brackets,
   * {@code #+key[value]: text}, does only when it is one of the two that Org knows to have some
   * (oracle {@code syntax/lines.org}).
   */
  boolean interruptsParagraph(int line) {
    int start = lines.indentEnd(line) + MARK.length();
    int contentEnd = lines.contentEnd(line);
    int close = contentEnd - 2;
    while (close > start && !source.text().startsWith("]:", close)) {
      close--;
    }
    int bracket = -1;
    for (int at = start; at < close && !OrgCharacters.isWhitespace(source.charAt(at)); at++) {
      if (at > start && source.charAt(at) == '[') {
        bracket = at;
      }
    }
    if (bracket < 0) {
      return true;
    }
    return bracket - start == KEY_WITH_BRACKETS_LENGTH
        && KEYS_WITH_BRACKETS.stream()
            .anyMatch(key -> OrgCharacters.startsWithIgnoringCase(source.text(), start, key));
  }

  /** Returns whether a line that follows a table holds its formulas. */
  boolean isTableFormula(int line) {
    int start = lines.indentEnd(line);
    return start + TABLE_FORMULA.length() <= lines.contentEnd(line)
        && OrgCharacters.startsWithIgnoringCase(source.text(), start, TABLE_FORMULA);
  }

  KeywordLine keywordLine(int line) {
    int contentEnd = lines.contentEnd(line);
    int keyEnd = keyEnd(line);
    LineTokens tokens = new LineTokens(source, lines.start(line)).takeBlanks(contentEnd);
    tokens
        .take(TokenKind.DELIMITER, tokens.at() + MARK.length())
        .take(TokenKind.KEY, keyEnd)
        .take(TokenKind.DELIMITER, keyEnd + 1);
    return new KeywordLine(
        new Span(lines.start(line), lines.end(line)),
        takeValue(tokens, contentEnd).finish(contentEnd, lines.end(line)));
  }

  private int keyEnd(int line) {
    int start = lines.indentEnd(line) + MARK.length();
    int contentEnd = lines.contentEnd(line);
    if (start >= contentEnd || !source.text().startsWith(MARK, start - MARK.length())) {
      return -1;
    }
    int at = start;
    while (at < contentEnd && !OrgCharacters.isWhitespace(source.charAt(at))) {
      if (at > start && source.charAt(at) == ':') {
        return at;
      }
      at++;
    }
    return -1;
  }

  private LineTokens takeValue(LineTokens tokens, int contentEnd) {
    int valueEnd = Blanks.skipBack(source, tokens.at(), contentEnd);
    return tokens.at() < valueEnd
        ? tokens.takeBlanks(contentEnd).take(TokenKind.VALUE, valueEnd)
        : tokens;
  }

  private int wordEnd(int start, int limit) {
    int at = start;
    while (at < limit && !OrgCharacters.isWhitespace(source.charAt(at))) {
      at++;
    }
    return at;
  }
}
