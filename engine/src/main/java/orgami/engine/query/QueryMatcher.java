package orgami.engine.query;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import orgami.engine.agenda.ComputedDate;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.PropertyValue;
import orgami.engine.operations.Dependencies;
import orgami.engine.preferences.DurationPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.settings.PriorityRange;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.Section;

/**
 * A query ready to be asked of entries on a given day. Immutable; it may be used by several
 * threads.
 *
 * <p>Conditions are what they say and nothing more: {@code not done} also holds for an entry that
 * is no task, and archived or commented entries are not left out. Keywords, tags and categories are
 * compared as written, letter case included, as Org does; {@link TagGroups} says what a tag that
 * stands for others finds. A date is that of the timestamp as written, without its repeats; a date
 * that an expression of the diary gives has all the days for which it stands.
 */
public final class QueryMatcher implements Predicate<EntryInfo> {
  private final Predicate<EntryInfo> condition;

  /**
   * Makes a query ready, with what the preferences say of properties, weeks and projects.
   *
   * @param groups what a tag that stands for others finds
   */
  public QueryMatcher(Query query, Preferences preferences, TagGroups groups, LocalDate today) {
    this(
        query,
        preferences.properties(),
        groups,
        today,
        preferences.agenda().weekStart(),
        preferences.durations(),
        new Projects(preferences),
        new Dependencies(preferences.todo()),
        ComputedDays.of(preferences, today),
        preferences.search());
  }

  /**
   * Makes a query ready where the preferences do not matter otherwise: a project is what Org calls
   * one without them, no entry waits for another, a tag stands for itself alone, and the dates in
   * expressions of the diary are in the order of Emacs.
   *
   * @param properties those that the preferences declare
   * @param weekStart the first day of {@code this-week}
   */
  public QueryMatcher(
      Query query, List<TypedProperty> properties, LocalDate today, DayOfWeek weekStart) {
    this(
        query,
        properties,
        TagGroups.NONE,
        today,
        weekStart,
        DurationPreferences.DEFAULTS,
        new Projects(Preferences.DEFAULTS),
        new Dependencies(Preferences.DEFAULTS.todo()),
        ComputedDays.of(Preferences.DEFAULTS, today),
        SearchPreferences.DEFAULTS);
  }

  private QueryMatcher(
      Query query,
      List<TypedProperty> properties,
      TagGroups groups,
      LocalDate today,
      DayOfWeek weekStart,
      DurationPreferences durations,
      Projects projects,
      Dependencies dependencies,
      ComputedDays computed,
      SearchPreferences search) {
    this.condition =
        new Compiler(
                properties,
                groups,
                today,
                weekStart,
                durations,
                projects,
                dependencies,
                computed,
                search)
            .compile(query);
  }

  @Override
  public boolean test(EntryInfo entry) {
    return condition.test(entry);
  }

  private record Compiler(
      List<TypedProperty> properties,
      TagGroups groups,
      LocalDate today,
      DayOfWeek weekStart,
      DurationPreferences durations,
      Projects projects,
      Dependencies dependencies,
      ComputedDays computed,
      SearchPreferences search) {
    private Predicate<EntryInfo> compile(Query query) {
      return switch (query) {
        case Query.And(List<Query> parts) -> {
          List<Predicate<EntryInfo>> all = parts.stream().map(this::compile).toList();
          yield entry -> {
            for (Predicate<EntryInfo> part : all) {
              if (!part.test(entry)) {
                return false;
              }
            }
            return true;
          };
        }
        case Query.Or(List<Query> parts) -> {
          List<Predicate<EntryInfo>> all = parts.stream().map(this::compile).toList();
          yield entry -> {
            for (Predicate<EntryInfo> part : all) {
              if (part.test(entry)) {
                return true;
              }
            }
            return false;
          };
        }
        case Query.Not(Query part) -> compile(part).negate();
        case Query.State(Query.State.Status status) -> state(status);
        case Query.Condition condition ->
            switch (condition) {
              case PROJECT -> project();
              case BLOCKED -> entry -> dependencies.ofTask(entry).isPresent();
              case STUCK -> project().and(projects.withoutNextAction());
            };
        case Query.Keyword(String word) ->
            entry -> entry.keyword().filter(word::equals).isPresent();
        case Query.Tag(String name) -> groups.has(name);
        case Query.Category(String name) -> entry -> entry.category().equals(name);
        case Query.Priority priority -> priority(priority);
        case Query.Level(Comparison comparison, int level) ->
            entry -> comparison.accepts(Integer.compare(entry.level(), level));
        case Query.Property(String key, Optional<Query.ValueTest> test) -> property(key, test);
        case Query.Dated(DateField field, DateTest test) -> dated(field, test);
        case Query.InFile(String path) -> {
          PathTest test = new PathTest(path);
          yield entry -> test.matches(entry.file().path());
        }
        case Query.Text(String text) -> {
          TextSearch wanted = new TextSearch(text, search);
          yield entry -> hasText(entry, wanted);
        }
      };
    }

    private Predicate<EntryInfo> project() {
      return projects.query().map(this::compile).orElse(entry -> false);
    }

    private static Predicate<EntryInfo> state(Query.State.Status status) {
      return switch (status) {
        case ANY -> entry -> entry.keyword().isPresent();
        case NONE -> entry -> entry.keyword().isEmpty();
        case ACTIVE -> entry -> entry.state().filter(EntryInfo.State.ACTIVE::equals).isPresent();
        case DONE -> entry -> entry.state().filter(EntryInfo.State.DONE::equals).isPresent();
      };
    }

    /** For Org a smaller number is a higher priority. */
    private static Predicate<EntryInfo> priority(Query.Priority test) {
      int expected = PriorityRange.read(test.priority());
      return entry -> {
        int found =
            entry.priority().orElseGet(() -> entry.file().settings().priorities().standard());
        return test.comparison().accepts(Integer.compare(expected, found));
      };
    }

    private Predicate<EntryInfo> property(String key, Optional<Query.ValueTest> test) {
      if (test.isEmpty()) {
        return entry -> entry.property(key).isPresent();
      }
      Type type = PropertyDefinition.declaredType(properties, key);
      Predicate<String> value = PropertyTester.of(type, test.get(), today, weekStart, durations);
      return entry -> entry.property(key).map(PropertyValue::text).filter(value).isPresent();
    }

    private Predicate<EntryInfo> dated(DateField field, DateTest test) {
      if (test instanceof DateTest.Presence presence) {
        boolean wanted = presence == DateTest.Presence.ANY;
        return entry ->
            (field.stamps(entry).isEmpty() && field.computed(entry).isEmpty()) != wanted;
      }
      Optional<Days> days = test.days(today, weekStart);
      if (days.isEmpty()) {
        return entry -> false;
      }
      return entry -> {
        for (OrgTimestamp stamp : field.stamps(entry)) {
          if (Days.of(stamp).filter(days.get()::overlaps).isPresent()) {
            return true;
          }
        }
        for (ComputedDate date : field.computed(entry)) {
          if (computed.isIn(date, days.get())) {
            return true;
          }
        }
        return false;
      };
    }

    private static boolean hasText(EntryInfo entry, TextSearch wanted) {
      return isIn(entry, entry.entry().headline().title(), wanted)
          || isIn(entry, entry.entry().section().map(Section::span), wanted);
    }

    private static boolean isIn(EntryInfo entry, Optional<Span> span, TextSearch wanted) {
      SourceText source = entry.file().document().source();
      return span.filter(part -> wanted.isIn(source.text(), part.start(), part.end())).isPresent();
    }
  }
}
