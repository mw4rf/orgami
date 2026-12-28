package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * A drawer that is not the property drawer of an entry or of the file. Verify V-06, settled by the
 * oracle: it runs to the next {@code :END:} of the section and contains no other drawer.
 */
public record Drawer(Span span, List<Node> children) implements Container, Element {
  public Drawer {
    children = List.copyOf(children);
  }

  /** Returns the name as written. */
  public Optional<Span> name() {
    return token(TokenKind.NAME);
  }
}
