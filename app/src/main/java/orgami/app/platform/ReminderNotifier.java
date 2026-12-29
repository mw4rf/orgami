package orgami.app.platform;

import orgami.engine.reminders.Reminder;
import orgami.engine.reminders.ReminderId;

/**
 * Announces reminders outside the window. {@link #NONE} is the only implementation: the native one,
 * by notifications of the system, waits until the owner has run the checklist of {@code
 * spikes/system-presence/README.md} (DEC-033). It has to show that a notification is delivered and
 * that its click arrives. Until then nothing native is called and no permission is asked.
 *
 * <p>The session calls it on its own thread, after the window was told, so a method must return at
 * once. The title of an entry may be shown to the user but never logged.
 */
public interface ReminderNotifier {
  /** Announces nothing: the reminders are in the window only. */
  ReminderNotifier NONE =
      new ReminderNotifier() {
        @Override
        public void due(Reminder reminder, boolean missed) {}

        @Override
        public void gone(ReminderId reminder) {}
      };

  /**
   * A reminder is due from now on. It is told once.
   *
   * @param missed whether it fell due earlier, while orgami was closed or the machine slept
   */
  void due(Reminder reminder, boolean missed);

  /**
   * A reminder that was told is not to be shown any more: the user has dismissed it, the entry has
   * another date or none, reminders are turned off, or the application ends.
   */
  void gone(ReminderId reminder);
}
