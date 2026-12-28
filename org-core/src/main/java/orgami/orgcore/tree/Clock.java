package orgami.orgcore.tree;

import java.util.List;
import orgami.orgcore.text.Span;

/** A clock line. */
public record Clock(Span span, List<Node> children) implements Container, Element {
  public Clock {
    children = List.copyOf(children);
  }
}
