package orgami.engine.query;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ProjectPreferences;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Entry;

/**
 * What the preferences call a project, and what keeps one going. Immutable.
 *
 * <p>The search is that of {@code org-agenda-list-stuck-projects}: it goes through the whole text
 * of the project, its own headline included, whatever is archived or commented there, and looks for
 * the words of the states at the start of the headlines, whether the file declares them or not
 * (oracle {@code tasks/projects.org.*.stuck}).
 */
public final class Projects {
  private final ParsedQuery match;
  private final ProjectPreferences preferences;
  private final Optional<Pattern> declared;

  public Projects(Preferences preferences) {
    this.preferences = preferences.projects();
    this.match =
        QueryParser.parseProjects(preferences.projects().match(), preferences.properties());
    this.declared =
        anyKeyword() ? Optional.empty() : startOfHeadline(preferences.projects().nextKeywords());
  }

  /** Returns what is wrong with the query of the preferences; no entry is then a project. */
  public Optional<QueryError> error() {
    return match instanceof ParsedQuery.Invalid(QueryError error)
        ? Optional.of(error)
        : Optional.empty();
  }

  /**
   * Returns whether the preferences say what keeps a project going. Org gives an error if they do
   * not; here no project is stuck then.
   */
  public boolean saysWhatIsNext() {
    return !preferences.nextKeywords().isEmpty()
        || !preferences.nextTags().isEmpty()
        || !preferences.nextText().isBlank();
  }

  /** Returns whether a query is about projects. */
  public static boolean isAskedBy(Query query) {
    return switch (query) {
      case Query.And(List<Query> parts) -> parts.stream().anyMatch(Projects::isAskedBy);
      case Query.Or(List<Query> parts) -> parts.stream().anyMatch(Projects::isAskedBy);
      case Query.Not(Query part) -> isAskedBy(part);
      case Query.Condition condition ->
          condition == Query.Condition.PROJECT || condition == Query.Condition.STUCK;
      default -> false;
    };
  }

  /** Returns the query that selects the projects, if it is one. */
  Optional<Query> query() {
    return match instanceof ParsedQuery.Valid(Query query) ? Optional.of(query) : Optional.empty();
  }

  /** Returns the test of a stuck project, for entries that are projects. */
  Predicate<EntryInfo> withoutNextAction() {
    return entry -> saysWhatIsNext() && !hasNextAction(entry);
  }

  private boolean hasNextAction(EntryInfo project) {
    SourceText source = project.file().document().source();
    Span span = project.entry().span();
    CharSequence text = source.text().subSequence(span.start(), span.end());
    Optional<Pattern> keyword =
        anyKeyword() ? startOfHeadline(project.file().settings().keywords().active()) : declared;
    return keyword.filter(pattern -> pattern.matcher(text).find()).isPresent()
        || !preferences.nextTags().isEmpty() && hasTag(project.entry(), source)
        || !preferences.nextText().isBlank()
            && source.text().substring(span.start(), span.end()).contains(preferences.nextText());
  }

  private boolean anyKeyword() {
    return preferences.nextKeywords().contains(ProjectPreferences.ANY);
  }

  private boolean hasTag(Entry entry, SourceText source) {
    List<String> wanted = preferences.nextTags();
    List<String> tags = entry.headline().tagNames(source);
    return tags.stream()
            .anyMatch(tag -> wanted.contains(ProjectPreferences.ANY) || wanted.contains(tag))
        || entry.entries().stream().anyMatch(child -> hasTag(child, source));
  }

  private static Optional<Pattern> startOfHeadline(List<String> words) {
    return words.isEmpty()
        ? Optional.empty()
        : Optional.of(
            Pattern.compile(
                "^\\*+[ \\t]+(?:"
                    + words.stream().map(Pattern::quote).collect(Collectors.joining("|"))
                    + ")(?:[ \\t\\r\\n]|\\z)",
                Pattern.MULTILINE | Pattern.UNIX_LINES));
  }
}
