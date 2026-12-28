package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * The line directly after a headline that schedules or closes its entry. Text that is in no pair is
 * kept as tokens.
 */
public record PlanningLine(Span span, List<Node> children) implements Container {
  public PlanningLine {
    children = List.copyOf(children);
  }

  /** Returns the pairs in text order. */
  public List<PlanningPair> pairs() {
    return children.stream()
        .filter(PlanningPair.class::isInstance)
        .map(PlanningPair.class::cast)
        .toList();
  }

  /**
   * Returns the pair with this keyword. If there are several the last one counts, as in Emacs, even
   * when it has no timestamp.
   */
  public Optional<PlanningPair> pair(PlanningKeyword keyword) {
    return pairs().stream().filter(pair -> pair.keyword() == keyword).reduce((a, b) -> b);
  }
}
