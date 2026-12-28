package orgami.orgcore.tree;

import java.util.List;
import orgami.orgcore.text.Span;

/** What is between the opening and the closing line of a drawer or a block. */
final class Enclosed {
  private Enclosed() {}

  /**
   * Returns the span from the end of the opening line to the start of the closing line. Between
   * them, a child that is a token is {@link TokenKind#TEXT}; on the closing line none is.
   */
  static Span contents(List<Node> children) {
    int start = -1;
    int end = -1;
    for (Node child : children) {
      if (start < 0) {
        if (child instanceof Token(Span span, TokenKind kind) && kind == TokenKind.LINE_END) {
          start = span.end();
          end = start;
        }
      } else if (child instanceof Token(Span _, TokenKind kind) && kind != TokenKind.TEXT) {
        break;
      } else {
        end = child.span().end();
      }
    }
    if (start < 0) {
      throw new IllegalStateException("no opening line");
    }
    return new Span(start, end);
  }

  /** Returns the children that are elements. */
  static List<Element> elements(List<Node> children) {
    return children.stream().filter(Element.class::isInstance).map(Element.class::cast).toList();
  }
}
