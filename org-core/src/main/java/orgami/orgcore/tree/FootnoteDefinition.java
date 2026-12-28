package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/** A footnote definition. */
public record FootnoteDefinition(Span span, List<Node> children) implements Container, Element {
  public FootnoteDefinition {
    children = List.copyOf(children);
  }

  /** Returns the name as written. */
  public Optional<Span> name() {
    return token(TokenKind.NAME);
  }
}
