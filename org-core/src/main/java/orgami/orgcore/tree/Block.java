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

  /** Returns what follows the name on the opening line, such as the language of a source block. */
  public Optional<Span> parameters() {
    return token(TokenKind.VALUE);
  }

  /** Returns the elements inside; a block whose contents are not Org text has none. */
  public List<Element> elements() {
    return Enclosed.elements(children);
  }

  /** Returns the span of the lines between the opening and the closing line, possibly empty. */
  public Span contents() {
    return Enclosed.contents(children);
  }
}
