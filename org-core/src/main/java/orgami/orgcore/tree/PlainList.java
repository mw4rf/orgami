package orgami.orgcore.tree;

import java.util.List;
import orgami.orgcore.text.Span;

/** A list. Its nested lists are inside its items. */
public record PlainList(Span span, List<ListItem> items) implements Container, Element {
  public PlainList {
    items = List.copyOf(items);
  }

  @Override
  public List<ListItem> children() {
    return items;
  }
}
