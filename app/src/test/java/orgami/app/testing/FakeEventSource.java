package orgami.app.testing;

import java.time.LocalDate;
import java.util.List;
import orgami.app.model.EventSource;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;

/**
 * What the other calendars have, for the tests of pages: all of it is known at once, and is what
 * the test gave last. It tells nobody of a change: the test draws its page again.
 */
public final class FakeEventSource implements EventSource {
  private List<SystemEvent> events = List.of();
  private List<SystemReminder> reminders = List.of();
  private List<CalendarInfo> calendars = List.of();

  /** Changes the events. */
  public FakeEventSource with(SystemEvent... all) {
    events = List.of(all);
    return this;
  }

  /** Changes the reminders. */
  public FakeEventSource with(SystemReminder... all) {
    reminders = List.of(all);
    return this;
  }

  /** Changes the calendars and the lists of reminders. */
  public FakeEventSource with(CalendarInfo... all) {
    calendars = List.of(all);
    return this;
  }

  /** Takes everything away. */
  public void clear() {
    events = List.of();
    reminders = List.of();
    calendars = List.of();
  }

  @Override
  public List<SystemEvent> between(LocalDate first, LocalDate last) {
    return events.stream()
        .filter(event -> !event.lastDay().isBefore(first) && !event.firstDay().isAfter(last))
        .toList();
  }

  @Override
  public List<SystemReminder> reminders(LocalDate first, LocalDate last) {
    return reminders.stream()
        .filter(reminder ->
            reminder.due().filter(day -> !day.isBefore(first) && !day.isAfter(last)).isPresent())
        .toList();
  }

  @Override
  public List<SystemReminder> allReminders() {
    return reminders;
  }

  @Override
  public List<CalendarInfo> calendars() {
    return calendars;
  }
}
