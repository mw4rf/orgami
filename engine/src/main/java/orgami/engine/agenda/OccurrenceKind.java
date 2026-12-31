package orgami.engine.agenda;

import orgami.engine.preferences.LogRecordKind;

/** Why an entry is listed on a day. */
public enum OccurrenceKind {
  /** The date of {@code SCHEDULED}, or a repeat of it after today. */
  SCHEDULED,
  /** Today, for an open entry scheduled earlier. */
  SCHEDULED_REMINDER,
  /** The date of {@code DEADLINE}, or a repeat of it after today. */
  DEADLINE,
  /** Today, for an open entry whose deadline comes within its warning period. */
  DEADLINE_WARNING,
  /** Today, for an open entry whose deadline has passed. */
  DEADLINE_OVERDUE,
  /** A day of a range {@code <date>--<date>}. */
  RANGE,
  /** The date of an active timestamp of the title or the body, or a repeat of it. */
  TIMESTAMP,
  /**
   * The date of an inactive timestamp, or a day of a range that starts with one, if the preferences
   * ask for them. Emacs calls them as the active ones, and puts a bracket before the line. Only a
   * timestamp has a date.
   */
  INACTIVE,
  /** Log mode: {@link LogRecordKind#CLOSED}. */
  CLOSED,
  /** Log mode: {@link LogRecordKind#CLOCK}. */
  CLOCK,
  /** Log mode: {@link LogRecordKind#STATE}. */
  STATE,
  /** A day of a line {@code %%(…)}, an expression of the diary followed by a text. */
  SEXP;

  /** Returns whether it is there today only, because of a date that is not today. */
  public boolean isReminder() {
    return this == SCHEDULED_REMINDER || this == DEADLINE_WARNING || this == DEADLINE_OVERDUE;
  }
}
