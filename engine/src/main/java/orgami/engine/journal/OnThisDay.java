package orgami.engine.journal;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.DayNotes;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Preferences;

/**
 * The notes of the same month and day of earlier years (plan/UI.md §3, "Under the note"), the last
 * year first. Immutable. What they begin with is for whoever shows them to read.
 *
 * <p>The years are those of the notes that there are, so none is asked for in vain and the oldest
 * note is the limit. 29 February has the notes of leap years only, and no other day has them.
 */
public record OnThisDay(List<Past> notes) {
  public static final OnThisDay NONE = new OnThisDay(List.of());

  public OnThisDay {
    notes = List.copyOf(notes);
  }

  /**
   * The note of the same day of another year.
   *
   * @param note a file or a heading, never one that is missing
   */
  public record Past(LocalDate day, DailyNote note) {
    public Past {
      Objects.requireNonNull(day);
      if (!(note instanceof DailyNote.InFile || note instanceof DailyNote.AtHeading)) {
        throw new IllegalArgumentException("no note");
      }
    }

    public int year() {
      return day.getYear();
    }

    /** Returns the file that has it. */
    public Path file() {
      return switch (note) {
        case DailyNote.InFile(Path file) -> file;
        case DailyNote.AtHeading(EntryInfo heading) -> heading.file().path();
        case DailyNote.Missing _, DailyNote.Refused _ -> throw new IllegalStateException();
      };
    }
  }

  /**
   * Finds the notes; none if {@code ui.journal.on_this_day} is false. The names of all the files
   * are read: not for the thread of the interface.
   *
   * @param roots the folders of the workspace, in the form of the paths of the index
   * @param writer made with the same preferences
   * @param dropped asked between two steps; what is returned after it said yes means nothing
   */
  public static OnThisDay of(
      WorkspaceIndex index,
      List<Path> roots,
      NoteWriter writer,
      LocalDate day,
      Preferences preferences,
      BooleanSupplier dropped) {
    if (!preferences.ui().journal().onThisDay() || roots.isEmpty()) {
      return NONE;
    }
    List<Past> found = new ArrayList<>();
    TreeSet<LocalDate> days = candidates(index, roots, MonthDay.from(day), preferences.notes());
    for (LocalDate other : days.headSet(day, false).descendingSet()) {
      if (dropped.getAsBoolean()) {
        return NONE;
      }
      writer
          .daily(index, roots, other)
          .filter(note -> note instanceof DailyNote.InFile || note instanceof DailyNote.AtHeading)
          .ifPresent(note -> found.add(new Past(other, note)));
    }
    return new OnThisDay(found);
  }

  /** Returns the days that seem to have a note, by the names of the files or the headings. */
  private static TreeSet<LocalDate> candidates(
      WorkspaceIndex index, List<Path> roots, MonthDay wanted, NotePreferences notes) {
    TreeSet<LocalDate> days = new TreeSet<>();
    switch (notes.daily().mode()) {
      case OFF -> {}
      case FILE_PER_DAY -> {
        DayNotes names = DayNotes.of(notes, roots);
        for (FileIndex file : index.files()) {
          names
              .dayOf(file.outline().file().path())
              .filter(day -> MonthDay.from(day).equals(wanted))
              .ifPresent(days::add);
        }
      }
      case DATETREE -> {
        // As the headings of a date tree: 2027-02-03 Wednesday.
        Pattern heading =
            Pattern.compile(
                "([0-9]{4})-%02d-%02d(?![0-9]).*"
                    .formatted(wanted.getMonthValue(), wanted.getDayOfMonth()),
                Pattern.DOTALL);
        for (Path root : roots) {
          Optional<FileIndex> tree = tree(index, root, notes.daily().datetreeFile());
          for (EntryInfo entry : tree.map(file -> file.outline().entries()).orElse(List.of())) {
            Matcher title = heading.matcher(entry.title());
            if (title.matches()) {
              int year = Integer.parseInt(title.group(1));
              if (wanted.isValidYear(year)) {
                days.add(wanted.atYear(year));
              }
            }
          }
        }
      }
    }
    return days;
  }

  private static Optional<FileIndex> tree(WorkspaceIndex index, Path root, String name) {
    try {
      return index.file(root.resolve(name).normalize());
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  /** Describes the size only: a path may have words of the user (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "OnThisDay[notes=" + notes.size() + "]";
  }
}
