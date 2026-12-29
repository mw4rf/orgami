package orgami.engine.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.oracle.EntriesDump;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.LogPreferences.ClockDrawer;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.StartupPreferences.Folding;
import orgami.engine.preferences.TagPreferences.Group;
import orgami.engine.preferences.TodoPreferences.Keyword;
import orgami.engine.preferences.TypedProperty;
import orgami.orgcore.text.SourceText;

/** The settings of a file are those of Emacs: every header line of every dump of entries. */
class SettingsDumpTest {
  @Test
  void everyDumpIsComparedButOne() {
    assertEquals(EntriesDump.names().size() - 1, EntriesDump.all().size());
    assertTrue(EntriesDump.names().contains(EntriesDump.SETUP_FILE));
    assertTrue(EntriesDump.all().stream().anyMatch(dump -> dump.source().endsWith("demo.org")));
  }

  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.EntriesDump#all")
  void headerIsThatOfEmacs(EntriesDump dump) {
    Preferences preferences = dump.preferences();
    OrgFile file = dump.file();
    Settings settings = file.settings();
    // What the oracle does not give Emacs from the preferences: tags and folding.
    Settings ofFile = new SettingsReader(Preferences.DEFAULTS).settings(file.document());

    List<String> expected = dump.header().stream().map(SettingsDumpTest::comparable).toList();
    List<String> actual = new ArrayList<>();
    actual.add(EntriesDump.line("source", dump.source()));
    actual.add(EntriesDump.line("profile", EntriesDump.field(dump.header(), "profile").get()));
    actual.addAll(variables(preferences, settings, ofFile));
    actual.addAll(keywords(settings.keywords()));
    List<String> fileTags = settings.tags().fileTags();
    if (!fileTags.isEmpty()) {
      actual.add(EntriesDump.line("file-tags", ":" + String.join(":", fileTags) + ":"));
    }
    if (!ofFile.tags().offered().isEmpty()) {
      actual.add("offered-tags: " + offered(ofFile.tags()));
    }

    assertEquals(String.join("\n", expected), String.join("\n", actual));
  }

  /** The settings do not say where a line of {@code #+TAGS:} ends: it has no meaning. */
  private static String comparable(String line) {
    return line.startsWith("offered-tags:") ? line.replace(" \\\\n ", " ") : line;
  }

  private static List<String> keywords(TodoKeywords keywords) {
    List<String> lines = new ArrayList<>();
    lines.add(EntriesDump.line("active", String.join(" ", keywords.active())));
    lines.add(EntriesDump.line("done", String.join(" ", keywords.done())));
    for (KeywordSequence sequence : keywords.sequences()) {
      List<String> words = new ArrayList<>(List.of(sequence.type().word()));
      words.addAll(sequence.active());
      words.add("|");
      words.addAll(sequence.done());
      lines.add(EntriesDump.line("sequence", String.join(" ", words)));
    }
    for (String word : keywords.words()) {
      Keyword keyword = keywords.settings(word);
      if (keyword.logEnter() != LogMode.NONE || keyword.logLeave() != LogMode.NONE) {
        lines.add(
            "log: " + word + " " + keyword.logEnter().word() + " " + keyword.logLeave().word());
      }
    }
    return lines;
  }

  private static String offered(TagSettings tags) {
    List<String> words = new ArrayList<>();
    for (TagSettings.Offered offered : tags.offered()) {
      Optional<Group> group =
          tags.groups().stream().filter(g -> g.tags().contains(offered.tag())).findFirst();
      group
          .filter(g -> g.tags().getFirst().equals(offered.tag()))
          .ifPresent(g -> words.add(g.exclusive() ? "{" : "["));
      words.add(offered.tag() + offered.key().map(key -> "(" + key + ")").orElse(""));
      group
          .filter(g -> g.tags().getLast().equals(offered.tag()))
          .ifPresent(g -> words.add(g.exclusive() ? "}" : "]"));
    }
    return String.join(" ", words);
  }

