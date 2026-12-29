package orgami.app.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Stream;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.Query;
import orgami.engine.query.QueryParser;

/**
 * What the sidebar adds to the query of a view: entries of one category, that have every one of
 * some tags, inherited ones included. Immutable.
 */
public record Filter(Optional<String> category, List<String> tags) {
  public static final Filter NONE = new Filter(Optional.empty(), List.of());

  public Filter {
    tags = List.copyOf(tags);
  }

  public boolean isEmpty() {
    return category.isEmpty() && tags.isEmpty();
  }

  /** Asks for a category in place of the present one, or for none if it is this one. */
  public Filter toggleCategory(String name) {
    return new Filter(
        category.filter(name::equals).isPresent() ? Optional.empty() : Optional.of(name), tags);
  }

  /** Asks for one tag more, or no longer for it. */
  public Filter toggleTag(String name) {
    SortedSet<String> changed = new TreeSet<>(tags);
    if (!changed.remove(name)) {
      changed.add(name);
    }
    return new Filter(category, List.copyOf(changed));
  }

  /** Returns the category and the tags, for a title. */
  public List<String> names() {
    return Stream.concat(category.stream(), tags.stream()).toList();
  }

  /** Returns a view with this filter in the query of each of its blocks. */
  public ViewPreferences in(ViewPreferences view, Preferences preferences) {
    if (isEmpty()) {
      return view;
    }
    return new ViewPreferences(
        view.name(),
        view.key(),
        view.blocks().stream().map(block -> in(block, preferences)).toList());
  }

  private ViewPreferences.Block in(ViewPreferences.Block block, Preferences preferences) {
    List<Query> parts = new ArrayList<>();
    if (!block.query().isEmpty() || block.agenda().isEmpty()) {
      if (!(QueryParser.parse(block.query(), preferences.properties())
          instanceof ParsedQuery.Valid(Query query))) {
        // The engine says what is wrong with it.
        return block;
      }
      parts.addAll(query instanceof Query.And(List<Query> all) ? all : List.of(query));
    }
    category.map(Query.Category::new).ifPresent(parts::add);
    tags.stream().map(Query.Tag::new).forEach(parts::add);
    Query whole = parts.size() == 1 ? parts.getFirst() : new Query.And(parts);
    return new ViewPreferences.Block(
        block.title(),
        whole.print(),
        block.agenda(),
        block.groupBy(),
        block.sort(),
        block.columns(),
        block.sum());
  }

  /** Describes the size only: names come from the files (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Filter[" + names().size() + "]";
  }
}
