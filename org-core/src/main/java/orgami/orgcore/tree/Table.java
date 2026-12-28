package orgami.orgcore.tree;

import java.util.List;
import orgami.orgcore.text.Span;

/** A table. */
public record Table(Span span, List<TableRow> rows) implements Container, Element {
  public Table {
    rows = List.copyOf(rows);
  }

  @Override
  public List<TableRow> children() {
    return rows;
  }
}
