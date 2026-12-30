package orgami.app.session;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import orgami.engine.notes.Notes;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Placeholders;

/**
 * The folders that the preferences name for notes and for the notes of days, weeks, months and
 * years.
 */
final class NoteFolders {
  private NoteFolders() {}

  /**
   * Returns those folders and no other, with those of the kinds of notes: neither what is above nor
   * what is below them. Those that would be outside are left out by the store.
   *
   * @param day the day of a daily note, or a day of the period of another, as the name of its file
   *     may have folders with a date
   */
  static Set<Path> named(List<Path> roots, NotePreferences preferences, LocalDate day) {
    Set<Path> named = new HashSet<>(Notes.folders(roots, preferences));
    for (Path folder : Notes.folders(roots, preferences)) {
      for (NotePreferences.Kind kind : preferences.kinds()) {
        try {
          named.add(Notes.folder(folder, kind));
        } catch (InvalidPathException e) {
          // It names no folder.
        }
      }
    }
    NotePreferences.Daily daily = preferences.daily();
    for (Path root : roots) {
      try {
        switch (daily.mode()) {
          case OFF -> {}
          case FILE_PER_DAY ->
              named.add(folder(root.resolve(daily.directory()), daily.fileName(), day));
          case DATETREE -> named.add(root.resolve(daily.datetreeFile()).normalize().getParent());
        }
      } catch (InvalidPathException e) {
        // It names no folder.
      }
      for (NotePeriod period : NotePeriod.values()) {
        NotePreferences.Periodic wanted = preferences.of(period);
        try {
          switch (wanted.mode()) {
            case OFF -> {}
            case FILE ->
                named.add(
                    folder(root.resolve(wanted.directory()), wanted.fileName(), period.start(day)));
            case DATETREE -> named.add(root.resolve(wanted.datetreeFile()).normalize().getParent());
          }
        } catch (InvalidPathException e) {
          // It names no folder.
        }
      }
    }
    return named;
  }

  private static Path folder(Path directory, String fileName, LocalDate day) {
    return directory
        .resolve(Placeholders.fill(fileName, word -> Placeholders.ofDay(word, day)))
        .normalize()
        .getParent();
  }
}
