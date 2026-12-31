package orgami.app.session;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import orgami.engine.preferences.ReminderPreferences;
import orgami.engine.reminders.Reminder;
import orgami.engine.reminders.ReminderSchedule.BadRule;

/**
 * The reminders that wait for the user. Immutable.
 *
 * @param due those that fell due and were not dismissed, the latest first; their entries are those
 *     of the files as they were read last
 * @param problems the rules that give no reminder because their query is not valid
 * @param quiet whether nothing is to be announced now, neither by the system nor by a banner
 */
public record ReminderState(List<Due> due, List<BadRule> problems, boolean quiet) {
  /** Without a rule, or as long as nothing is due. */
  public static final ReminderState NONE = new ReminderState(List.of(), List.of(), false);

  public ReminderState {
    due = List.copyOf(due);
    problems = List.copyOf(problems);
  }

  /**
   * A reminder that is due.
   *
   * @param rule the rule that raised it
   * @param missed whether it fell due while orgami was closed or the machine slept
   * @param again when it came back, if the user wanted to be reminded again
   */
  public record Due(
      Reminder reminder, ReminderPreferences rule, boolean missed, Optional<LocalDateTime> again) {
    /** Returns when it was to be announced the last time. */
    public LocalDateTime came() {
      return again.orElse(reminder.due());
    }

    /** Describes the time only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Due[" + reminder + ", missed=" + missed + "]";
    }
  }

  /** Describes the sizes only. */
  @Override
  public String toString() {
    return "ReminderState[due=" + due.size() + ", problems=" + problems.size() + "]";
  }
}
