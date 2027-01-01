package orgami.engine.notes;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WrittenPath;
import orgami.engine.operations.CreateDay;
import orgami.engine.operations.CreatePeriod;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Placeholders;

/**
 * Says what belongs to the journal: the notes of the days, the weeks, the months and the years,
 * whether they are files or headings of a date tree. What is under the heading of a day belongs to
 * the day, and not to the month and the year above it. Immutable and pure.
 */
public final class JournalNotes {
  /**
   * The note of a day or of a period.
   *
   * @param period nothing for a day
   * @param day the first one of a period
   */
  public record Of(Optional<NotePeriod> period, LocalDate day) {
    public Of {
      Objects.requireNonNull(period);
      Objects.requireNonNull(day);
    }
  }

  /** The path of the files of a period, with its words, and what every such path has. */
  private record Named(NotePeriod period, String path, Pattern pattern) {}

  private record Tree(NotePeriod period, Path file) {}

  private final DayNotes days;
  private final List<Path> dayTrees;
  private final List<Named> names = new ArrayList<>();
  private final List<Tree> trees = new ArrayList<>();

  private JournalNotes(NotePreferences preferences, Collection<Path> roots) {
    days = DayNotes.of(preferences, roots);
    NotePreferences.Daily daily = preferences.daily();
    dayTrees =
        daily.mode() == NotePreferences.DailyMode.DATETREE
            ? roots.stream()
                .flatMap(root -> DayNotes.tree(root, daily.datetreeFile()).stream())
                .toList()
            : List.of();
    for (NotePeriod period : NotePeriod.values()) {
      NotePreferences.Periodic wanted = preferences.of(period);
      switch (wanted.mode()) {
        case OFF -> {}
        case FILE ->
            Stream.concat(Stream.of(wanted.fileName()), wanted.alsoNamed().stream())
                .flatMap(name ->
                    roots.stream()
                        .flatMap(root -> DayNotes.path(root, wanted.directory(), name).stream()))
                .distinct()
                .forEach(path -> names.add(new Named(period, path, Placeholders.pattern(path))));
        case DATETREE ->
            roots.stream()
                .flatMap(root -> DayNotes.tree(root, wanted.datetreeFile()).stream())
                .forEach(file -> trees.add(new Tree(period, file)));
      }
    }
  }

  /**
   * @param roots the folders of the workspace, in the form of the paths of the index
   */
  public static JournalNotes of(NotePreferences preferences, Collection<Path> roots) {
    return new JournalNotes(preferences, roots);
  }

  /** Whether a file has a date tree with notes. */
  public boolean isTree(Path file) {
    return dayTrees.contains(file) || trees.stream().anyMatch(tree -> tree.file().equals(file));
  }

  /** Returns the note that a file is, by its name; nothing for a date tree. */
  public Optional<Of> file(Path file) {
    Optional<Of> day = days.dayOf(file).map(one -> new Of(Optional.empty(), one));
    if (day.isPresent() || names.isEmpty()) {
      return day;
    }
    String path = WrittenPath.of(file);
    return names.stream()
        .filter(name -> name.pattern().matcher(path).matches())
        .flatMap(name ->
            Placeholders.periodOf(name.path(), name.period(), path).stream()
                .map(start -> new Of(Optional.of(name.period()), start)))
        .findFirst();
  }

  /**
   * Returns the entries of a file that belong to a note, each with the nearest one above it. The
   * heading of a day or of a period in a date tree belongs to its own note.
   *
   * @return by the identity of the entries, those of this outline
   */
  public Map<EntryInfo, Of> entries(FileOutline file) {
    Map<EntryInfo, Of> found = new IdentityHashMap<>();
    List<EntryInfo> entries = file.entries();
    Path path = file.file().path();
    Optional<Of> whole = file(path);
    if (dayTrees.contains(path)) {
      CreateDay.all(file.file())
          .forEach((day, entry) -> found.put(entries.get(entry), new Of(Optional.empty(), day)));
    }
    for (Tree tree : trees) {
      if (tree.file().equals(path)) {
        CreatePeriod.all(file.file(), tree.period())
            .forEach((day, entry) ->
                found.putIfAbsent(entries.get(entry), new Of(Optional.of(tree.period()), day)));
      }
    }
    if (whole.isEmpty() && found.isEmpty()) {
      return found;
    }
    for (EntryInfo entry : entries) {
      // Those above come first in the text, and have theirs.
      if (!found.containsKey(entry)) {
        entry.parent().map(found::get).or(() -> whole).ifPresent(of -> found.put(entry, of));
      }
    }
    return found;
  }

  /** Describes the sizes only. */
  @Override
  public String toString() {
    return "JournalNotes[names=" + names.size() + ", trees=" + trees.size() + "]";
  }
}
