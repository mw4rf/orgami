package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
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

  /**
   * Returns the name of the property: the key without the {@code +} that ends it when {@link
   * #extendsValue}. Letter case does not matter when names are compared; the name is as written.
   */
  public Optional<Span> name(SourceText source) {
    return key().map(key -> extendsValue(source) ? new Span(key.start(), key.end() - 1) : key);
  }

  /** Returns whether the key ends with {@code +}: the value is added to the one before. */
  public boolean extendsValue(SourceText source) {
    return key().filter(key -> key.length() > 1 && source.charAt(key.end() - 1) == '+').isPresent();
  }

  /** Returns the value without the space around it, if there is one. */
  public Optional<Span> value() {
    return token(TokenKind.VALUE);
  }
}
