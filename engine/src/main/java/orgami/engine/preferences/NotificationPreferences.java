package orgami.engine.preferences;

import java.util.List;
import java.util.Optional;
import orgami.engine.preferences.ReminderPreferences.LeadTime;

/**
 * Section {@code notifications}: how the reminders of every {@link ReminderPreferences rule} are
 * shown. Whether the system shows them at all is {@code ui.notifications}.
 *
 * @param showTitle whether a notification of the system names the entry
 * @param sound whether it makes the sound of the system, where that can be chosen
 * @param banner whether a new reminder opens a banner in the window
 * @param missedDays how many days back a start looks for what fell due meanwhile
 * @param mostAtOnce more than that at once are told in one notification
 * @param quietHours when nothing is told; what falls due then is told once they are over
 * @param snooze after how long a reminder can be told again, in the order of the choice
 */
public record NotificationPreferences(
    boolean showTitle,
    boolean sound,
    boolean banner,
    int missedDays,
    int mostAtOnce,
    Optional<QuietHours> quietHours,
    List<LeadTime> snooze) {
  public static final NotificationPreferences DEFAULTS =
      new NotificationPreferences(true, true, true, 7, 3, Optional.empty(), List.of());

  public NotificationPreferences {
    snooze = List.copyOf(snooze);
  }
}
