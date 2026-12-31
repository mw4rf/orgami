package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.NONE;

import java.util.List;
import orgami.engine.preferences.FormatPreferences;
import orgami.engine.preferences.IcalPreferences;
import orgami.engine.preferences.ReportPreferences;

/**
 * Sync and export: the tables {@code [git]}, {@code [ical]}, {@code [report]} and {@code
 * [durations]}.
 */
final class SyncPages {
  private SyncPages() {}

  static List<Page> pages() {
    return List.of(git(), calendarExport(), reports());
  }

  private static Page git() {
    var defaults = NONE.git();
    return Page.of(
        Category.SYNC,
        "sync/git",
        Block.of(
            "repository",
            Field.flag("git.enabled", defaults.enabled()),
            Field.text("git.repository", defaults.repository())),
        Block.of(
            "steps",
            Field.flag("git.pull", defaults.pull()),
            Field.flag("git.push", defaults.push()),
            Field.text("git.commit_message", defaults.commitMessage())));
  }

  private static Page calendarExport() {
    var defaults = NONE.ical();
    return Page.of(
        Category.SYNC,
        "sync/calendar-export",
        Block.of(
            "file",
            Field.flag("ical.enabled", defaults.enabled()),
            Field.text("ical.output", defaults.output()),
            Field.text("ical.include", defaults.include()),
            Field.flag("ical.include_holidays", defaults.includeHolidays())),
        Block.of(
            "events",
            Field.of(
                    "ical.dates",
                    new Field.Checks("ical-date", Field.words(IcalPreferences.DateKind.values())),
                    Field.words(IcalPreferences.DateKind.values()))
                .withOrg(
                    "org-icalendar-use-scheduled",
                    "org-icalendar-use-deadline",
                    "org-icalendar-with-timestamps",
                    "org-icalendar-include-sexps"),
            Field.text("ical.scheduled_prefix", defaults.scheduledPrefix())
                .withOrg("org-icalendar-scheduled-summary-prefix"),
            Field.text("ical.deadline_prefix", defaults.deadlinePrefix())
                .withOrg("org-icalendar-deadline-summary-prefix"),
            Field.of(
                    "ical.categories",
                    new Field.Order(
                        "ical-category", Field.words(IcalPreferences.Category.values())),
                    defaults.categories().stream().map(IcalPreferences.Category::word).toList())
                .withOrg("org-icalendar-categories"),
            Field.whole("ical.horizon_days", defaults.horizonDays()),
            Field.whole("ical.alarm_minutes", defaults.alarmMinutes())
                .withOrg("org-icalendar-alarm-time"),
            Field.flag("ical.description", defaults.description())
                .withOrg("org-icalendar-include-body")));
  }

  private static Page reports() {
    return Page.of(
        Category.SYNC,
        "sync/reports",
        Block.of(
            "durations",
            Field.choice(
                    "format.duration_display",
                    "duration-display",
                    FormatPreferences.DurationDisplay.values(),
                    NONE.format().durationDisplay())
                .withOrg("org-duration-format"),
            Field.whole("durations.hours_per_day", NONE.durations().hoursPerDay())
                .withOrg("org-duration-units"),
            Field.whole("durations.days_per_week", NONE.durations().daysPerWeek())
                .withOrg("org-duration-units")),
        Block.of(
            "file",
            Field.choice(
                "report.csv_separator",
                "csv-separator",
                ReportPreferences.Separator.values(),
                NONE.report().csvSeparator()),
            Field.flag("report.csv_byte_order_mark", NONE.report().csvByteOrderMark())));
  }
}
