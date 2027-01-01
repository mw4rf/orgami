package orgami.engine.notes;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WrittenPath;
import orgami.engine.operations.CreateDay;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Placeholders;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * Says to the note of which day an entry belongs: the reverse of {@link NoteWriter#daily}. The note
 * of a day is every file that has one of the names of the day, or what is under the heading of the
 * day in a date tree; that heading is the note, and does not belong to it. Immutable and pure.
 *
 * <p>A name without a year, a month and a day is that of several days, and belongs to none.
 */
public final class DayNotes {
  /** Where a title has a date, as the headings of a date tree. */
  private static final Pattern DATE = Pattern.compile("([12][0-9]{3})-([01][0-9])-([0-3][0-9]) ");

  /**
   * The path of a file for each day.
   *
   * @param path with the words for a day
   * @param pattern what every such path has: a file is asked for its day after that only
   */
  private record Name(String path, Pattern pattern) {}

  private final List<Name> names;

  private final List<Path> trees;

  private DayNotes(List<Name> names, List<Path> trees) {
    this.names = names;
    this.trees = trees;
  }

  /**
   * @param roots the folders of the workspace, in the form of the paths of the index
   */
  public static DayNotes of(NotePreferences preferences, Collection<Path> roots) {
    NotePreferences.Daily daily = preferences.daily();
    return switch (daily.mode()) {
      case OFF -> new DayNotes(List.of(), List.of());
      case FILE_PER_DAY ->
          new DayNotes(
              Stream.concat(Stream.of(daily.fileName()), daily.alsoNamed().stream())
                  .flatMap(name ->
                      roots.stream().flatMap(root -> path(root, daily.directory(), name).stream()))
                  .distinct()
                  .map(path -> new Name(path, Placeholders.pattern(path)))
                  .toList(),
              List.of());
      case DATETREE ->
          new DayNotes(
              List.of(),
              roots.stream().flatMap(root -> tree(root, daily.datetreeFile()).stream()).toList());
    };
  }

  /**
   * The braces of the folders are no words: they are doubled, which changes no name into another.
   */
  static Optional<String> path(Path root, String directory, String name) {
    try {
      String folder = root.resolve(directory).toString().replace("{", "{{").replace("}", "}}");
      Path path = root.getFileSystem().getPath(folder).resolve(name).normalize();
      return Optional.of(WrittenPath.of(path));
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  static Optional<Path> tree(Path root, String name) {
    try {
      return Optional.of(root.resolve(name).normalize());
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  /** Returns the day of the note that an entry belongs to. */
  public Optional<LocalDate> dayOf(OrgFile file, int entry) {
    return trees.contains(file.path()) ? above(file, entry, false) : ofName(file.path());
  }

  /** Returns the day of the note that an entry would belong to if it were put under another one. */
  public Optional<LocalDate> dayUnder(OrgFile file, int entry) {
    return trees.contains(file.path()) ? above(file, entry, true) : ofName(file.path());
  }

  /** Returns the day that a file is the note of, by its name; nothing for a date tree. */
  public Optional<LocalDate> dayOf(Path file) {
    return ofName(file);
  }

  /** Returns the day whose heading in a date tree an entry is; nothing for any other entry. */
  public Optional<LocalDate> dayAt(EntryInfo entry) {
    OrgFile file = entry.file();
    return dayTitled(file.path(), entry.title())
        .filter(day -> {
          OptionalInt found = CreateDay.find(file, day);
          return found.isPresent()
              && file.document().allEntries().get(found.getAsInt()) == entry.entry();
        });
  }

  /** Returns the day that a title in a date tree has; nothing for a title of another file. */
  public Optional<LocalDate> dayTitled(Path file, String title) {
    return trees.contains(file) ? dateIn(title.strip() + " ") : Optional.empty();
  }

  private Optional<LocalDate> ofName(Path file) {
    if (names.isEmpty()) {
      return Optional.empty();
    }
    String path = WrittenPath.of(file);
    return names.stream()
        .filter(name -> name.pattern().matcher(path).matches())
        .flatMap(name -> Placeholders.dayOf(name.path(), path).stream())
        .findFirst();
  }

  private static Optional<LocalDate> above(OrgFile file, int entry, boolean itself) {
    List<Entry> entries = file.document().allEntries();
    SourceText source = file.document().source();
    int level = entries.get(entry).level() + (itself ? 1 : 0);
    for (int i = entry; i >= 0; i--) {
      Entry one = entries.get(i);
      if (one.level() < level) {
        level = one.level();
        int heading = i;
        Optional<LocalDate> day =
            one.headline()
                .title()
                .flatMap(title -> dateIn(source.text(title)))
                .filter(found -> isHeading(file, found, heading));
        if (day.isPresent()) {
          return day;
        }
      }
    }
    return Optional.empty();
  }

  /** Whether the date tree of a file has a day at a heading. */
  private static boolean isHeading(OrgFile file, LocalDate day, int entry) {
    return CreateDay.find(file, day).equals(OptionalInt.of(entry));
  }

  private static Optional<LocalDate> dateIn(String title) {
    Matcher date = DATE.matcher(title);
    if (!date.find()) {
      return Optional.empty();
    }
    try {
      return Optional.of(
          LocalDate.of(
              Integer.parseInt(date.group(1)),
              Integer.parseInt(date.group(2)),
              Integer.parseInt(date.group(3))));
    } catch (DateTimeException e) {
      return Optional.empty();
    }
  }

  /** Whether an entry is scheduled or has a deadline, whatever is written there. */
  public static boolean isPlanned(Entry entry) {
    return entry.planning().stream()
        .flatMap(line -> line.pairs().stream())
        .anyMatch(pair -> pair.keyword() != PlanningKeyword.CLOSED);
  }

  /**
   * An open entry without planning date that may belong to the note of a day.
   *
   * @param heading in a date tree, the entry above it that looks like the heading of the day: only
   *     {@link #isOnItsDay} tells whether it is
   */
  public record Task(EntryInfo entry, LocalDate day, Optional<EntryInfo> heading) {
    public Task {
      Objects.requireNonNull(entry);
      Objects.requireNonNull(day);
      Objects.requireNonNull(heading);
    }

    /** Looks through the file: to be asked for the days that are wanted only. */
    public boolean isOnItsDay() {
      if (heading.isEmpty()) {
        return true;
      }
      OptionalInt found = CreateDay.find(entry.file(), day);
      return found.isPresent()
          && entry.file().document().allEntries().get(found.getAsInt()) == heading.get().entry();
    }

    /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Task[day=" + day + ", entry=" + entry + "]";
    }
  }

  /** Returns the tasks of a file, in the order of the text. */
  public List<Task> tasks(FileOutline file) {
    boolean tree = trees.contains(file.file().path());
    Optional<LocalDate> day = tree ? Optional.empty() : ofName(file.file().path());
    if (!tree && day.isEmpty()) {
      return List.of();
    }
    List<Task> tasks = new ArrayList<>();
    for (EntryInfo entry : file.entries()) {
      if (entry.hidden()
          || entry.state().filter(EntryInfo.State.ACTIVE::equals).isEmpty()
          || isPlanned(entry.entry())) {
        continue;
      }
      day.ifPresent(one -> tasks.add(new Task(entry, one, Optional.empty())));
      if (tree) {
        for (Optional<EntryInfo> at = entry.parent(); at.isPresent(); at = at.get().parent()) {
          Optional<EntryInfo> heading = at;
          dateIn(at.get().title()).ifPresent(one -> tasks.add(new Task(entry, one, heading)));
        }
      }
    }
    return List.copyOf(tasks);
  }

  /** Describes the sizes only. */
  @Override
  public String toString() {
    return "DayNotes[names=" + names.size() + ", trees=" + trees.size() + "]";
  }
}
