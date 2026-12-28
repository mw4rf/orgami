package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/** A drawer that is not the property drawer of an entry or of the file. */
public record Drawer(Span span, List<Node> children) implements Container, Element {
  public Drawer {
    children = List.copyOf(children);
  }

  /** Returns the name as written. */
  public Optional<Span> name() {
    return token(TokenKind.NAME);
  }
}
