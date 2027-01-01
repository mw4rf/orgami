package orgami.engine.preferences;

/**
 * Section {@code calendar.reminders}: how the reminders of the system, of calendar files and of
 * subscriptions are shown. They are not those of orgami, see {@link ReminderPreferences}.
 *
 * @param showDone whether those that are done are shown too, on the day on which they were due
 * @param lateDays for how many days after it was due one that is not done is shown on today; 0 for
 *     never
 */
public record CalendarReminders(boolean showDone, int lateDays) {
  /** The most days that {@link #lateDays} can have. */
  public static final int MOST_LATE_DAYS = 3660;

  public static final CalendarReminders DEFAULTS = new CalendarReminders(false, 30);
}
