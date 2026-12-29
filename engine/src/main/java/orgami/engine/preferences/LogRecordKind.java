package orgami.engine.preferences;

/** The records of the past that the agenda can show, as {@code org-agenda-log-mode-items}. */
public enum LogRecordKind implements PreferenceWord {
  /** {@code CLOSED: [date]}. */
  CLOSED("closed"),
  /** {@code CLOCK: [date]}, on the day when the clock was started. */
  CLOCK("clock"),
  /** {@code - State "DONE" from "TODO" [date]}, for a keyword of the file. */
  STATE("state");

  private final String word;

  LogRecordKind(String word) {
    this.word = word;
  }

  @Override
  public String word() {
    return word;
  }
}
