package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.NONE;

import java.util.List;

/** Sync and export: the tables {@code [git]} and {@code [ical]}. */
final class SyncPages {
  private SyncPages() {}

  static List<Page> pages() {
    return List.of(git(), calendarExport());
  }

  private static Page git() {
    var defaults = NONE.git();
    return Page.of(
        Category.SYNC,
        "sync/git",
        Block.of(
            "repository",
            Field.flag("git.enabled", defaults.enabled()),
            Field.text("git.repository", defaults.repository()),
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
            Field.flag("ical.include_holidays", defaults.includeHolidays())));
  }
}
