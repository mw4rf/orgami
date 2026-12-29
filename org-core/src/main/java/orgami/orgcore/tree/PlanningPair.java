package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * A keyword of a planning line and its timestamp. A keyword without a timestamp makes a pair too,
 * because it counts as Org reads the line: see {@link PlanningLine#pair}.
 *
 * @param keyword what the word says, in any letter case: {@code deadline:} is a deadline
 * @param inCapitals whether the word is written as Org writes it. The commands of Org act on any
 *     other spelling too, but its agenda does not see it (V-07)
 */
public record PlanningPair(
    Span span, PlanningKeyword keyword, boolean inCapitals, List<Node> children)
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
