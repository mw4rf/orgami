package orgami.app.model;

import java.time.LocalDate;
import java.util.Optional;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.ReminderRow;
import orgami.app.platform.SystemReminder;
import orgami.app.theme.Tint;

/**
 * Makes the rows of the reminders of the system, for every list that has some. Immutable, and on
 * any thread.
 */
public final class ReminderRows {
  private final Messages messages;
  private final ReminderWords words;
  private final DateWords dates;

  /**
   * @param today the day to which dates are relative
   */
  public ReminderRows(Messages messages, LocalDate today) {
    this.messages = messages;
    this.words = new ReminderWords(messages, today);
    this.dates = new DateWords(messages, today);
  }

  /** Returns the row under the title of a day: its time there, or since when it is late. */
  public ReminderRow on(SystemReminder reminder, LocalDate day) {
    return reminder.isOn(day) ? row(reminder, words.time(reminder), "") : late(reminder);
  }

  /** Returns the row where no title says the day: its date, and its time if it has one. */
  public ReminderRow dated(SystemReminder reminder) {
    return row(reminder, date(reminder), "");
  }

  /** Returns the row that says since when it is late. */
  public ReminderRow late(SystemReminder reminder) {
    return row(reminder, "", words.lateness(reminder));
  }

  /**
   * Returns the row under the title of its list, which it does not name again: its date, or since
   * when it is late. One that other lists have too names the first and how many there are.
   */
  public ReminderRow inList(SystemReminder reminder) {
    ReminderRow row = words.lateness(reminder).isEmpty() ? dated(reminder) : late(reminder);
    return reminder.also().isEmpty()
        ? new ReminderRow(
            reminder,
            row.time(),
            row.title(),
            row.lateness(),
            new CalendarsShort("", ""),
            "",
            row.tint(),
            row.description())
        : row;
  }

  /** Returns the row of one that is done, with the day it was. */
  public ReminderRow done(SystemReminder reminder) {
    return row(reminder, reminder.doneOn().map(dates::date).orElse(""), "");
  }

  private String date(SystemReminder reminder) {
    Optional<String> date = reminder.due().map(dates::date);
    String time = words.time(reminder);
    return time.isEmpty()
        ? date.orElse("")
        : messages.text("date.with-time", date.orElseThrow(), time);
  }

  private ReminderRow row(SystemReminder reminder, String time, String lateness) {
    return new ReminderRow(
        reminder,
        time,
        words.title(reminder),
        lateness,
        words.calendarsShort(reminder),
        reminder.also().isEmpty() ? "" : words.calendars(reminder),
        Tint.of(reminder.color(), Tint.NEUTRAL),
        words.description(reminder));
  }
}
