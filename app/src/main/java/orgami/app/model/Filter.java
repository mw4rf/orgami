package orgami.app.model;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.Query;
import orgami.engine.query.QueryMatcher;
import orgami.engine.query.QueryParser;
import orgami.engine.query.TagGroups;

/**
 * What the sidebar adds to the query of a view: entries of one category, that have some tags and
 * not others, inherited ones included. Immutable.
 */
public record Filter(Optional<String> category, TagFilter tags) {
  public static final Filter NONE = new Filter(Optional.empty(), TagFilter.NONE);

  public boolean isEmpty() {
    return category.isEmpty() && tags.isEmpty();
  }

  /** Asks for a category in place of the present one, or for none if it is this one. */
  public Filter toggleCategory(String name) {
    return new Filter(
        category.filter(name::equals).isPresent() ? Optional.empty() : Optional.of(name), tags);
  }

  /** Returns no filter, with the same choice between all of the tags and any. */
  public Filter cleared() {
    return NONE.with(tags.cleared());
  }

  public Filter with(TagFilter value) {
    return new Filter(category, value);
  }

  /** Returns the category and what is said of the tags, for a title. */
  public List<String> names(Messages messages) {
    return Stream.concat(category.stream(), Stream.of(tags.words(messages)))
        .filter(name -> !name.isEmpty())
        .toList();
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
    parts.addAll(added());
    return block.withQuery(all(parts).print());
  }

  /**
   * Returns whether an entry is among those that are asked for, as the query of a view would find
   * it. Not on the JavaFX Application Thread.
   *
   * @param files those whose tags say which groups there are
   */
  public Predicate<EntryInfo> among(
      Collection<FileOutline> files, Preferences preferences, LocalDate today) {
    if (isEmpty()) {
      return _ -> true;
    }
    return new QueryMatcher(all(added()), preferences, TagGroups.of(files, preferences), today);
  }

  private static Query all(List<Query> parts) {
    return parts.size() == 1 ? parts.getFirst() : new Query.And(parts);
  }

  private List<Query> added() {
    return Stream.concat(category.map(Query.Category::new).stream(), tags.parts().stream())
        .toList();
  }

  /** Describes the size only: names come from the files (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Filter[category=" + category.isPresent() + ", " + tags + "]";
  }
}
