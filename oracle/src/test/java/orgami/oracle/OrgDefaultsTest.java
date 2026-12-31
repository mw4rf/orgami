package orgami.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.ArchivePreferences;
import orgami.engine.preferences.ClockPreferences;
import orgami.engine.preferences.DatePreferences;
import orgami.engine.preferences.EditorPreferences;
import orgami.engine.preferences.FormatPreferences;
import orgami.engine.preferences.HabitPreferences;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.LogPreferences;
import orgami.engine.preferences.LogPreferences.ClockDrawer;
import orgami.engine.preferences.PreferenceWord;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.PreferencesResult;
import orgami.engine.preferences.ProjectPreferences;
import orgami.engine.preferences.RefilePreferences;
import orgami.engine.preferences.TagPreferences;
import orgami.engine.preferences.TodoPreferences;
import orgami.oracle.LispReader.Symbol;

/**
 * orgami's built-in defaults are those of Org (plan/CONFIG.md §12), as dumped by Emacs. Each line
 * of the dump is either compared or listed with the reason why it cannot be.
 */
class OrgDefaultsTest {
  @Test
  void everyLineIsReadable() throws IOException {
    Map<String, Object> defaults = read();

    assertEquals(-77L, defaults.get("org-tags-column"));
    assertEquals("%-10s %s", defaults.get("org-property-format"));
    assertEquals(new Symbol("nil"), defaults.get("org-log-done"));
    assertEquals(
        List.of(List.of(new Symbol("sequence"), "TODO", "DONE")),
        defaults.get("org-todo-keywords"));
  }

  /** What Org would hold with the built-in preferences. */
  private static final Map<String, Object> BUILT_IN = builtIn(Preferences.DEFAULTS);

  /** The variables without a value to compare, and why. */
  private static final Map<String, String> NOT_COMPARED =
      Map.of(
          "org-agenda-files",
              "nil means no agenda; without areas, orgami takes every file of the workspace",
          "org-duration-format",
              "orgami shows hours, which it always did; Org turns them into days",
          "org-refile-use-outline-path",
              "nil gives the title alone; the list of orgami says where a heading is",
          "org-id-method", "no preference: identifiers are always UUIDs",
          "org-agenda-custom-commands", "the built-in views come with M2-T09",
          "org-agenda-show-inherited-tags",
              "Org shows them; the rows of orgami have the tags of the entry unless lists.tags says"
                  + " otherwise",
          "org-agenda-sorting-strategy",
              "a list of orgami is in the order of the files unless lists.default_sort says"
                  + " otherwise",
          "org-link-file-path-type",
              "adaptive writes a file outside the folder whole; orgami keeps every path relative,"
                  + " so that a workspace can be moved",
          "org-mouse-1-follows-link",
              "a delay for a long click; in orgami a click places the caret, unless asked");

  /** The variables whose default orgami does not take, and why. */
  private static final Map<String, String> OTHERWISE =
      Map.of(
          "org-clock-ask-before-exiting",
          "a clock is a line of its file, which goes on without orgami; clock.at_quit asks");

  @Test
  void builtInDefaultsAreThoseOfOrg() throws IOException {
    Map<String, Object> expected = read();
    expected.keySet().removeAll(NOT_COMPARED.keySet());
    expected.keySet().removeAll(OTHERWISE.keySet());

    assertEquals(new TreeMap<>(expected), new TreeMap<>(BUILT_IN));
  }

  @Test
  void everyExceptionIsInTheDump() throws IOException {
    assertTrue(read().keySet().containsAll(NOT_COMPARED.keySet()));
    assertTrue(read().keySet().containsAll(OTHERWISE.keySet()));
  }

  @Test
  void profileWithoutPreferenceGivesTheDefaults() throws IOException {
    byte[] profile =
        Files.readAllBytes(OracleFiles.directory().resolve("profiles/org-defaults.toml"));

    assertEquals(
        new PreferencesResult(Preferences.DEFAULTS, List.of()),
        new PreferencesReader().read(profile));
  }

