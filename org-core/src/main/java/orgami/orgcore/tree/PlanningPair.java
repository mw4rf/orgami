package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * A keyword of a planning line and its timestamp. A keyword without a timestamp makes a pair too,
 * because it counts as Org reads the line: see {@link PlanningLine#pair}.
 */
public record PlanningPair(Span span, PlanningKeyword keyword, List<Node> children)
    implements Container {
  public PlanningPair {
    children = List.copyOf(children);
  }

  /** Returns the timestamp, or nothing if none follows the keyword. */
  public Optional<TimestampNode> timestamp() {
    return children.stream()
        .filter(TimestampNode.class::isInstance)
        .map(TimestampNode.class::cast)
        .findFirst();
  }
}
