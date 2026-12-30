package orgami.engine.notes;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PlainText;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.index.WrittenPath;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Placeholders;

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

  /**
   * Returns where the notes of a kind are in a folder of notes.
   *
   * @throws java.nio.file.InvalidPathException if the system has no such name
   */
  public static Path folder(Path folder, NotePreferences.Kind kind) {
    return folder.resolve(kind.directory()).normalize();
  }

  private static Optional<Path> inside(Path root, String name) {
    try {
      return Optional.of(root.resolve(name).normalize()).filter(path -> path.startsWith(root));
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  /**
   * Returns the notes of a workspace: the files of {@link #folders}, and those of weeks, months and
   * years by their names, wherever the preferences put them. In the order of the other {@code
   * list}.
   *
   * @param roots the folders of the workspace, in the form of the paths of the index
   * @param isArchive tells the archives, which are no notes
   */
  public static List<Note> list(
      WorkspaceIndex index,
      Collection<Path> roots,
      NotePreferences preferences,
      Predicate<Path> isArchive) {
    List<Path> folders = folders(roots, preferences);
    Predicate<Path> ofPeriod =
        Stream.of(NotePeriod.values())
            .map(preferences::of)
            .filter(period -> period.mode() == NotePreferences.PeriodMode.FILE)
            .map(period -> ofPeriod(roots, period))
            .reduce(_ -> false, Predicate::or);
    return list(
        index,
        file -> folders.stream().anyMatch(file::startsWith) || ofPeriod.test(file),
        isArchive);
  }

  /**
   * Returns the same notes in their folders.
   *
   * @param existing the folders that are there, so that those without notes are in the tree too
   */
  public static NoteTree tree(
      WorkspaceIndex index,
      Collection<Path> roots,
      NotePreferences preferences,
      Predicate<Path> isArchive,
      Collection<Path> existing) {
    Map<NoteTree.Length, Predicate<Path>> lengths = lengths(roots, preferences);
    return NoteTree.of(
        list(index, roots, preferences, isArchive),
        folders(roots, preferences),
        existing,
        file ->
            lengths.entrySet().stream()
                .filter(length -> length.getValue().test(file))
                .map(Map.Entry::getKey)
                .findFirst());
  }

  /** Returns what tells, by their names, the notes that are each the file of a period. */
  public static Map<NoteTree.Length, Predicate<Path>> lengths(
      Collection<Path> roots, NotePreferences preferences) {
    Map<NoteTree.Length, Predicate<Path>> lengths = new EnumMap<>(NoteTree.Length.class);
    NotePreferences.Daily daily = preferences.daily();
    if (daily.mode() == NotePreferences.DailyMode.FILE_PER_DAY) {
      lengths.put(
          NoteTree.Length.DAY,
          inRoots(roots, daily.directory(), daily.fileName(), daily.alsoNamed()));
    }
    for (NotePeriod period : NotePeriod.values()) {
      NotePreferences.Periodic wanted = preferences.of(period);
      if (wanted.mode() == NotePreferences.PeriodMode.FILE) {
        NoteTree.Length length =
            switch (period) {
              case WEEK -> NoteTree.Length.WEEK;
              case MONTH -> NoteTree.Length.MONTH;
              case YEAR -> NoteTree.Length.YEAR;
            };
        lengths.put(length, ofPeriod(roots, wanted));
      }
    }
    return lengths;
  }

  private static Predicate<Path> ofPeriod(
      Collection<Path> roots, NotePreferences.Periodic preferences) {
    return inRoots(roots, preferences.directory(), preferences.fileName(), preferences.alsoNamed());
  }

  private static Predicate<Path> inRoots(
      Collection<Path> roots, String directory, String fileName, List<String> alsoNamed) {
    return roots.stream()
        .flatMap(root -> inside(root.normalize(), directory).stream())
        .map(folder -> named(folder, fileName, alsoNamed))
        .reduce(_ -> false, Predicate::or);
  }

  /**
   * The files of a folder that have one of the names of the preferences, which may have folders.
   */
  private static Predicate<Path> named(Path folder, String fileName, List<String> alsoNamed) {
    List<Pattern> names =
        Stream.concat(Stream.of(fileName), alsoNamed.stream())
            .map(name -> Placeholders.pattern(WrittenPath.read(name, folder)))
            .toList();
    return file -> {
      if (!file.startsWith(folder)) {
        return false;
      }
      String name = WrittenPath.of(folder.relativize(file));
      return names.stream().anyMatch(known -> known.matcher(name).matches());
    };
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
    return list(index, file -> folders.stream().anyMatch(file::startsWith), isArchive);
  }

  private static List<Note> list(
      WorkspaceIndex index, Predicate<Path> isNote, Predicate<Path> isArchive) {
    record Sorted(String key, Note note) {}
    return index.files().stream()
        .map(file -> file.outline())
        .filter(file -> isNote.test(file.file().path()))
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
