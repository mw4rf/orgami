package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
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

  /**
   * Returns the property drawer of the file. Only blank lines and one comment may precede it, so
   * there is at most one.
   */
  public Optional<PropertyDrawer> propertyDrawer() {
    return elements.stream()
        .filter(PropertyDrawer.class::isInstance)
        .map(PropertyDrawer.class::cast)
        .findFirst();
  }
}
