package orgami.engine.agenda;

/** The records that log mode shows, as {@code org-agenda-log-mode-items}. */
public enum LogRecordKind {
  /** {@code CLOSED: [date]}. */
  CLOSED,
  /** {@code CLOCK: [date]}, on the day when the clock was started. */
  CLOCK,
  /** {@code - State "DONE" from "TODO" [date]}, for a keyword of the file. */
  STATE
}
