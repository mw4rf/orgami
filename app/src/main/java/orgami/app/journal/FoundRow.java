package orgami.app.journal;

import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.notes.JournalNotes;
import orgami.orgcore.timestamp.ClockTime;

/**
 * One result of a search: an entry, or a file by itself. Immutable.
 *
 * @param file the file, which has the entry if there is one
 * @param entry empty for a file
 * @param group what it is listed under
 * @param time the time of day of the date that it is listed under
 * @param journal the note of the journal that it is or that it is in
 * @param kinds those that show it; {@link SearchKind#ALL} is said too
 */
public record FoundRow(
    FileOutline file,
    Optional<EntryInfo> entry,
    Group group,
    Optional<ClockTime> time,
    Sign sign,
    Optional<JournalNotes.Of> journal,
    Set<SearchKind> kinds) {
  /** What the results are listed under, in the order of the page. */
  public sealed interface Group {}

  public record Day(LocalDate date) implements Group {}

  public record Undated() implements Group {}

  public record Notes() implements Group {}

  /** The sign at the start of a line. */
  public enum Sign {
    /** Its date is a deadline. */
    DEADLINE,
    TASK,
    TASK_DONE,
    /** It has a date and no state. */
    DATE,
    HEADING,
    FILE
  }

  public FoundRow {
    kinds = Set.copyOf(kinds);
  }

  /** Returns the day that it is listed under. */
  public Optional<LocalDate> day() {
    return group instanceof Day(LocalDate date) ? Optional.of(date) : Optional.empty();
  }

  /** Describes the kind only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "FoundRow[" + sign + "]";
  }
}
