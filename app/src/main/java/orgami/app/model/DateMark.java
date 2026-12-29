package orgami.app.model;

/**
 * A date of a row, ready to be shown.
 *
 * @param text short, relative to today; the time only under the title of its day
 * @param description the whole of it, for a screen reader
 */
public record DateMark(Kind kind, Tone tone, String text, String description) {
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
