package orgami.engine.preferences;

import java.util.OptionalInt;

/**
 * Section {@code agenda.habit}: the consistency graphs of the habits of Org, and the days on which
 * the agenda lists a habit.
 *
 * @param precedingDays as {@code org-habit-preceding-days}: how many days before today a graph
 *     shows
 * @param followingDays as {@code org-habit-following-days}: how many days a graph shows from today
 *     on, today included
 * @param onlyForToday as {@code org-habit-show-habits-only-for-today}: whether a habit is on no
 *     other day than today
 * @param showAllToday as {@code org-habit-show-all-today}: whether today has every habit, also
 *     those that are not due yet
 * @param pastDays as {@code org-habit-scheduled-past-days}: what stands for {@link
 *     AgendaPreferences#scheduledPastDays} for a habit; nothing if that one applies
 */
public record HabitPreferences(
    int precedingDays,
    int followingDays,
    boolean onlyForToday,
    boolean showAllToday,
    OptionalInt pastDays) {
  public static final HabitPreferences DEFAULTS =
      new HabitPreferences(21, 7, true, false, OptionalInt.empty());

  /** The longest graph on each side, in days; Org has no limit. */
  public static final int MOST_DAYS = 366;
}
