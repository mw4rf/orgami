package orgami.engine.query;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.stream.Stream;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.DurationPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.ZerothSection;

/**
 * Asks a query of a file by itself, as a note is one: its title and its name, the text before its
 * first headline, its tags, its category, its properties and its path. A state, a date, a priority,
 * a level and what a project is are said of entries only. Such a condition is neither true nor
 * false of a file, and a file is found if the rest is enough to say so: {@code oak or todo:any}
 * finds a file about oaks, {@code oak todo:any} finds none, and neither does {@code not done}.
 * Immutable; it may be used by several threads.
 */
public final class FileMatcher implements Predicate<FileOutline> {
  /** What can be said of a file; the smaller of two for {@code and}, the larger for {@code or}. */
  private enum Answer {
    NO,
    NOT_SAID,
    YES;

    static Answer of(boolean value) {
      return value ? YES : NO;
    }

    Answer and(Answer other) {
      return compareTo(other) <= 0 ? this : other;
    }

    Answer or(Answer other) {
      return compareTo(other) >= 0 ? this : other;
    }

    Answer not() {
      return values()[YES.ordinal() - ordinal()];
    }
  }

  /** The words in which a text is sought, or nothing for those of the file. */
  private interface Condition extends BiFunction<FileOutline, Optional<List<String>>, Answer> {}

  private final List<TypedProperty> properties;
  private final TagGroups groups;
  private final LocalDate today;
  private final DayOfWeek weekStart;
  private final DurationPreferences durations;
  private final SearchPreferences search;
  private final Condition condition;

  /** Makes a query ready; see {@link QueryMatcher}. */
  public FileMatcher(Query query, Preferences preferences, TagGroups groups, LocalDate today) {
    this.properties = preferences.properties();
    this.groups = groups;
    this.today = today;
    this.weekStart = preferences.agenda().weekStart();
    this.durations = preferences.durations();
    this.search = preferences.search();
    this.condition = compile(query);
  }

  @Override
  public boolean test(FileOutline file) {
    return condition.apply(file, Optional.empty()) == Answer.YES;
  }

  /**
   * Asks about a link of a file that is in none of its entries: a text is sought in the words of
   * the link.
   *
   * @param words where the link leads and what it says
   */
  public boolean test(FileOutline file, List<String> words) {
    return condition.apply(file, Optional.of(words)) == Answer.YES;
  }

  private Condition compile(Query query) {
    return switch (query) {
      case Query.And(List<Query> parts) -> {
        List<Condition> all = parts.stream().map(this::compile).toList();
        yield (file, words) ->
            all.stream().map(part -> part.apply(file, words)).reduce(Answer.YES, Answer::and);
      }
      case Query.Or(List<Query> parts) -> {
        List<Condition> all = parts.stream().map(this::compile).toList();
        yield (file, words) ->
            all.stream().map(part -> part.apply(file, words)).reduce(Answer.NO, Answer::or);
      }
      case Query.Not(Query part) -> {
        Condition inner = compile(part);
        yield (file, words) -> inner.apply(file, words).not();
      }
      case Query.Tag(String name) -> {
        Predicate<String> tag = groups.finds(name);
        yield (file, _) ->
            Answer.of(file.file().settings().tags().fileTags().stream().anyMatch(tag));
      }
      case Query.Category(String name) ->
          (file, _) ->
              Answer.of(file.inheritedProperty("CATEGORY").filter(name::equals).isPresent());
      case Query.InFile(String path) -> {
        PathTest test = new PathTest(path);
        yield (file, _) -> Answer.of(test.matches(file.file().path()));
      }
      case Query.Property(String key, Optional<Query.ValueTest> test) -> {
        Predicate<String> value =
            test.map(one ->
                    PropertyTester.of(
                        PropertyDefinition.declaredType(properties, key),
                        one,
                        today,
                        weekStart,
                        durations))
                .orElse(_ -> true);
        yield (file, _) -> Answer.of(file.property(key).filter(value).isPresent());
      }
      case Query.Text(String text) -> {
        TextSearch wanted = new TextSearch(text, search);
        yield (file, words) ->
            Answer.of(
                words
                    .map(some -> some.stream().anyMatch(wanted::isIn))
                    .orElseGet(() -> hasText(file.file(), wanted)));
      }
      case Query.State _,
          Query.Condition _,
          Query.Keyword _,
          Query.Priority _,
          Query.Level _,
          Query.Dated _ ->
          (_, _) -> Answer.NOT_SAID;
    };
  }

  /** The lines of the settings and the properties are no text of the file. */
  private static boolean hasText(OrgFile file, TextSearch wanted) {
    if (Stream.concat(
            file.settings().title().stream(), Stream.of(file.path().getFileName().toString()))
        .anyMatch(wanted::isIn)) {
      return true;
    }
    SourceText source = file.document().source();
    for (Element element :
        file.document().zerothSection().map(ZerothSection::elements).orElse(List.of())) {
      if (!(element instanceof KeywordLine || element instanceof PropertyDrawer)
          && wanted.isIn(source.text(), element.span().start(), element.span().end())) {
        return true;
      }
    }
    return false;
  }
}
