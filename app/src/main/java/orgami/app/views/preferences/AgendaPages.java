package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.ABSENT;
import static orgami.app.views.preferences.Declaring.NONE;
import static orgami.app.views.preferences.Declaring.groupBy;
import static orgami.app.views.preferences.Declaring.span;
import static orgami.app.views.preferences.Declaring.table;
import static orgami.app.views.preferences.Declaring.text;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.LogRecordKind;
import orgami.engine.preferences.ViewPreferences;

/**
 * Agenda: the keys of the table {@code [agenda]} on what is listed, {@code [agenda.habit]}, {@code
 * [[agenda.holiday]]}, {@code [projects]} and {@code [[view]]}. Those on the look of the calendar
 * are in {@link CalendarPages}.
 */
final class AgendaPages {
  private static final AgendaPreferences AGENDA = NONE.agenda();

  private AgendaPages() {}

  static List<Page> pages() {
    return List.of(content(), views(), habits(), projects(), holidays());
  }

  private static Page content() {
    return Page.of(
        Category.AGENDA,
        "agenda/content",
        Block.of(
            "dates",
            Field.whole("agenda.deadline_warning_days", AGENDA.deadlineWarningDays())
                .withOrg("org-deadline-warning-days"),
            Field.whole("agenda.deadline_past_days", AGENDA.deadlinePastDays())
                .withOrg("org-deadline-past-days"),
            Field.whole("agenda.scheduled_past_days", AGENDA.scheduledPastDays())
                .withOrg("org-scheduled-past-days"),
            Field.choice(
                    "agenda.future_repeats",
                    "future-repeats",
                    List.of(true, AgendaPreferences.FutureRepeats.NEXT_WORD, false),
                    true)
                .withOrg("org-agenda-show-future-repeats"),
            Field.choice(
                    "agenda.diary_date_style",
                    "diary-date-style",
                    AgendaPreferences.DiaryDateStyle.values(),
                    AGENDA.diaryDateStyle())
                .withOrg("calendar-date-style"),
            Field.flag("agenda.inactive_timestamps", AGENDA.inactiveTimestamps())
                .withOrg("org-agenda-include-inactive-timestamps")),
        Block.of(
            "both",
            Field.choice(
                    "agenda.skip_scheduled_if_deadline_is_shown",
                    "scheduled-beside-deadline",
                    List.of(
                        false, true, AgendaPreferences.ScheduledBesideDeadline.HIDDEN_IF_PAST_WORD),
                    false)
                .withOrg("org-agenda-skip-scheduled-if-deadline-is-shown"),
            Field.choice(
                    "agenda.skip_deadline_warning_if_scheduled",
                    "warning-if-scheduled",
                    List.of(false, true, AgendaPreferences.NamedWarning.FROM_SCHEDULED_WORD),
                    false)
                .orOther(Object::toString, Declaring::number)
                .withOrg("org-agenda-skip-deadline-prewarning-if-scheduled")),
        Block.of(
            "times",
            Field.flag("agenda.untimed_last", AGENDA.untimedLast())
                .withOrg("org-agenda-sort-notime-is-late"),
            Field.flag("agenda.time_in_headline", AGENDA.timeInHeadline())
                .withOrg("org-agenda-search-headline-for-time"),
            Field.whole("agenda.under_way_minutes", AGENDA.underWayMinutes())),
        Block.of(
            "finished",
            Field.flag("agenda.skip_scheduled_if_done", AGENDA.skipScheduledIfDone())
                .withOrg("org-agenda-skip-scheduled-if-done"),
            Field.flag("agenda.skip_deadline_if_done", AGENDA.skipDeadlineIfDone())
                .withOrg("org-agenda-skip-deadline-if-done"),
            Field.flag("agenda.skip_timestamp_if_done", AGENDA.skipTimestampIfDone())
                .withOrg("org-agenda-skip-timestamp-if-done"),
            Field.of(
                    "agenda.log_mode",
                    new Field.Checks("log-mode", Field.words(LogRecordKind.values())),
                    List.of())
                .withOrg("org-agenda-log-mode-items")),
        Block.of(
            "waiting",
            Field.choice(
                    "agenda.dim_blocked",
                    "dim-blocked",
                    List.of(true, false, AgendaPreferences.DimBlocked.HIDE_WORD),
                    true)
                .withOrg("org-agenda-dim-blocked-tasks")));
  }

