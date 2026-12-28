package orgami.orgcore.tree;

import java.util.List;
import orgami.orgcore.text.Span;

/** The body of an entry: what follows its headline, planning line and property drawer. */
public record Section(Span span, List<Element> elements) implements Container {
  public Section {
    elements = List.copyOf(elements);
  }

  @Override
  public List<Element> children() {
    return elements;
  }
}
