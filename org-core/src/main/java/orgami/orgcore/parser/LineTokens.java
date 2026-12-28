package orgami.orgcore.parser;

import java.util.ArrayList;
import java.util.List;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Token;
import orgami.orgcore.tree.TokenKind;

/** Collects the parts of a line from left to right, so that they tile it. */
final class LineTokens {
  private final SourceText source;
  private final List<Node> nodes = new ArrayList<>(8);
  private int at;

  LineTokens(SourceText source, int start) {
    this.source = source;
    this.at = start;
  }

  /** Returns the offset up to which the line is covered. */
  int at() {
    return at;
  }

  /** Adds a token up to an offset, unless it would be empty. */
  LineTokens take(TokenKind kind, int end) {
    if (end > at) {
      nodes.add(new Token(new Span(at, end), kind));
      at = end;
    }
    return this;
  }

  /** Adds the spaces and tabs that follow. */
  LineTokens takeBlanks(int limit) {
    return take(TokenKind.WHITESPACE, Blanks.skip(source, at, limit));
  }

  /** Adds a node that starts where the line is covered. */
  LineTokens add(Node node) {
    nodes.add(node);
    at = node.span().end();
    return this;
  }

  /** Adds the last parts: spaces and tabs up to {@code contentEnd}, then the terminator. */
  List<Node> finish(int contentEnd, int end) {
    take(TokenKind.TRAILING_WHITESPACE, contentEnd);
    take(TokenKind.LINE_END, end);
    return nodes;
  }

  /** Returns the parts found so far. */
  List<Node> nodes() {
    return nodes;
  }
}
