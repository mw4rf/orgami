package orgami.engine.view;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import orgami.engine.agenda.Agenda;
import orgami.engine.agenda.AgendaDay;
import orgami.engine.agenda.AgendaFile;
import orgami.engine.agenda.AgendaPeriod;
import orgami.engine.agenda.Occurrence;
import orgami.engine.agenda.OccurrenceKind;
import orgami.engine.agenda.UnevaluatedDate;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.AgendaPreferences.FutureRepeats;
import orgami.engine.preferences.AgendaPreferences.ScheduledBesideDeadline;
import orgami.engine.preferences.HabitPreferences;
import orgami.engine.preferences.LogRecordKind;

/**
 * The agenda of Emacs as the source of the views. Immutable. It keeps the dates of each file, so
 * that after a change only the files that changed are examined again.
 */
public final class WorkspaceAgenda implements AgendaSource {
  private final AgendaPreferences preferences;
  private final Map<Path, AgendaFile> files;

  private WorkspaceAgenda(AgendaPreferences preferences, Map<Path, AgendaFile> files) {
    this.preferences = preferences;
    this.files = files;
  }

  public static WorkspaceAgenda of(Collection<FileOutline> files, AgendaPreferences preferences) {
    return new WorkspaceAgenda(preferences, Map.of()).update(files);
  }

  /** Returns the agenda of another state of the files, examining only the outlines that are new. */
  public WorkspaceAgenda update(Collection<FileOutline> outlines) {
    Map<Path, AgendaFile> updated = new HashMap<>();
    outlines.forEach(outline -> updated.put(outline.file().path(), dates(outline)));
    return new WorkspaceAgenda(preferences, updated);
  }

  /**
   * {@inheritDoc}
   *
   * <p>The expressions of the diary that are not read come after the last day. A file that this
   * object was not made with is examined at each call.
   */
  @Override
  public List<AgendaItem> items(
      List<FileOutline> outlines, LocalDate first, LocalDate last, LocalDate today) {
    Agenda agenda =
        Agenda.of(
            outlines.stream().map(this::dates).toList(),
            AgendaPeriod.between(first, last),
            today,
            preferences);
    List<AgendaItem> items = new ArrayList<>();
    for (AgendaDay day : agenda.days()) {
      day.occurrences().forEach(occurrence -> items.add(item(occurrence)));
    }
    agenda.unevaluated().forEach(date -> items.add(item(date)));
    return items;
  }

  /** {@inheritDoc} No file is examined again. */
  @Override
  public WorkspaceAgenda withLog(Set<LogRecordKind> kinds) {
    return new WorkspaceAgenda(preferences.withLogMode(kinds), files);
  }

  /** {@inheritDoc} No file is examined again. */
  @Override
  public WorkspaceAgenda withHabitsOnEveryDay() {
    HabitPreferences habit = preferences.habit();
    return new WorkspaceAgenda(
        preferences.withHabit(
            new HabitPreferences(
                habit.precedingDays(), habit.followingDays(), false, false, habit.pastDays())),
        files);
  }

  /** {@inheritDoc} No file is examined again. */
  @Override
  public WorkspaceAgenda withEveryRepeat() {
    return new WorkspaceAgenda(preferences.withFutureRepeats(FutureRepeats.ALL), files);
  }

  /** {@inheritDoc} No file is examined again. */
  @Override
  public WorkspaceAgenda withScheduledBesideDeadline() {
    return new WorkspaceAgenda(
        preferences.withScheduledBesideDeadline(ScheduledBesideDeadline.SHOWN), files);
  }

  /** {@inheritDoc} No file is examined again. */
  @Override
  public WorkspaceAgenda withoutInactive() {
    return new WorkspaceAgenda(preferences.withInactiveTimestamps(false), files);
  }

  /** Returns what is kept for an outline, if it is the same one. */
  AgendaFile dates(FileOutline outline) {
    AgendaFile known = files.get(outline.file().path());
    return known != null && known.outline() == outline
        ? known
        : AgendaFile.of(outline, preferences);
  }

  private static AgendaItem item(Occurrence occurrence) {
    return new AgendaItem(
        occurrence.entry(),
        Optional.of(occurrence.day()),
        kind(occurrence.kind()),
        occurrence.habit(),
        occurrence.span(),
        occurrence.text(),
        occurrence.date(),
        occurrence.isRepeat(),
        // Of a habit too, a reminder is no appointment.
        occurrence.kind().isReminder() ? Optional.empty() : occurrence.time(),
        occurrence.distance(),
        occurrence.part(),
        occurrence.due());
  }

  private static AgendaItem item(UnevaluatedDate date) {
    return new AgendaItem(
        date.entry(),
        Optional.empty(),
        AgendaItem.Kind.DIARY,
        Optional.empty(),
        date.span(),
        Optional.empty(),
        Optional.empty(),
        false,
        Optional.empty(),
        0,
        Optional.empty(),
        Optional.empty());
  }

  private static AgendaItem.Kind kind(OccurrenceKind kind) {
    return switch (kind) {
      case SCHEDULED -> AgendaItem.Kind.SCHEDULED;
      case SCHEDULED_REMINDER -> AgendaItem.Kind.SCHEDULED_REMINDER;
      case DEADLINE -> AgendaItem.Kind.DEADLINE;
      case DEADLINE_WARNING -> AgendaItem.Kind.DEADLINE_WARNING;
      case DEADLINE_OVERDUE -> AgendaItem.Kind.DEADLINE_OVERDUE;
      case RANGE -> AgendaItem.Kind.RANGE;
      case TIMESTAMP -> AgendaItem.Kind.TIMESTAMP;
      case INACTIVE -> AgendaItem.Kind.INACTIVE;
      case CLOSED -> AgendaItem.Kind.CLOSED;
      case CLOCK -> AgendaItem.Kind.CLOCK;
      case STATE -> AgendaItem.Kind.STATE;
      case SEXP -> AgendaItem.Kind.SEXP;
    };
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "WorkspaceAgenda[files=" + files.size() + "]";
  }
}
