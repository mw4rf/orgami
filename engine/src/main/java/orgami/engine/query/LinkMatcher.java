package orgami.engine.query;

import java.time.LocalDate;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.SearchPreferences;

/**
 * Asks a query of a link: its texts are sought in the words of the link, and whatever else it says
 * is about the entry that has the link. Immutable; it may be used by several threads.
 */
public final class LinkMatcher implements BiPredicate<EntryInfo, List<String>> {
  private final BiPredicate<EntryInfo, List<String>> condition;

  /** Makes a query ready; see {@link QueryMatcher}. */
  public LinkMatcher(Query query, Preferences preferences, TagGroups groups, LocalDate today) {
    this.condition =
        compile(
            query,
            part -> new QueryMatcher(part, preferences, groups, today),
            preferences.search());
  }

  /**
   * Asks about a link of an entry.
   *
   * @param words where the link leads and what it says
   */
  @Override
  public boolean test(EntryInfo entry, List<String> words) {
    return condition.test(entry, words);
  }

  private interface Leaf {
    Predicate<EntryInfo> of(Query part);
  }

  private static BiPredicate<EntryInfo, List<String>> compile(
      Query query, Leaf leaf, SearchPreferences search) {
    return switch (query) {
      case Query.And(List<Query> parts) ->
          parts.stream()
              .map(part -> compile(part, leaf, search))
              .reduce((_, _) -> true, BiPredicate::and);
      case Query.Or(List<Query> parts) ->
          parts.stream()
              .map(part -> compile(part, leaf, search))
              .reduce((_, _) -> false, BiPredicate::or);
      case Query.Not(Query part) -> compile(part, leaf, search).negate();
      case Query.Text(String text) -> {
        TextSearch wanted = new TextSearch(text, search);
        yield (_, words) -> words.stream().anyMatch(wanted::isIn);
      }
      default -> {
        Predicate<EntryInfo> ofEntry = leaf.of(query);
        yield (entry, _) -> ofEntry.test(entry);
      }
    };
  }
}
