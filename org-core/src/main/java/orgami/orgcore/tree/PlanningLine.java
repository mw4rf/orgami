package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * The line directly after a headline that schedules or closes its entry. Text that is in no pair is
 * kept as tokens.
 *
 * <p>There are two ways to read the items, as in Org (V-07). Its commands, such as {@code
 * org-deadline}, find the words in any letter case: operations use {@link #pairs} and {@link
 * #pair}. Its agenda finds them in capitals only, on a line that starts with such a word: what
 * displays entries by date uses {@link #agendaPairs} and {@link #agendaPair}.
 */
public record PlanningLine(Span span, List<Node> children) implements Container {
  public PlanningLine {
    children = List.copyOf(children);
  }

  /** Returns every pair, in text order. */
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
    return last(pairs(), keyword);
  }

  /**
   * Returns the pairs that the agenda of Emacs sees, in text order: those in capitals, or none if
   * the first word of the line is not in capitals, as the agenda then sees no planning line.
   */
  public List<PlanningPair> agendaPairs() {
    List<PlanningPair> pairs = pairs();
    if (pairs.isEmpty() || !pairs.getFirst().inCapitals()) {
      return List.of();
    }
    return pairs.stream().filter(PlanningPair::inCapitals).toList();
  }

  /** Returns the last pair with this keyword among those that the agenda of Emacs sees. */
  public Optional<PlanningPair> agendaPair(PlanningKeyword keyword) {
    return last(agendaPairs(), keyword);
  }

  private static Optional<PlanningPair> last(List<PlanningPair> pairs, PlanningKeyword keyword) {
    return pairs.stream().filter(pair -> pair.keyword() == keyword).reduce((a, b) -> b);
  }
}
