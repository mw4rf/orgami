package orgami.engine.journal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.notes.DayNotes;
import orgami.engine.preferences.NotePreferences;

/**
 * The tasks that were left open in the notes of the days before today.
 *
 * <p>An entry is one of them if all of this holds:
 *
 * <ul>
 *   <li>it is in the note of one of the days asked for, by {@link DayNotes}: in any file that has a
 *       name of the day, or under the heading of the day in the date tree. That heading is the note
 *       itself, and is none of them;
 *   <li>it has a keyword that is not a done one;
 *   <li>its planning line has neither {@code SCHEDULED} nor {@code DEADLINE}, whatever is written
 *       there. A timestamp elsewhere, in its title or its text, does not plan it;
 *   <li>Org's agenda would not leave it out: neither it nor an entry above it is archived or
 *       commented out;
 *   <li>no entry above it is one of them: it goes with that one.
 * </ul>
 *
 * <p>An entry under one that is done, planned or no task is one of them by itself.
 */
public final class EarlierNotes {
  /**
   * A task of an earlier note.
   *
   * @param day that of the note
   */
  public record OpenTask(EntryInfo entry, LocalDate day) {
    public OpenTask {
      Objects.requireNonNull(entry);
      Objects.requireNonNull(day);
    }

    /** Describes the day only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "OpenTask[day=" + day + "]";
    }
  }

  private EarlierNotes() {}

  /**
   * Returns the tasks of the days before today, the oldest day first; those of one day in the order
   * of the files, then of the text. Today and the days to come have none. Pure: nothing is read but
   * the outlines.
   *
   * @param roots the folders of the workspace, in the form of the paths of the outlines
   * @param days how many days before today are looked at, at least one
   */
  public static List<OpenTask> of(
      NotePreferences preferences,
      Collection<Path> roots,
      Collection<FileOutline> files,
      LocalDate today,
      int days) {
    if (days < 1) {
      throw new IllegalArgumentException("no day");
    }
    LocalDate first = today.minusDays(days);
    DayNotes notes = DayNotes.of(preferences, roots);
    Map<EntryInfo, Boolean> headings = new IdentityHashMap<>();
    Set<EntryInfo> listed = Collections.newSetFromMap(new IdentityHashMap<>());
    List<OpenTask> tasks = new ArrayList<>();
    for (FileOutline file : files) {
      for (DayNotes.Task task : notes.tasks(file)) {
        // A container comes before what it contains.
        if (!task.day().isBefore(first)
            && task.day().isBefore(today)
            && !isIn(task.entry(), listed)
            && task.heading()
                .map(heading -> headings.computeIfAbsent(heading, _ -> task.isOnItsDay()))
                .orElse(true)) {
          listed.add(task.entry());
          tasks.add(new OpenTask(task.entry(), task.day()));
        }
      }
    }
    tasks.sort(Comparator.comparing(OpenTask::day));
    return List.copyOf(tasks);
  }

  /** Whether an entry is one of some, or in one of them. */
  private static boolean isIn(EntryInfo entry, Set<EntryInfo> containers) {
    for (Optional<EntryInfo> at = Optional.of(entry); at.isPresent(); at = at.get().parent()) {
      if (containers.contains(at.get())) {
        return true;
      }
    }
    return false;
  }
}
