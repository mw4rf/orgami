package orgami.app.session;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import orgami.engine.notes.Notes;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Placeholders;

/** The folders that the preferences name for notes and for the notes of days. */
final class NoteFolders {
  private NoteFolders() {}

  /**
   * Returns those folders and no other: neither what is above nor what is below them. Those that
   * would be outside are left out by the store.
   *
   * @param day the day of a daily note, as the name of its file may have folders with a date
   */
  static Set<Path> named(List<Path> roots, NotePreferences preferences, LocalDate day) {
    Set<Path> named = new HashSet<>(Notes.folders(roots, preferences));
    NotePreferences.Daily daily = preferences.daily();
    for (Path root : roots) {
      try {
        switch (daily.mode()) {
          case OFF -> {}
          case FILE_PER_DAY ->
              named.add(
                  root.resolve(daily.directory())
                      .resolve(Placeholders.fill(daily.fileName(), day, Optional.empty()))
                      .normalize()
                      .getParent());
          case DATETREE -> named.add(root.resolve(daily.datetreeFile()).normalize().getParent());
        }
      } catch (InvalidPathException e) {
        // It names no folder.
      }
    }
    return named;
  }
}
