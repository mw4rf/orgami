package orgami.engine.reminders;

import java.util.List;
import orgami.engine.query.QueryError;

/**
 * The reminders of an interval. Immutable.
 *
 * @param problems the rules that give no reminder because their query is none
 */
public record ReminderSchedule(List<Reminder> reminders, List<BadRule> problems) {
  public ReminderSchedule {
    reminders = List.copyOf(reminders);
    problems = List.copyOf(problems);
  }

  /**
   * A rule whose query is none.
   *
   * @param rule its place in {@code Preferences.reminders}, from 0
   * @param error its positions are in the text of the query
   */
  public record BadRule(int rule, QueryError error) {}

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "ReminderSchedule[reminders=" + reminders.size() + ", problems=" + problems.size() + "]";
  }
}
