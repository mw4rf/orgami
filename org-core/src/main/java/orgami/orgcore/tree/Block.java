package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/** A block, from its {@code #+begin_} line to its {@code #+end_} line. */
public record Block(Span span, List<Node> children) implements Container, Element {
  public Block {
    children = List.copyOf(children);
  }

  /** Returns the name as written. */
  public Optional<Span> name() {
    return token(TokenKind.NAME);
  }
}
