package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.NONE;
import static orgami.app.views.preferences.Declaring.table;

import java.util.List;
import orgami.engine.preferences.ArchivePreferences;
import orgami.engine.preferences.ClockPreferences;
import orgami.engine.preferences.FormatPreferences;
import orgami.engine.preferences.IdPreferences;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.LogPreferences;
import orgami.engine.preferences.RefilePreferences;

/**
 * Org text: what is written in the files. The tables {@code [log]}, {@code [format]}, {@code [ids]}
 * but for its key on links, {@code [checkboxes]}, {@code [clock]}, {@code [refile]} and {@code
 * [archive]}.
 */
final class OrgTextPages {
  private OrgTextPages() {}

  static List<Page> pages() {
    return List.of(logging(), clock(), formatting(), identifiers(), refile());
  }

  private static Page logging() {
    LogPreferences defaults = NONE.log();
    return Page.of(
        Category.ORG_TEXT,
        "org-text/logging",
        Block.of(
            "what",
            Field.choice("log.done", "log", LogMode.values(), defaults.done())
                .withOrg("org-log-done"),
            Field.choice("log.repeat", "log", LogMode.values(), defaults.repeat())
                .withOrg("org-log-repeat"),
            Field.choice("log.reschedule", "log", LogMode.values(), defaults.reschedule())
                .withOrg("org-log-reschedule"),
            Field.choice("log.redeadline", "log", LogMode.values(), defaults.redeadline())
                .withOrg("org-log-redeadline"),
            Field.choice("log.refile", "log", LogMode.values(), defaults.refile())
                .withOrg("org-log-refile"),
            Field.flag("log.clock_out_note", defaults.clockOutNote())
                .withOrg("org-log-note-clock-out")),
        Block.of(
            "closed",
            Field.flag("log.done_with_time", defaults.doneWithTime())
                .withOrg("org-log-done-with-time"),
            Field.flag("log.keep_closed", defaults.keepClosed())
                .withOrg("org-closed-keep-when-no-todo")),
        Block.of(
            "where",
            Field.text("log.into_drawer", "").withOrg("org-log-into-drawer"),
            Field.choice("log.clock_into_drawer", "clock-drawer", List.of(true, false), true)
                .orOther(Object::toString, OrgTextPages::drawer)
                .withOrg("org-clock-into-drawer"),
            Field.flag("log.states_order_reversed", defaults.statesOrderReversed())
                .withOrg("org-log-states-order-reversed")));
  }

  /** A number is one of clock lines, and anything else the name of a drawer. */
  private static Object drawer(String text) {
    return text.matches("[0-9]{1,9}") ? (Object) Long.valueOf(text) : text;
  }

  private static Page clock() {
    ClockPreferences defaults = NONE.clock();
    return Page.of(
        Category.ORG_TEXT,
        "org-text/clock",
        Block.of(
            "running",
            Field.choice(
                "clock.when_another_runs",
                "another-clock",
                ClockPreferences.WhenAnotherRuns.values(),
                defaults.whenAnotherRuns()),
            Field.flag("clock.out_when_done", defaults.outWhenDone())
                .withOrg("org-clock-out-when-done"),
            Field.choice(
                    "clock.at_quit",
                    "clock-at-quit",
                    ClockPreferences.AtQuit.values(),
                    defaults.atQuit())
                .withOrg("org-clock-ask-before-exiting")),
        Block.of(
            "states",
            Field.text("clock.in_state", "").withOrg("org-clock-in-switch-to-state"),
            Field.text("clock.out_state", "").withOrg("org-clock-out-switch-to-state")),
        Block.of(
            "times",
            Field.whole("clock.rounding_minutes", defaults.roundingMinutes())
                .withOrg("org-clock-rounding-minutes"),
            Field.flag("clock.remove_zero", defaults.removeZero())
                .withOrg("org-clock-out-remove-zero-time-clocks")));
  }

