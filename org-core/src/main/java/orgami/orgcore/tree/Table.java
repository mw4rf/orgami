package orgami.orgcore.tree;

import java.util.List;
import orgami.orgcore.text.Span;

/**
 * A table: its {@link TableRow}s, and after them the {@code #+TBLFM:} lines, which are kept and
 * never evaluated.
 */
public record Table(Span span, List<Node> children) implements Container, Element {
  public Table {
    children = List.copyOf(children);
  }

  /** Returns the rows, rules included. */
  public List<TableRow> rows() {
    return children.stream().filter(TableRow.class::isInstance).map(TableRow.class::cast).toList();
  }

  /** Returns the lines of formulas. */
  public List<KeywordLine> formulas() {
    return children.stream()
        .filter(KeywordLine.class::isInstance)
        .map(KeywordLine.class::cast)
        .toList();
  }
}
