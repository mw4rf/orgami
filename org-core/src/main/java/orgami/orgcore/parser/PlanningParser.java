package orgami.orgcore.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.TimestampParser;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningLine;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.TimestampNode;
import orgami.orgcore.tree.Token;
import orgami.orgcore.tree.TokenKind;

/** Splits a planning line into its pairs (plan/ORG-FORMAT.md §3). */
final class PlanningParser {
  private static final PlanningKeyword[] KEYWORDS = PlanningKeyword.values();

  private final SourceText source;

  PlanningParser(SourceText source) {
    this.source = source;
  }

  /**
   * Returns whether a line that directly follows a headline is a planning line. As in Emacs, its
   * first word decides, whatever follows it.
   */
  boolean isPlanningLine(int start, int contentEnd) {
    return keywordAt(Blanks.skip(source, start, contentEnd), contentEnd).isPresent();
  }

  /** Every keyword with its colon makes a pair, with or without a timestamp; the rest is text. */
  PlanningLine parse(int start, int contentEnd, int end) {
    List<Node> children = new ArrayList<>(8);
    int covered = start;
    int at = start;
    while (at < contentEnd) {
      Optional<PlanningKeyword> keyword = keywordAt(at, contentEnd);
      if (keyword.isPresent()) {
        addText(children, covered, at);
        PlanningPair pair = pair(keyword.get(), at, contentEnd);
        children.add(pair);
        at = pair.span().end();
        covered = at;
      } else {
        at++;
      }
    }
    int textEnd = Blanks.skipBack(source, covered, contentEnd);
    addText(children, covered, textEnd);
    addToken(children, TokenKind.TRAILING_WHITESPACE, textEnd, contentEnd);
    addToken(children, TokenKind.LINE_END, contentEnd, end);
    return new PlanningLine(new Span(start, end), children);
  }

  private PlanningPair pair(PlanningKeyword keyword, int start, int contentEnd) {
    int colon = start + keyword.name().length();
    boolean inCapitals = source.text().startsWith(keyword.name(), start);
    List<Node> children = new ArrayList<>(4);
    addToken(children, TokenKind.PLANNING_KEYWORD, start, colon);
    addToken(children, TokenKind.DELIMITER, colon, colon + 1);
    int stampStart = Blanks.skip(source, colon + 1, contentEnd);
    var found = TimestampParser.parseAt(source.text(), stampStart, contentEnd);
    if (found.isEmpty()) {
      return new PlanningPair(new Span(start, colon + 1), keyword, inCapitals, children);
    }
    int end = found.get().end();
    addToken(children, TokenKind.WHITESPACE, colon + 1, stampStart);
    children.add(new TimestampNode(new Span(stampStart, end), found.get().timestamp()));
    return new PlanningPair(new Span(start, end), keyword, inCapitals, children);
  }

  /**
   * Returns the planning word with its colon that is at an offset, in any letter case.
   *
   * <p>V-07: {@code deadline:} is a deadline, as for {@code org-entry-get} and the commands. Org's
   * parser makes an item {@code CLOSED} of every word that is not in capitals, which nothing else
   * in Org follows ({@code oracle/README.md}, "Letter case").
   */
  private Optional<PlanningKeyword> keywordAt(int start, int contentEnd) {
    for (PlanningKeyword keyword : KEYWORDS) {
      String name = keyword.name();
      int colon = start + name.length();
      if (colon < contentEnd
          && source.charAt(colon) == ':'
          && OrgCharacters.startsWithIgnoringCase(source.text(), start, name)) {
        return Optional.of(keyword);
      }
    }
    return Optional.empty();
  }

  private void addText(List<Node> children, int start, int end) {
    boolean blank = Blanks.skip(source, start, end) == end;
    addToken(children, blank ? TokenKind.WHITESPACE : TokenKind.TEXT, start, end);
  }

  private static void addToken(List<Node> children, TokenKind kind, int start, int end) {
    if (start < end) {
      children.add(new Token(new Span(start, end), kind));
    }
  }
}