  private static Map<String, Object> builtIn(Preferences preferences) {
    Symbol nil = new Symbol("nil");
    Map<String, Object> org = new HashMap<>();
    org.put("org-directory", preferences.workspace().roots().getFirst());
    assertEquals(1, preferences.workspace().roots().size());

    // Org writes the active and done states without a bar when only the last one is done.
    TodoPreferences.Sequence sequence = preferences.todo().sequences().getFirst();
    List<Object> words = new ArrayList<>();
    words.add(new Symbol(sequence.type().word()));
    words.addAll(sequence.active());
    words.addAll(sequence.done());
    assertEquals(1, sequence.done().size());
    org.put("org-todo-keywords", List.of(words));
    assertEquals(1, preferences.todo().sequences().size());
    // No selection key, colour or logging mark on any keyword.
    org.put("org-todo-keyword-faces", list(preferences.todo().keywords()));

    TagPreferences tags = preferences.tags();
    assertEquals(Map.of(), tags.keys());
    org.put("org-tag-alist", list(tags.groups()));
    org.put("org-tag-persistent-alist", list(tags.persistent()));
    org.put("org-use-tag-inheritance", flag(tags.inherit()));
    org.put("org-tags-exclude-from-inheritance", list(tags.excludeFromInheritance()));
    org.put("org-group-tags", flag(tags.groupSearch()));
    org.put("org-tags-column", (long) tags.column());

    org.put("org-priority-highest", (long) preferences.priorities().highest().value());
    org.put("org-priority-lowest", (long) preferences.priorities().lowest().value());
    org.put("org-priority-default", (long) preferences.priorities().standard().value());

    LogPreferences log = preferences.log();
    org.put("org-log-done", logging(log.done()));
    org.put("org-log-into-drawer", log.intoDrawer().<Object>map(name -> name).orElse(nil));
    org.put("org-log-reschedule", logging(log.reschedule()));
    org.put("org-log-redeadline", logging(log.redeadline()));
    org.put("org-log-repeat", logging(log.repeat()));
    org.put("org-log-states-order-reversed", flag(log.statesOrderReversed()));
    org.put(
        "org-clock-into-drawer",
        switch (log.clockIntoDrawer()) {
          case ClockDrawer.SameAsLog _ -> new Symbol("t");
          case ClockDrawer.Body _ -> nil;
          case ClockDrawer.Named(String drawer) -> drawer;
          case ClockDrawer.FromLine(int lines) -> (long) lines;
        });
    org.put("org-log-refile", logging(log.refile()));
    org.put("org-log-note-clock-out", flag(log.clockOutNote()));
    org.put("org-log-done-with-time", flag(log.doneWithTime()));
    org.put("org-closed-keep-when-no-todo", flag(log.keepClosed()));

    ClockPreferences clock = preferences.clock();
    org.put("org-clock-out-remove-zero-time-clocks", flag(clock.removeZero()));
    org.put("org-clock-rounding-minutes", (long) clock.roundingMinutes());
    org.put("org-clock-out-when-done", flag(clock.outWhenDone()));
    org.put(
        "org-clock-in-switch-to-state", clock.inState().<Object>map(state -> state).orElse(nil));
    org.put(
        "org-clock-out-switch-to-state", clock.outState().<Object>map(state -> state).orElse(nil));
    org.put("org-checkbox-hierarchical-statistics", flag(preferences.checkboxes().hierarchical()));

    FormatPreferences format = preferences.format();
    org.put("org-property-format", format.propertyFormat());
    org.put("org-adapt-indentation", flag(format.adaptIndentation()));
    org.put("org-list-indent-offset", (long) format.listIndentOffset());
    long day = 60L * preferences.durations().hoursPerDay();
    org.put(
        "org-duration-units",
        LispReader.read(
            String.format(
                Locale.ROOT,
                "((\"min\" . 1) (\"h\" . 60) (\"d\" . %d) (\"w\" . %d) (\"m\" . 43200) (\"y\" . 525960.0))",
                day,
                day * preferences.durations().daysPerWeek())));
    assertEquals(FormatPreferences.BlankBeforeEntry.AUTO, format.blankBeforeNewEntry());
    org.put(
        "org-blank-before-new-entry",
        LispReader.read("((heading . auto) (plain-list-item . auto))"));

    org.put("org-id-link-to-org-use-id", flag(preferences.ids().linkWithId()));
    EditorPreferences editor = preferences.editor();
    org.put("org-return-follows-link", flag(editor.returnFollowsLink()));
    org.put("org-image-actual-width", flag(editor.imageWidth() == 0));
    org.put("org-cycle-hide-drawer-startup", flag(editor.foldDrawers()));
    org.put("org-cycle-hide-block-startup", flag(editor.foldBlocks()));
    org.put("org-src-fontify-natively", flag(editor.highlightCode()));
    org.put("org-fontify-done-headline", flag(editor.fadeDoneHeadlines()));
    org.put("org-hide-leading-stars", flag(editor.hideLeadingStars()));
    org.put("org-startup-folded", new Symbol(preferences.startup().folded().word()));
    org.put("org-read-date-prefer-future", flag(preferences.dates().preferFuture()));
    org.put(
        "org-agenda-timegrid-use-ampm",
        flag(preferences.dates().clock() == DatePreferences.Clock.HOURS_12));
    org.put("org-global-properties", list(preferences.properties()));
    org.put("org-use-property-inheritance", list(preferences.properties()));

    AgendaPreferences agenda = preferences.agenda();
    org.put("org-deadline-warning-days", (long) agenda.deadlineWarningDays());
    org.put("org-agenda-skip-scheduled-if-done", flag(agenda.skipScheduledIfDone()));
    org.put("org-agenda-skip-deadline-if-done", flag(agenda.skipDeadlineIfDone()));
    org.put("org-agenda-skip-timestamp-if-done", flag(agenda.skipTimestampIfDone()));
    org.put("org-scheduled-past-days", (long) agenda.scheduledPastDays());
    org.put("org-deadline-past-days", (long) agenda.deadlinePastDays());
    org.put(
        "org-agenda-show-future-repeats",
        flag(agenda.futureRepeats() == AgendaPreferences.FutureRepeats.ALL));
    org.put(
        "org-agenda-skip-scheduled-if-deadline-is-shown",
        flag(agenda.scheduledBesideDeadline() != AgendaPreferences.ScheduledBesideDeadline.SHOWN));
    org.put(
        "org-agenda-skip-deadline-prewarning-if-scheduled",
        flag(agenda.warningIfScheduled() != AgendaPreferences.NamedWarning.FULL));
    org.put("org-agenda-sort-notime-is-late", flag(agenda.untimedLast()));
    org.put("org-agenda-search-headline-for-time", flag(agenda.timeInHeadline()));
    org.put("org-agenda-include-inactive-timestamps", flag(agenda.inactiveTimestamps()));
    HabitPreferences habit = agenda.habit();
    org.put("org-habit-scheduled-past-days", flag(habit.pastDays().isPresent()));
    org.put("org-habit-preceding-days", (long) habit.precedingDays());
    org.put("org-habit-following-days", (long) habit.followingDays());
    org.put("org-habit-show-habits-only-for-today", flag(habit.onlyForToday()));
    org.put("org-habit-show-all-today", flag(habit.showAllToday()));
    org.put("org-agenda-start-on-weekday", (long) agenda.weekStart().getValue());
    // Org counts the days of the week from Sunday, which is 0.
    org.put(
        "org-agenda-weekend-days",
        preferences.calendar().weekendDays().stream()
            .map(weekend -> (Object) (long) (weekend.getValue() % 7))
            .toList());
    org.put("org-agenda-span", new Symbol(((PreferenceWord) agenda.defaultSpan()).word()));
    org.put("calendar-date-style", new Symbol(agenda.diaryDateStyle().word()));

    org.put("org-enforce-todo-dependencies", flag(preferences.todo().enforceDependencies()));
    org.put(
        "org-enforce-todo-checkbox-dependencies",
        flag(preferences.todo().enforceCheckboxDependencies()));
    assertEquals(new TodoPreferences.RepeatToState.First(), preferences.todo().repeatToState());
    org.put("org-todo-repeat-to-state", nil);
    assertEquals(AgendaPreferences.DimBlocked.DIM, agenda.dimBlocked());
    org.put("org-agenda-dim-blocked-tasks", new Symbol("t"));

    ProjectPreferences projects = preferences.projects();
    // The same projects in the two query languages (cases/tasks/projects.org.stuck).
    assertEquals("level:2 not todo:DONE", projects.match());
    org.put(
        "org-stuck-projects",
        List.of(
            "+LEVEL=2/-DONE",
            projects.nextKeywords(),
            list(projects.nextTags()),
            projects.nextText()));

    org.put("org-capture-templates", list(preferences.capture().templates()));
    org.put("org-refile-targets", list(preferences.refile().targets()));
    org.put(
        "org-reverse-note-order",
        flag(preferences.refile().position() == RefilePreferences.Position.FIRST_CHILD));
    assertTrue(preferences.refile().doneHeadings());
    org.put("org-refile-target-verify-function", nil);

    ArchivePreferences archive = preferences.archive();
    org.put("org-archive-location", archive.location());
    org.put(
        "org-archive-save-context-info",
        archive.context().stream().map(one -> new Symbol(one.word())).toList());
    org.put("org-archive-mark-done", flag(archive.markDone()));
    org.put(
        "org-archive-subtree-add-inherited-tags",
        switch (archive.inheritedTags()) {
          case NEVER -> nil;
          case IN_SAME_FILE -> new Symbol("infile");
          case ALWAYS -> new Symbol("t");
        });
    org.put("org-archive-reversed-order", flag(archive.newestFirst()));
    // The text itself is in the cases, such as archive-new-file.
    assertTrue(archive.fileHeader());
    org.put("org-archive-file-header-format", "\nArchived entries from file %s\n\n");
    return org;
  }

  private static Symbol flag(boolean value) {
    return new Symbol(value ? "t" : "nil");
  }

  private static Symbol logging(LogMode mode) {
    return new Symbol(mode == LogMode.NONE ? "nil" : mode.word());
  }

  /** The only list that the defaults hold is the empty one, which Lisp reads as nil. */
  private static Symbol list(Collection<?> values) {
    assertEquals(List.of(), List.copyOf(values));
    return new Symbol("nil");
  }

  private static Symbol list(Map<?, ?> values) {
    return list(values.keySet());
  }

  private static Map<String, Object> read() throws IOException {
    Map<String, Object> defaults = new HashMap<>();
    for (String line : Files.readAllLines(OracleFiles.directory().resolve("org-defaults.txt"))) {
      if (line.startsWith("#")) {
        continue;
      }
      int space = line.indexOf(' ');
      String variable = line.substring(0, space);
      Object previous = defaults.put(variable, LispReader.read(line.substring(space + 1)));
      assertNull(previous, variable + " appears twice");
    }
    assertFalse(defaults.isEmpty());
    return defaults;
  }
}
