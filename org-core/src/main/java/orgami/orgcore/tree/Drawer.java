package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * A drawer that is not the property drawer of an entry or of the file. Verify V-06, settled by the
 * oracle: it runs to the next {@code :END:} of the section and contains no other drawer. A {@code
 * :PROPERTIES:} drawer is one of these when its place or a line of it is not what Org wants.
 */
public record Drawer(Span span, List<Node> children) implements Container, Element {
  public Drawer {
    children = List.copyOf(children);
  }

  /** Returns the name as written. */
  public Optional<Span> name() {
    return token(TokenKind.NAME);
  }

  /** Returns the elements between the opening and the closing line. */
  public List<Element> elements() {
    return Enclosed.elements(children);
  }

  /** Returns the span of the lines between the opening and the closing line, possibly empty. */
  public Span contents() {
    return Enclosed.contents(children);
  }
}
