package orgami.orgcore.tree;

import java.util.List;
import orgami.orgcore.text.Span;

/** A line of a table: a row of cells or a rule. */
public record TableRow(Span span, List<Node> children) implements Container {
  public TableRow {
    children = List.copyOf(children);
  }
}
