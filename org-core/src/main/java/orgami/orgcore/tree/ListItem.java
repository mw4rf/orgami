package orgami.orgcore.tree;

import java.util.List;
import orgami.orgcore.text.Span;

/** An item: its bullet, its checkbox and what they introduce. */
public record ListItem(Span span, List<Node> children) implements Container {
  public ListItem {
    children = List.copyOf(children);
  }
}