  // --- Views -----------------------------------------------------------------

  private static Page views() {
    return Page.of(
        Category.AGENDA,
        "agenda/views",
        Block.of(
            "views",
            ItemList.Kind.of(
                    "view",
                    "view",
                    (item, _) -> text(item, "name"),
                    context ->
                        table(
                            "name",
                            context.messages().text("preferences.new.view"),
                            "block",
                            List.of(newBlock())),
                    Field.text("view.name", "").asRequired(),
                    Field.text("view.key", ""))
                .with(blocks())
                .withOrg("org-agenda-custom-commands")));
  }

  private static Map<String, Object> newBlock() {
    return table("query", "not done");
  }

  private static Part blocks() {
    return ItemList.Kind.of(
        "block",
        "block",
        (item, _) ->
            Stream.of(text(item, "title"), text(item, "query"))
                .filter(text -> !text.isBlank())
                .findFirst()
                .orElse(""),
        _ -> newBlock(),
        Field.text("block.title", ""),
        Field.text("block.query", ""),
        span("block.agenda", true, ABSENT),
        groupBy("block.group_by", ViewPreferences.NamedGroup.NONE),
        Field.words("block.sort", List.of()),
        Field.words("block.columns", List.of()),
        Field.text("block.sum", ""),
        Field.text("block.period", ""));
  }

  // --- Habits, projects, holidays --------------------------------------------

  private static Page habits() {
    var defaults = AGENDA.habit();
    return Page.of(
        Category.AGENDA,
        "agenda/habits",
        Block.of(
            "graph",
            Field.whole("agenda.habit.preceding_days", defaults.precedingDays())
                .withOrg("org-habit-preceding-days"),
            Field.whole("agenda.habit.following_days", defaults.followingDays())
                .withOrg("org-habit-following-days")),
        Block.of(
            "lists",
            Field.flag("agenda.habit.only_for_today", defaults.onlyForToday())
                .withOrg("org-habit-show-habits-only-for-today"),
            Field.flag("agenda.habit.show_all_today", defaults.showAllToday())
                .withOrg("org-habit-show-all-today"),
            Field.of("agenda.habit.past_days", new Field.Whole(), ABSENT)
                .withOrg("org-habit-scheduled-past-days")));
  }

  private static Page projects() {
    var defaults = NONE.projects();
    String org = "org-stuck-projects";
    return Page.of(
        Category.AGENDA,
        "agenda/projects",
        Block.of(
            "stuck",
            Field.text("projects.match", defaults.match()).withOrg(org),
            Field.words("projects.next_keywords", defaults.nextKeywords()).withOrg(org),
            Field.words("projects.next_tags", defaults.nextTags()).withOrg(org),
            Field.text("projects.next_text", defaults.nextText()).withOrg(org)));
  }

  private static Page holidays() {
    return Page.of(
        Category.AGENDA,
        "agenda/holidays",
        Block.of(
            "holidays",
            ItemList.Kind.of(
                    "holiday",
                    "agenda.holiday",
                    (item, _) -> text(item, "name"),
                    context ->
                        table(
                            "name",
                            context.messages().text("preferences.new.holiday"),
                            "date",
                            "01-01"),
                    Field.text("holiday.name", "").asRequired(),
                    oneOf("holiday.date", new Field.Text(), "", "float", "easter"),
                    oneOf("holiday.float", new Field.Weekday(), Map.of(), "date", "easter"),
                    oneOf("holiday.easter", new Field.Whole(), "", "date", "float"))
                .withOrg("calendar-holidays")));
  }

  private static Field oneOf(String id, Field.Kind kind, Object fallback, String... others) {
    return Field.of(id, new Field.Alternative(kind, List.of(others)), fallback);
  }
}
