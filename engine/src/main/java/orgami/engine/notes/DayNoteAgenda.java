package orgami.engine.notes;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.LogRecordKind;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;

/**
 * An agenda with the tasks of the notes of the days: {@code notes.daily.tasks = "show"}, which Org
 * does not have. An open entry of the note of a day that is not planned is listed on this day, as
 * an {@link AgendaItem.Kind#NOTE} after what the other agenda has for it, or before what has a time
 * if this is where the preferences want what has none, unless this agenda has the entry there
 * already for a timestamp. Nothing is written.
 *
 * <p>Immutable. It keeps the tasks of each file, so that after a change only the files that changed
 * are examined again.
 */
public final class DayNoteAgenda implements AgendaSource {
  private final AgendaSource others;
  private final DayNotes notes;
  private final boolean untimedLast;
  private final Map<Path, Known> files;

  /** What is known of a file as it was at a moment. */
  private record Known(FileOutline file, List<DayNotes.Task> tasks) {}

  private DayNoteAgenda(
      AgendaSource others, DayNotes notes, boolean untimedLast, Map<Path, Known> files) {
    this.others = Objects.requireNonNull(others);
    this.notes = Objects.requireNonNull(notes);
    this.untimedLast = untimedLast;
    this.files = files;
  }

  /**
   * @param untimedLast as {@link orgami.engine.preferences.AgendaPreferences#untimedLast}
   */
  public static DayNoteAgenda of(
      AgendaSource others, DayNotes notes, boolean untimedLast, Collection<FileOutline> files) {
    return new DayNoteAgenda(others, notes, untimedLast, Map.of()).update(others, files);
  }

  /** Returns the agenda of another state of the files, examining only the outlines that are new. */
  public DayNoteAgenda update(AgendaSource another, Collection<FileOutline> outlines) {
    Map<Path, Known> updated = new HashMap<>();
    outlines.forEach(
        outline -> updated.put(outline.file().path(), new Known(outline, tasks(outline))));
    return new DayNoteAgenda(another, notes, untimedLast, updated);
  }

  private List<DayNotes.Task> tasks(FileOutline outline) {
    Known known = files.get(outline.file().path());
    return known != null && known.file() == outline ? known.tasks() : notes.tasks(outline);
  }

  @Override
  public List<AgendaItem> items(
      List<FileOutline> outlines, LocalDate first, LocalDate last, LocalDate today) {
    List<AgendaItem> items = others.items(outlines, first, last, today);
    Map<LocalDate, List<EntryInfo>> tasks = new TreeMap<>();
    for (FileOutline outline : outlines) {
      for (DayNotes.Task task : tasks(outline)) {
        if (!task.day().isBefore(first) && !task.day().isAfter(last) && task.isOnItsDay()) {
          tasks.computeIfAbsent(task.day(), _ -> new ArrayList<>()).add(task.entry());
        }
      }
    }
    if (tasks.isEmpty()) {
      return items;
    }
    Map<LocalDate, List<AgendaItem>> days = new TreeMap<>();
    List<AgendaItem> without = new ArrayList<>();
    for (AgendaItem item : items) {
      item.day()
          .map(day -> days.computeIfAbsent(day, _ -> new ArrayList<>()))
          .orElse(without)
          .add(item);
    }
    tasks.forEach((day, entries) -> {
      List<AgendaItem> there = days.computeIfAbsent(day, _ -> new ArrayList<>());
      Set<EntryInfo> dated = new HashSet<>();
      there.stream()
          .filter(item ->
              switch (item.kind()) {
                case TIMESTAMP, RANGE, INACTIVE -> true;
                default -> false;
              })
          .forEach(item -> dated.add(item.entry()));
      there.addAll(
          untimedLast ? there.size() : timed(there),
          entries.stream()
              .filter(entry -> !dated.contains(entry))
              .map(entry -> item(entry, day))
              .toList());
    });
    List<AgendaItem> all = new ArrayList<>();
    days.values().forEach(all::addAll);
    all.addAll(without);
    return all;
  }

  /** Returns the place of the first item with a time, or of the habits, which are always last. */
  private static int timed(List<AgendaItem> items) {
    int place = 0;
    while (place < items.size()
        && items.get(place).time().isEmpty()
        && items.get(place).habit().isEmpty()) {
      place++;
    }
    return place;
  }

  private static AgendaItem item(EntryInfo entry, LocalDate day) {
    return new AgendaItem(
        entry,
        Optional.of(day),
        AgendaItem.Kind.NOTE,
        Optional.empty(),
        entry.entry().headline().span(),
        Optional.empty(),
        Optional.empty(),
        false,
        Optional.empty(),
        0,
        Optional.empty(),
        Optional.empty());
  }

  /** {@inheritDoc} No file is examined again. */
  @Override
  public DayNoteAgenda withLog(Set<LogRecordKind> kinds) {
    return new DayNoteAgenda(others.withLog(kinds), notes, untimedLast, files);
  }

  /** {@inheritDoc} No file is examined again. */
  @Override
  public DayNoteAgenda withHabitsOnEveryDay() {
    return new DayNoteAgenda(others.withHabitsOnEveryDay(), notes, untimedLast, files);
  }

  /** {@inheritDoc} No file is examined again. */
  @Override
  public DayNoteAgenda withEveryRepeat() {
    return new DayNoteAgenda(others.withEveryRepeat(), notes, untimedLast, files);
  }

  /** {@inheritDoc} No file is examined again. */
  @Override
  public DayNoteAgenda withScheduledBesideDeadline() {
    return new DayNoteAgenda(others.withScheduledBesideDeadline(), notes, untimedLast, files);
  }

  /** {@inheritDoc} No file is examined again. */
  @Override
  public DayNoteAgenda withoutInactive() {
    return new DayNoteAgenda(others.withoutInactive(), notes, untimedLast, files);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "DayNoteAgenda[files=" + files.size() + "]";
  }
}
