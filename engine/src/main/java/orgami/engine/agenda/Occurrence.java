package orgami.engine.agenda;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.orgcore.text.Span;

/**
 * An entry on a day of the agenda, because of one timestamp. The same entry may be there several
 * times, also on the same day.
 *
 * @param day the day on which it is listed
 * @param span the timestamp with its brackets, both dates of a range, or the text of a log record
 * @param date the date of the timestamp, which is not {@code day} for a repeat or a reminder;
 *     digits that make no date give the date they overflow to. For an expression of the diary in a
 *     timestamp it is {@code day}. Nothing for a range, a log record and a line of the diary
 * @param time the time in the timestamp, else in the headline; nothing for a reminder that is not a
 *     habit
 * @param distance for a reminder, the number of days between {@code date} and today, positive; else
 *     0. Emacs shows it as {@code Sched. 3x}, {@code In 3 d.} and {@code 3 d. ago}
 * @param part which day of a range of several days it is
 * @param due for a reminder of a late date with a repeater, if today is one of its days: the repeat
 *     of today; else nothing
 * @param text for a line of the diary only, what Emacs shows instead of the headline, possibly
 *     empty
 * @param habit the graph of a habit, seen from today, if the entry is listed as one
 * @param urgency the number by which Org sorts the occurrences of a day that have the same time:
 *     the priority, corrected by how long the entry waits or how near its deadline is
 */
public record Occurrence(
    EntryInfo entry,
    LocalDate day,
    OccurrenceKind kind,
    Span span,
    Optional<LocalDate> date,
    Optional<TimeOfDay> time,
    int distance,
    Optional<RangePart> part,
    Optional<DueRepeat> due,
    Optional<String> text,
    Optional<HabitGraph> habit,
    long urgency) {

  /**
   * Returns the order of Emacs in a day, {@code org-agenda-sorting-strategy} by default: the habits
   * last, then by time of day, then the most urgent first. Equal occurrences stay in the order in
   * which they were found, so it must be used with a stable sort.
   *
   * @param untimedLast whether the occurrences without a time come after the others, and not before
   */
  public static Comparator<Occurrence> emacsOrder(boolean untimedLast) {
    int untimed = untimedLast ? Integer.MAX_VALUE : -1;
    return Comparator.comparing((Occurrence occurrence) -> occurrence.habit().isPresent())
        .thenComparingInt(
            occurrence -> occurrence.time().map(found -> found.start().toMinutes()).orElse(untimed))
        .thenComparing(Comparator.comparingLong(Occurrence::urgency).reversed());
  }

  /** Returns the file of the entry. With {@link #line} it names the entry from outside. */
  public Path path() {
    return entry.file().path();
  }

  /** Returns the line of the headline in the file, from 0. */
  public int line() {
    return entry.line();
  }

  /** Returns whether the day is a repeat of the date. A habit may be on today before its date. */
  public boolean isRepeat() {
    return !kind.isReminder()
        && date.filter(written -> habit.isPresent() ? written.isBefore(day) : !written.equals(day))
            .isPresent();
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Occurrence[day=" + day + ", kind=" + kind + ", span=" + span + "]";
  }
}
