package orgami.engine.links;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
import orgami.engine.index.WrittenPath;
import orgami.engine.notes.NoteTree;
import orgami.engine.notes.Notes;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.WorkspacePreferences.Area;
import orgami.store.PathPatterns;

/**
 * Where the preferences name a file or a folder that gets another path or goes away. For the notes,
 * a default counts too: the next note would be made at a place that is no longer that of the
 * others.
 */
public final class FileMentions {
  private final PreferencesDocument document;
  private final Collection<Path> roots;
  private final Path home;
  private final Path from;
  private final List<String> found = new ArrayList<>();

  private FileMentions(PreferencesDocument document, Collection<Path> roots, Path home, Path from) {
    this.document = document;
    this.roots = roots;
    this.home = home;
    this.from = from;
  }

  /**
   * Returns the paths of the values that name what moves, as {@link PreferencePath} writes them.
   *
   * @param roots the folders of the workspace, in the form of the paths of the index
   * @param home what {@code ~} stands for
   * @param files the files of the workspace
   */
  public static List<String> of(
      PreferencesDocument document,
      Collection<Path> roots,
      Path home,
      Collection<Path> files,
      FileMove move) {
    FileMentions mentions = new FileMentions(document, roots, home, move.from());
    mentions.named();
    mentions.patterns(files.stream().filter(move::moves).toList(), move);
    return mentions.found.stream().distinct().toList();
  }

  /** Does the same for a file or a folder that goes away. */
  public static List<String> of(
      PreferencesDocument document, Collection<Path> roots, Path home, Path gone) {
    FileMentions mentions = new FileMentions(document, roots, home, gone);
    mentions.named();
    return mentions.found.stream().distinct().toList();
  }

  private void named() {
    Preferences preferences = document.result().preferences();
    each(PreferencePath.of("workspace", "roots"), (path, value) -> name(path, whole(value)));
    each(
        PreferencePath.of("capture", "template"),
        (path, _) ->
            Stream.of("file", "datetree")
                .map(path.key("target")::key)
                .forEach(target -> text(target).ifPresent(value -> inRoots(target, value))));
    notes(preferences.notes());
    text(PreferencePath.of("archive", "location"))
        .map(location -> location.split("::", 2)[0])
        .filter(path -> path.startsWith("~") || path.startsWith("/"))
        .ifPresent(path -> name(PreferencePath.of("archive", "location"), whole(path)));
    each(PreferencePath.of("calendar", "ics"), (path, value) -> name(path, whole(value)));
    for (PreferencePath path :
        List.of(PreferencePath.of("ical", "output"), PreferencePath.of("git", "repository"))) {
      text(path).ifPresent(value -> name(path, whole(value)));
    }
  }

  private void notes(NotePreferences notes) {
    PreferencePath section = PreferencePath.of("notes");
    notes.roots().forEach(value -> inRoots(section.key("roots"), value));
    NotePreferences.Daily daily = notes.daily();
    switch (daily.mode()) {
      case FILE_PER_DAY -> inRoots(section.key("daily").key("directory"), daily.directory());
      case DATETREE -> inRoots(section.key("daily").key("datetree_file"), daily.datetreeFile());
      case OFF -> {}
    }
    for (NotePeriod period : NotePeriod.values()) {
      PreferencePath path = section.key(period.word());
      NotePreferences.Periodic wanted = notes.of(period);
      switch (wanted.mode()) {
        case FILE -> inRoots(path.key("directory"), wanted.directory());
        case DATETREE -> inRoots(path.key("datetree_file"), wanted.datetreeFile());
        default -> {}
      }
    }
  }

  /** What names files by the form of their path: whether each still has that form. */
  private void patterns(List<Path> files, FileMove move) {
    Preferences preferences = document.result().preferences();
    for (Map.Entry<NoteTree.Length, Predicate<Path>> length :
        Notes.lengths(roots, preferences.notes()).entrySet()) {
      if (leaves(length.getValue(), files, move)) {
        String section =
            switch (length.getKey()) {
              case DAY -> "daily";
              case WEEK -> NotePeriod.WEEK.word();
              case MONTH -> NotePeriod.MONTH.word();
              case YEAR -> NotePeriod.YEAR.word();
            };
        found.add(PreferencePath.of("notes", section, "file_name").toString());
      }
    }
    List<Area> areas = preferences.workspace().areas();
    for (int i = 0; i < areas.size(); i++) {
      PathPatterns patterns = new PathPatterns(areas.get(i).paths());
      Predicate<Path> isIn =
          file ->
              roots.stream()
                  .filter(file::startsWith)
                  .anyMatch(root -> patterns.match(root.relativize(file)));
      if (leaves(isIn, files, move)) {
        found.add(PreferencePath.of("workspace", "area").item(i).key("paths").toString());
      }
    }
  }

  private static boolean leaves(Predicate<Path> isOne, List<Path> files, FileMove move) {
    return files.stream().anyMatch(file -> isOne.test(file) && !isOne.test(move.follow(file)));
  }

  private interface Item {
    void accept(PreferencePath path, String value);
  }

  private void each(PreferencePath array, Item action) {
    if (document.value(array).orElse(null) instanceof List<?> items) {
      for (int i = 0; i < items.size(); i++) {
        // An item of a list of texts is named by its list, as there is no key for it.
        boolean isText = items.get(i) instanceof String;
        action.accept(isText ? array : array.item(i), isText ? (String) items.get(i) : "");
      }
    }
  }

  private Optional<String> text(PreferencePath path) {
    return document.value(path).filter(String.class::isInstance).map(String.class::cast);
  }

  private void inRoots(PreferencePath path, String value) {
    for (Path root : roots) {
      try {
        name(path, Optional.of(root.resolve(WrittenPath.read(value, root)).normalize()));
      } catch (InvalidPathException e) {
        return;
      }
    }
  }

  private Optional<Path> whole(String value) {
    try {
      Path path =
          value.equals("~")
              ? home
              : value.startsWith("~/")
                  ? home.resolve(value.substring(2))
                  : home.getFileSystem().getPath(value);
      return Optional.of(path.normalize());
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  private void name(PreferencePath path, Optional<Path> value) {
    if (value.filter(it -> it.startsWith(from)).isPresent()) {
      found.add(path.toString());
    }
  }

  @Override
  public String toString() {
    return "FileMentions[" + found.size() + "]";
  }
}
