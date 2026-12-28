package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/** A line {@code #+KEY: value}. */
public record KeywordLine(Span span, List<Node> children) implements Container, Element {
  public KeywordLine {
    children = List.copyOf(children);
  }

  /** Returns the key as written, without colons. */
  public Optional<Span> key() {
    return token(TokenKind.KEY);
  }

  /** Returns the value without the space around it, if there is one. */
  public Optional<Span> value() {
    return token(TokenKind.VALUE);
  }
}
