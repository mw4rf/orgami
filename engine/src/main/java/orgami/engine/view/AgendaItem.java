package orgami.engine.view;

import java.time.LocalDate;
import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.orgcore.timestamp.ClockTime;

/**
 * One line of the agenda: an entry on a day. The kinds and values are those of the dumps of Emacs
 * (oracle/README.md, "Format of the agenda").
 *
 * @param day the day on which it is listed
 * @param date the date written in the timestamp, which is not {@code day} for a reminder, a warning
 *     or a repeat
 * @param start the time of day, possibly after 24:00; nothing for the whole day
 * @param end the end of a time range
 */
public record AgendaItem(
    EntryInfo entry,
    LocalDate day,
    Kind kind,
    LocalDate date,
    Optional<ClockTime> start,
    Optional<ClockTime> end) {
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
    /** The date on which the entry was closed, when the log is asked for. */
    CLOSED
  }
}
