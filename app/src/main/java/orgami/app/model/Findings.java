package orgami.app.model;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Function;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.diagnostics.Diagnostic;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.PreferenceProblem;
import orgami.store.FileSnapshot;
import orgami.store.ReadOnlyReason;
import orgami.store.ScanProblem;

/**
 * What is worth knowing about the files and the preferences, by kind, with the place of each. Of
 * the text of a file it has only the titles that the lists show too. Immutable.
 *
 * @param groups in the order of {@link Kind}, none of them empty
 */
public record Findings(List<Group> groups) {
  public static final Findings EMPTY = new Findings(List.of());

  /**
   * What is found: first the changes that the user asked for in vain, then what keeps files from
   * being read or changed, then what the engine says ({@link Diagnostic.Kind}, in its order).
   */
  public enum Kind {
    NOT_MADE,
    FOLDER,
    UNREADABLE,
    READ_ONLY,
    PREFERENCES,
    PROBABLE_KEYWORD,
    UNKNOWN_TAG,
    DUPLICATE_ID,
    INVALID_PROPERTY,
    PLANNING_IN_BODY,
    PLANNING_LETTER_CASE,
    PRIORITY_LETTER_CASE,
    DAY_NAME_MISMATCH,
    DIARY_EXPRESSION,
    UNREADABLE_HABIT,
    TAG_EXPRESSION,
    GROUP_CONTAINS_ITSELF,
    SETUP_FILE_IGNORED,
    /** Nothing is wrong: they are listed, last, and not counted. */
    UNUSED_PREFERENCES;

    static Kind of(Diagnostic.Kind kind) {
      return switch (kind) {
        case SETUP_FILE_IGNORED -> SETUP_FILE_IGNORED;
        case PROBABLE_KEYWORD -> PROBABLE_KEYWORD;
        case INVALID_PROPERTY -> INVALID_PROPERTY;
        case DUPLICATE_ID -> DUPLICATE_ID;
        case UNKNOWN_TAG -> UNKNOWN_TAG;
        case PLANNING_IN_BODY -> PLANNING_IN_BODY;
        case PLANNING_LETTER_CASE -> PLANNING_LETTER_CASE;
        case PRIORITY_LETTER_CASE -> PRIORITY_LETTER_CASE;
        case DAY_NAME_MISMATCH -> DAY_NAME_MISMATCH;
        case DIARY_EXPRESSION -> DIARY_EXPRESSION;
        case UNREADABLE_HABIT -> UNREADABLE_HABIT;
        case TAG_EXPRESSION -> TAG_EXPRESSION;
        case GROUP_CONTAINS_ITSELF -> GROUP_CONTAINS_ITSELF;
      };
    }

    /** Returns the start of the keys of its name and of its explanation. */
    String key() {
      return "diagnostic." + name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
  }

  /** Where a finding leads. */
  public sealed interface Target {}

  /**
   * A file.
   *
   * @param offset where in its text; empty for the file as a whole
   */
  public record InFile(Path file, OptionalInt offset) implements Target {}

  /** A folder that could not be looked into. */
  public record InFolder(Path folder) implements Target {}

  public record InPreferences(int line) implements Target {}

  /** Nothing in a file: the text says all. */
  public record Nowhere() implements Target {}

  /**
   * One finding.
   *
   * @param text the title of the entry, or what is wrong
   * @param place the file and the line, or why something was not done
   * @param banner what was not done, with what the user can do about it
   */
  public record Finding(
      Kind kind, String text, String place, Target target, Optional<Banner> banner) {
    public Finding(Kind kind, String text, String place, Target target) {
      this(kind, text, place, target, Optional.empty());
    }

    /** Describes the place only. */
    @Override
    public String toString() {
      return "Finding[" + kind + ", " + target + "]";
    }
  }

  public record Group(Kind kind, String name, String explanation, List<Finding> findings) {
    public Group {
      findings = List.copyOf(findings);
    }

    /** Describes the size only. */
    @Override
    public String toString() {
      return "Group[" + kind + ", " + findings.size() + "]";
    }
  }

  public Findings {
    groups = List.copyOf(groups);
  }

  /** Returns how many findings there are, without the preferences that are not used. */
  public int count() {
    return groups.stream()
        .filter(group -> group.kind() != Kind.UNUSED_PREFERENCES)
        .mapToInt(group -> group.findings().size())
        .sum();
  }

  /** Returns where the entry of a refusal is now; empty for several, or if it is gone. */
  private static OptionalInt place(SessionState state, Banner banner) {
    List<EntryInfo> entries =
        banner.subject().concern().entries().stream().map(one -> one.entry().info()).toList();
    if (entries.size() != 1) {
      return OptionalInt.empty();
    }
    EntryInfo entry = entries.getFirst();
    return EntryMatches.between(
            entries, state.content().outline(entry.file().path()).stream().toList())
        .now(entry)
        .map(now -> OptionalInt.of(now.entry().span().start()))
        .orElseGet(OptionalInt::empty);
  }

