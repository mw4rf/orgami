package orgami.orgcore.tree;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * A headline and everything up to the next headline of the same or a higher level.
 *
 * @param entries the child entries
 */
public record Entry(
    Span span,
    HeadlineLine headline,
    Optional<PlanningLine> planning,
    Optional<PropertyDrawer> propertyDrawer,
    Optional<Section> section,
    List<Entry> entries)
    implements Container {
  public Entry {
    entries = List.copyOf(entries);
  }

  @Override
  public List<Node> children() {
    List<Node> children = new ArrayList<>(entries.size() + 4);
    children.add(headline);
    planning.ifPresent(children::add);
    propertyDrawer.ifPresent(children::add);
    section.ifPresent(children::add);
    children.addAll(entries);
    return Collections.unmodifiableList(children);
  }

  public int level() {
    return headline.level();
  }

  /** Returns the span of the entry without its child entries. */
  public Span ownSpan() {
    return entries.isEmpty() ? span : new Span(span.start(), entries.getFirst().span().start());
  }

  /** Describes the place and the number of children only: the full form would be recursive. */
  @Override
  public String toString() {
    return "Entry[span=" + span + ", entries=" + entries.size() + "]";
  }
}
