package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * A line {@code :KEY: value} of a property drawer. A key that extends a value ends with {@code +}.
 */
public record NodeProperty(Span span, List<Node> children) implements Container {
  public NodeProperty {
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