  /**
   * Returns how many findings a state has, without making them.
   *
   * @param kept as in {@link #of}
   */
  public static int count(SessionState state, List<Banner> kept) {
    int readOnly =
        state.content().files().values().stream()
            .mapToInt(file -> (int) unexpected(file).count())
            .sum();
    return kept.size()
        + state.content().problems().size()
        + readOnly
        + state.preferenceProblemCount()
        + state.content().diagnostics().size();
  }

  /** An archive is not to be changed: that is worth no remark. */
  private static Stream<ReadOnlyReason> unexpected(FileSnapshot file) {
    return file.readOnlyReasons().stream()
        .filter(reason -> !(reason instanceof ReadOnlyReason.Archive));
  }

  /**
   * Makes the findings of a state. Not on the JavaFX Application Thread: titles are parsed here.
   *
   * @param kept what was refused or is not certain, and that the user has not closed
   * @param words says why a file cannot be written
   */
  public static Findings of(
      SessionState state,
      List<Banner> kept,
      Messages messages,
      Function<ReadOnlyReason, String> words) {
    Background.requireBackground();
    Map<Kind, List<Finding>> found = new EnumMap<>(Kind.class);
    for (Banner banner : kept) {
      add(
          found,
          new Finding(
              Kind.NOT_MADE,
              banner.title(),
              banner.about().isEmpty() ? banner.text() : banner.about() + "\n" + banner.text(),
              banner
                  .subject()
                  .file()
                  .filter(state.content().files()::containsKey)
                  .<Target>map(file -> new InFile(file, place(state, banner)))
                  .orElseGet(Nowhere::new),
              Optional.of(banner)));
    }
    for (ScanProblem problem : state.content().problems()) {
      String key =
          switch (problem.kind()) {
            case MISSING_ROOT -> "folder.problem.missing.title";
            case UNREADABLE -> "folder.problem.unreadable.title";
            case LINK_TO_PARENT -> "folder.problem.link.title";
          };
      add(
          found,
          new Finding(
              Kind.FOLDER,
              messages.text(key),
              problem.path().toString(),
              new InFolder(problem.path())));
    }
    state
        .content()
        .files()
        .values()
        .forEach(file ->
            unexpected(file)
                .forEach(reason ->
                    add(
                        found,
                        new Finding(
                            reason instanceof ReadOnlyReason.NoFingerprint
                                ? Kind.UNREADABLE
                                : Kind.READ_ONLY,
                            words.apply(reason),
                            name(state, file.path()),
                            new InFile(file.path(), OptionalInt.empty())))));
    for (PreferenceProblem problem : state.preferenceProblems()) {
      add(
          found,
          new Finding(
              problem.severity() == PreferenceProblem.Severity.NOTE
                  ? Kind.UNUSED_PREFERENCES
                  : Kind.PREFERENCES,
              Phrases.withPath(problem, messages),
              messages.text(
                  "diagnostics.place", "preferences.toml", messages.whole(problem.line())),
              new InPreferences(problem.line())));
    }
    for (Diagnostic diagnostic : state.content().diagnostics()) {
      Path file = diagnostic.file();
      int offset = diagnostic.span().start();
      add(
          found,
          new Finding(
              Kind.of(diagnostic.kind()),
              state
                  .content()
                  .outline(file)
                  .flatMap(outline -> entryAt(outline, offset))
                  .map(entry -> TitleRuns.plain(TitleRuns.of(entry)))
                  .filter(title -> !title.isBlank())
                  .orElse(messages.text("diagnostics.no-title")),
              messages.text(
                  "diagnostics.place",
                  name(state, file),
                  messages.whole(diagnostic.start().line() + 1L)),
              new InFile(file, OptionalInt.of(offset))));
    }
    List<Group> groups = new ArrayList<>();
    found.forEach((kind, findings) ->
        groups.add(
            new Group(
                kind, messages.text(kind.key()), messages.text(kind.key() + ".text"), findings)));
    return new Findings(groups);
  }

  private static void add(Map<Kind, List<Finding>> found, Finding finding) {
    found.computeIfAbsent(finding.kind(), _ -> new ArrayList<>()).add(finding);
  }

  private static String name(SessionState state, Path file) {
    return state
        .content()
        .root(file)
        .map(root -> root.relativize(file).toString())
        .orElseGet(file::toString);
  }

  /** Returns the entry whose own text has a place; nothing before the first headline. */
  static Optional<EntryInfo> entryAt(FileOutline outline, int offset) {
    List<EntryInfo> entries = outline.entries();
    int low = 0;
    int high = entries.size();
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (entries.get(middle).entry().span().start() <= offset) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return low == 0 ? Optional.empty() : Optional.of(entries.get(low - 1));
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "Findings[" + count() + "]";
  }
}
