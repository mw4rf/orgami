package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.NONE;

import java.util.List;
import orgami.engine.preferences.EmacsPreferences;

/** Safety: the tables {@code [safety]} and {@code [emacs]}. */
final class SafetyPages {
  private SafetyPages() {}

  static List<Page> pages() {
    return List.of(backups());
  }

  private static Page backups() {
    var defaults = NONE.safety();
    return Page.of(
        Category.SAFETY,
        "safety/backups",
        Block.of("dry-run", Field.flag("safety.dry_run", defaults.dryRun())),
        Block.of(
            "backups",
            Field.whole("safety.backup_keep_days", defaults.backupKeepDays()),
            Field.whole("safety.backup_keep_count", defaults.backupKeepCount())),
        Block.of(
            "emacs",
            Field.choice(
                "emacs.lock_files",
                "lock",
                EmacsPreferences.LockFiles.values(),
                NONE.emacs().lockFiles())));
  }
}
