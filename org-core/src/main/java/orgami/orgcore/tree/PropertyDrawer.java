package orgami.orgcore.tree;

import java.util.List;
import orgami.orgcore.text.Span;

/** The property drawer of an entry or, in the zeroth section, of the file. */
public record PropertyDrawer(Span span, List<Node> children) implements Container, Element {
  public PropertyDrawer {
    children = List.copyOf(children);
  }

  /** Returns the properties in text order. */
  public List<NodeProperty> properties() {
    return children.stream()
        .filter(NodeProperty.class::isInstance)
        .map(NodeProperty.class::cast)
        .toList();
  }

  /** Returns the span of the lines between the opening and the closing line, possibly empty. */
  public Span contents() {
    return Enclosed.contents(children);
  }
}
