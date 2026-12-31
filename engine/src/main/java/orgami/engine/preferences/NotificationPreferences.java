package orgami.engine.preferences;

/**
 * Section {@code notifications}: how the reminders of every {@link ReminderPreferences rule} are
 * shown.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record NotificationPreferences() {
  public static final NotificationPreferences DEFAULTS = new NotificationPreferences();
}
