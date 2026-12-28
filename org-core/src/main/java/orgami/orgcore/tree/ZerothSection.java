package orgami.orgcore.tree;

import java.util.List;
import orgami.orgcore.text.Span;

/** The text before the first headline, except a byte order mark. */
public record ZerothSection(Span span, List<Element> elements) implements Container {
  public ZerothSection {
    elements = List.copyOf(elements);
  }

  @Override
  public List<Element> children() {
    return elements;
  }
}