  /** Returns the lines of the Org variables that differ from their default, in the dump's order. */
  private static List<String> variables(
      Preferences preferences, Settings settings, Settings ofFile) {
    List<String> lines = new ArrayList<>();
    Variables variables = new Variables(lines);
    Preferences defaults = Preferences.DEFAULTS;
    Settings ofOrg = new SettingsReader(defaults).read(Path.of("x"), SourceText.of("")).settings();
    variables.add("org-use-tag-inheritance", settings, ofOrg, s -> lisp(s.tags().inherit()));
    variables.add(
        "org-tags-exclude-from-inheritance",
        preferences,
        defaults,
        p -> list(p.tags().excludeFromInheritance()));
    variables.add("org-tags-column", preferences, defaults, p -> "" + p.tags().column());
    variables.add("org-priority-highest", settings, ofOrg, s -> "" + s.priorities().highest());
    variables.add("org-priority-lowest", settings, ofOrg, s -> "" + s.priorities().lowest());
    variables.add("org-priority-default", settings, ofOrg, s -> "" + s.priorities().standard());
    variables.add("org-log-done", settings, ofOrg, s -> lisp(s.log().done()));
    // Emacs has t for the drawer it chooses, which orgami writes out. Only one dump has it.
    variables.add(
        "org-log-into-drawer",
        settings,
        ofOrg,
        s ->
            s.log().equals(preferences.log())
                ? s.log().intoDrawer().map(SettingsDumpTest::quoted).orElse("nil")
                : lisp(s.log().intoDrawer().equals(Optional.of("LOGBOOK"))));
    variables.add("org-log-reschedule", settings, ofOrg, s -> lisp(s.log().reschedule()));
    variables.add("org-log-redeadline", settings, ofOrg, s -> lisp(s.log().redeadline()));
    variables.add("org-log-repeat", settings, ofOrg, s -> lisp(s.log().repeat()));
    variables.add(
        "org-clock-into-drawer",
        settings,
        ofOrg,
        s ->
            s.log().clockIntoDrawer() instanceof ClockDrawer.Named(String drawer)
                ? quoted(drawer)
                : "t");
    variables.add(
        "org-blank-before-new-entry",
        preferences,
        defaults,
        p ->
            switch (p.format().blankBeforeNewEntry()) {
              case AUTO -> "auto";
              case ALWAYS -> "((heading . t) (plain-list-item . t))";
              case NEVER -> "((heading) (plain-list-item))";
            });
    variables.add(
        "org-id-link-to-org-use-id", preferences, defaults, p -> lisp(p.ids().linkWithId()));
    variables.add(
        "org-startup-folded",
        ofFile,
        ofOrg,
        s -> s.folded() == Folding.FOLD ? "overview" : s.folded().word());
    variables.add(
        "org-use-property-inheritance",
        settings,
        ofOrg,
        s ->
            list(
                s.properties().stream()
                    .filter(TypedProperty::inherit)
                    .map(TypedProperty::key)
                    .toList()));
    variables.add(
        "org-agenda-skip-scheduled-if-done",
        preferences,
        defaults,
        p -> lisp(p.agenda().skipScheduledIfDone()));
    variables.add(
        "org-agenda-skip-deadline-if-done",
        preferences,
        defaults,
        p -> lisp(p.agenda().skipDeadlineIfDone()));
    variables.add("org-archive-location", settings, ofOrg, s -> quoted(s.archiveLocation()));
    return lines;
  }

  private record Variables(List<String> lines) {
    <T> void add(String name, T value, T standard, Function<T, String> lisp) {
      if (!lisp.apply(value).equals(lisp.apply(standard))) {
        lines.add(EntriesDump.line("setting", name + " " + lisp.apply(value)));
      }
    }
  }

  private static String lisp(boolean value) {
    return value ? "t" : "nil";
  }

  private static String lisp(LogMode mode) {
    return mode == LogMode.NONE ? "nil" : mode.word();
  }

  private static String quoted(String value) {
    return "\"" + value + "\"";
  }

  private static String list(List<String> values) {
    return values.isEmpty()
        ? "nil"
        : values.stream().map(SettingsDumpTest::quoted).collect(Collectors.joining(" ", "(", ")"));
  }
}
