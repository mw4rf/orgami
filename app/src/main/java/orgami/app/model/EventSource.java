package orgami.app.model;

import java.time.LocalDate;
import java.util.List;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;

/**
 * The events and the reminders of the other calendars that the user has in sight, for the pages,
 * and those calendars. A source that is written with {@link #between} alone has events only. Used
 * on the JavaFX Application Thread.
 */
@FunctionalInterface
public interface EventSource {
  /** There are none. */
  EventSource NONE = (_, _) -> List.of();

  /**
   * Returns the events known on some days, at once. If some are not known yet they are asked for,
   * and the pages are told when they are there: no entry waits for an event.
   *
   * @param last included
   */
  List<SystemEvent> between(LocalDate first, LocalDate last);

  /**
   * Returns the reminders known that are due on some days, done or not, at once, as {@link
   * #between} does. Those that are late on one of the days and due before are not among them.
   *
   * @param last included
   */
  default List<SystemReminder> reminders(LocalDate first, LocalDate last) {
    return List.of();
  }

  /**
   * Returns all the reminders known, at once: those that are not done, with a date or without, and
   * those that were done lately.
   */
  default List<SystemReminder> allReminders() {
    return List.of();
  }

  /**
   * Returns the calendars and the lists of reminders known, at once: those that the user has hidden
   * too, so that they can be shown again.
   */
  default List<CalendarInfo> calendars() {
    return List.of();
  }
}