  private static Page formatting() {
    FormatPreferences defaults = NONE.format();
    return Page.of(
        Category.ORG_TEXT,
        "org-text/formatting",
        Block.of(
            "dates",
            Field.choice(
                    "format.day_names",
                    "day-names",
                    List.of("en"),
                    defaults.dayNames().toLanguageTag())
                .orOther(Object::toString, text -> text)),
        Block.of(
            "entries",
            Field.text("format.property_format", defaults.propertyFormat())
                .withOrg("org-property-format"),
            Field.choice(
                    "format.blank_before_new_entry",
                    "blank",
                    FormatPreferences.BlankBeforeEntry.values(),
                    defaults.blankBeforeNewEntry())
                .withOrg("org-blank-before-new-entry"),
            Field.flag("format.adapt_indentation", defaults.adaptIndentation())
                .withOrg("org-adapt-indentation"),
            Field.whole("format.list_indent_offset", defaults.listIndentOffset())
                .withOrg("org-list-indent-offset")),
        Block.of(
            "counters",
            Field.flag("checkboxes.hierarchical", NONE.checkboxes().hierarchical())
                .withOrg("org-checkbox-hierarchical-statistics")));
  }

  private static Page identifiers() {
    IdPreferences defaults = NONE.ids();
    return Page.of(
        Category.ORG_TEXT,
        "org-text/identifiers",
        Block.of(
            "new",
            Field.choice("ids.ensure", "ensure", IdPreferences.Ensure.values(), defaults.ensure()),
            Field.choice(
                "ids.case", "case", IdPreferences.LetterCase.values(), defaults.letterCase())));
  }

  private static Page refile() {
    RefilePreferences refile = NONE.refile();
    ArchivePreferences archive = NONE.archive();
    return Page.of(
        Category.ORG_TEXT,
        "org-text/refile",
        Block.of(
            "targets",
            ItemList.Kind.of(
                    "target",
                    "refile.targets",
                    (item, messages) ->
                        messages.text(
                            "preferences.target.summary", String.valueOf(item.get("max_level"))),
                    _ -> table("scope", RefilePreferences.Scope.WORKSPACE.word(), "max_level", 1L),
                    Field.choice(
                            "target.scope",
                            "scope",
                            RefilePreferences.Scope.values(),
                            RefilePreferences.Scope.WORKSPACE)
                        .asRequired(),
                    Field.whole("target.max_level", 1).asRequired())
                .withOrg("org-refile-targets")),
        Block.of(
            "moving",
            Field.choice(
                    "refile.position",
                    "refile-position",
                    RefilePreferences.Position.values(),
                    refile.position())
                .withOrg("org-reverse-note-order"),
            Field.choice(
                    "refile.show_path",
                    "refile-path",
                    RefilePreferences.ShownPath.values(),
                    refile.showPath())
                .withOrg("org-refile-use-outline-path"),
            Field.whole("refile.recent_count", refile.recentCount()),
            Field.flag("refile.remember_recent", refile.rememberRecent()),
            Field.flag("refile.done_headings", refile.doneHeadings())
                .withOrg("org-refile-target-verify-function")),
        Block.of(
            "archive",
            Field.text("archive.location", archive.location()).withOrg("org-archive-location"),
            Field.flag("archive.newest_first", archive.newestFirst())
                .withOrg("org-archive-reversed-order"),
            Field.flag("archive.mark_done", archive.markDone()).withOrg("org-archive-mark-done"),
            Field.flag("archive.file_header", archive.fileHeader())
                .withOrg("org-archive-file-header-format")),
        Block.of(
            "kept",
            Field.of(
                    "archive.context",
                    new Field.Order(
                        "archive-context", Field.words(ArchivePreferences.Context.values())),
                    archive.context().stream().map(ArchivePreferences.Context::word).toList())
                .withOrg("org-archive-save-context-info"),
            Field.choice(
                    "archive.inherited_tags",
                    "archive-tags",
                    ArchivePreferences.InheritedTags.values(),
                    archive.inheritedTags())
                .withOrg("org-archive-subtree-add-inherited-tags")));
  }
}
