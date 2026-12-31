package orgami.engine.preferences;

/**
 * Section {@code notifications}: how the reminders of every {@link ReminderPreferences rule} are
 * shown. Whether the system shows them at all is {@code ui.notifications}.
 *
 * @param showTitle whether a notification of the system names the entry
 * @param sound whether it makes the sound of the system, where that can be chosen
 * @param banner whether a new reminder opens a banner in the window
 * @param missedDays how many days back a start looks for what fell due meanwhile
 * @param mostAtOnce more than that at once are told in one notification
 */
public record NotificationPreferences(
    boolean showTitle, boolean sound, boolean banner, int missedDays, int mostAtOnce) {
  public static final NotificationPreferences DEFAULTS =
      new NotificationPreferences(true, true, true, 7, 3);
}
