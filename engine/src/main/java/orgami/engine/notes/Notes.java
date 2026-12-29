package orgami.engine.notes;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PlainText;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.preferences.NotePreferences;

/** Finds the notes of a workspace. Pure: it reads the index, not the disk. */
public final class Notes {
  private Notes() {}

  /**
   * Returns the folders of notes: each of {@code notes.roots} in each folder of the workspace, in
   * the order of both. Those that would be outside are left out. They may not exist.
   *
   * @param roots the folders of the workspace, in the form of the paths of the index
   */
  public static List<Path> folders(Collection<Path> roots, NotePreferences preferences) {
    return roots.stream()
        .map(Path::normalize)
        .flatMap(root -> preferences.roots().stream().flatMap(name -> inside(root, name).stream()))
        .distinct()
        .toList();
  }

  private static Optional<Path> inside(Path root, String name) {
    try {
      return Optional.of(root.resolve(name).normalize()).filter(path -> path.startsWith(root));
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  /**
   * Returns the files in some folders, at any depth, by title without regard to letter case and
   * accents, then by title, then by path.
   *
   * @param folders as {@link #folders} gives them
   * @param isArchive tells the archives, which are no notes
   */
  public static List<Note> list(
      WorkspaceIndex index, Collection<Path> folders, Predicate<Path> isArchive) {
    record Sorted(String key, Note note) {}
    return index.files().stream()
        .map(file -> file.outline())
        .filter(file -> folders.stream().anyMatch(file.file().path()::startsWith))
        .filter(file -> !isArchive.test(file.file().path()))
        .map(file -> new Note(file.file().path(), title(file)))
        .map(note -> new Sorted(PlainText.of(note.title()), note))
        .sorted(
            Comparator.comparing(Sorted::key)
                .thenComparing(sorted -> sorted.note().title())
                .thenComparing(sorted -> sorted.note().file().toString()))
        .map(Sorted::note)
        .toList();
  }

  /** Returns the title of a file, as {@link Note} says. */
  public static String title(FileOutline file) {
    return file.file()
        .settings()
        .title()
        .map(String::strip)
        .filter(title -> !title.isEmpty())
        .orElseGet(() -> withoutExtension(file.file().path()));
  }

  private static String withoutExtension(Path file) {
    String name = file.getFileName().toString();
    int dot = name.lastIndexOf('.');
    return dot > 0 ? name.substring(0, dot) : name;
  }
}
