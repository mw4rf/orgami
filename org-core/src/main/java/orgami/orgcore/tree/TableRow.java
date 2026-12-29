package orgami.orgcore.tree;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import orgami.orgcore.text.Span;

/**
 * A line of a table: a row of cells or a rule. Each bar of a row is a {@link TokenKind#DELIMITER},
 * and so is the whole of a rule.
 */
public record TableRow(Span span, List<Node> children) implements Container {
  public TableRow {
    children = List.copyOf(children);
  }

  /** Returns whether the line is a rule, which starts with {@code |-}. */
  public boolean isRule() {
    return children.stream()
        .anyMatch(child ->
            child instanceof Token(Span span, TokenKind kind)
                && kind == TokenKind.DELIMITER
                && span.length() > 1);
  }

  /**
   * Returns the text of each cell without the space around it, empty for an empty cell. A rule has
   * none. The bar at the end of a row may be missing.
   */
  public List<Span> cells() {
    List<Span> cells = new ArrayList<>();
    if (isRule()) {
      return cells;
    }
    int bar = -1;
    Span text = null;
    for (Node child : children) {
      if (child instanceof Token(Span span, TokenKind kind)) {
        if (kind == TokenKind.DELIMITER) {
          if (bar >= 0) {
            cells.add(text == null ? new Span(bar, bar) : text);
          }
          bar = span.end();
          text = null;
        } else if (kind == TokenKind.TEXT) {
          text = span;
        }
      }
    }
    if (text != null) {
      cells.add(text);
    }
    return Collections.unmodifiableList(cells);
  }
}
