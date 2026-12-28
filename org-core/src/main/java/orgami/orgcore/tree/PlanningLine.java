package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/** The line directly after a headline that schedules or closes its entry. */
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

  /** Returns the pair with this keyword; the last one, as Emacs does, if there are several. */
  public Optional<PlanningPair> pair(PlanningKeyword keyword) {
    return pairs().stream().filter(pair -> pair.keyword() == keyword).reduce((a, b) -> b);
  }
}
