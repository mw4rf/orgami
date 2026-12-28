package orgami.orgcore.logbook;

import java.util.Optional;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.TimestampNode;

/**
 * A change of the planning line, such as {@code Rescheduled from "[2026-12-02 Wed]" on [2026-12-01
 * Tue 10:00]}.
 *
 * @param before the timestamp that was replaced or removed
 */
public record PlanningChange(
    Span span, Kind kind, TimestampNode before, TimestampNode at, Optional<Span> note)
    implements LogRecord {

  /** What changed. */
  public enum Kind {
    RESCHEDULED("Rescheduled from "),
    SCHEDULE_REMOVED("Not scheduled, was "),
    DEADLINE_CHANGED("New deadline from "),
    DEADLINE_REMOVED("Removed deadline, was ");

    private final String wording;

    Kind(String wording) {
      this.wording = wording;
    }

    /** Returns what Org writes before the old timestamp. */
    String wording() {
      return wording;
    }
  }
}
