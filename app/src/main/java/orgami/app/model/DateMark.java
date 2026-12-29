package orgami.app.model;

import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * A date of a row, ready to be shown.
 *
 * @param text short, relative to today; the time only under the title of its day
 * @param description the whole of it, for a screen reader
 * @param stamp where the timestamp is that the user can change here, from the start of the entry;
 *     nothing for a planned date, which is found by its kind, and for a record
 */
public record DateMark(
    Kind kind, Tone tone, String text, String description, Optional<Span> stamp) {
  /** Makes a date that is no timestamp of the title or the body. */
  public DateMark(Kind kind, Tone tone, String text, String description) {
    this(kind, tone, text, description, Optional.empty());
  }

  /** Says the whole of it, and what is shown unless that is in it. */
  public String spoken() {
    return description.contains(text) ? description : description + ", " + text;
  }

  /** Which date it is. Each kind has its place in a row. */
  public enum Kind {
    SCHEDULED,
    DEADLINE,
    /** When the entry was closed. */
    CLOSED,
    /** A plain timestamp, a day of a range, a clocked time, a change of state. */
    OTHER
  }

  /** How urgent it is. */
  public enum Tone {
    NORMAL,
    /** A deadline within its warning period. */
    SOON,
    /** Scheduled earlier and not done. */
    LATE,
    /** A deadline that is past. */
    OVERDUE
  }
}
