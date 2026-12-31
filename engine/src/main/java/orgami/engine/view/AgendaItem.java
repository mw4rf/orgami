package orgami.engine.view;

import java.time.LocalDate;
import java.util.Optional;
import orgami.engine.agenda.DueRepeat;
import orgami.engine.agenda.HabitGraph;
import orgami.engine.agenda.RangePart;
import orgami.engine.agenda.TimeOfDay;
import orgami.engine.index.EntryInfo;
import orgami.orgcore.text.Span;

/**
 * One line of the agenda: an entry on a day, because of one date of the entry. The kinds and values
 * are those of the dumps of Emacs (oracle/README.md, "Format of the agenda").
 *
 * @param day the day on which it is listed; nothing for {@link Kind#DIARY} only
 * @param habit the graph of a habit, seen from today, if the entry is listed as one. Such an item
 *     may be on today before its date, if the preferences ask for every habit
 * @param span the text that is the reason: a timestamp with its brackets, both dates of a range, a
 *     log record or an expression of the diary, with the rest of the line for {@link Kind#SEXP};
 *     the headline for {@link Kind#NOTE}
 * @param text for {@link Kind#SEXP} only, what Emacs shows instead of the title, possibly empty
 * @param date the date written in the timestamp, which is not {@code day} for a reminder or a
 *     repeat; nothing for a range, a log record, a task of a note and a line of the diary
 * @param repeat whether {@code day} is a repeat of {@code date}
 * @param time the time of day, with its end if it has one; nothing for the whole day and for a
 *     reminder
 * @param distance for a reminder, the days between {@code date} and today, positive; else 0. Emacs
 *     shows it as {@code Sched. 3x}, {@code In 3 d.} and {@code 3 d. ago}
 * @param part which day of a range of several days it is, shown as {@code (2/3)}
 * @param due for a reminder of a late date with a repeater, if today is one of its days: the repeat
 *     of today; else nothing
 */
// The habit is not the last one: with that signature, the JVM (25.0.4) takes the constructor for
// another method in the AOT cache, and the application starts with a warning.
public record AgendaItem(
    EntryInfo entry,
    Optional<LocalDate> day,
    Kind kind,
    Optional<HabitGraph> habit,
    Span span,
    Optional<String> text,
    Optional<LocalDate> date,
    boolean repeat,
    Optional<TimeOfDay> time,
    int distance,
    Optional<RangePart> part,
    Optional<DueRepeat> due) {
  /** Why it is listed. */
  public enum Kind {
    SCHEDULED,
    /** On today: scheduled earlier and not done. */
    SCHEDULED_REMINDER,
    DEADLINE,
    /** On today: the deadline comes within its warning period. */
    DEADLINE_WARNING,
    /** On today: the deadline is past and the entry not done. */
    DEADLINE_OVERDUE,
    /** An active timestamp that is not in the planning line. */
    TIMESTAMP,
    /** A day of a range of dates. */
    RANGE,
    /**
     * An inactive timestamp, or a day of a range that starts with one, with {@code
     * agenda.inactive_timestamps}: Emacs lists it as an active one, after a bracket. A timestamp
     * has a {@code date}, a range has none. It is a record more than a plan: nothing announces it.
     */
    INACTIVE,
    /** Log mode: the entry was closed. */
    CLOSED,
    /** Log mode: a clock was started. */
    CLOCK,
    /** Log mode: the entry changed its keyword. */
    STATE,
    /** A day of a line {@code %%(…)}: an expression of the diary that is read, and a text. */
    SEXP,
    /**
     * Emacs has no such line: an open task without planning date in the note of the day, with
     * {@code notes.daily.tasks = "show"}.
     */
    NOTE,
    /**
     * An expression {@code %%(…)} that is not read, of which only Emacs knows the days. It is
     * listed whatever the period, so that the entry is not missed.
     */
    DIARY
  }

  /**
   * Returns whether the day comes from an expression of the diary, read or not. There is no date to
   * change then, and no reminder.
   */
  public boolean isComputed() {
    return switch (kind) {
      case SEXP, DIARY -> true;
      case SCHEDULED, DEADLINE, TIMESTAMP ->
          entry.file().document().source().text().startsWith("<%%(", span.start());
      case SCHEDULED_REMINDER,
          DEADLINE_WARNING,
          DEADLINE_OVERDUE,
          RANGE,
          INACTIVE,
          CLOSED,
          CLOCK,
          STATE,
          NOTE ->
          false;
    };
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "AgendaItem[day=" + day + ", kind=" + kind + ", span=" + span + "]";
  }
}
