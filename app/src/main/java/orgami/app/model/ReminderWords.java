package orgami.app.model;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.platform.SystemReminder;
import orgami.orgcore.timestamp.ClockTime;

/** What the user reads of a reminder of the system. For the screen only. */
public final class ReminderWords {
  private final Messages messages;
  private final LocalDate today;
  private final DateWords words;

  public ReminderWords(Messages messages, LocalDate today) {
    this.messages = messages;
    this.today = today;
    this.words = new DateWords(messages, today);
  }

  public String title(SystemReminder reminder) {
    return reminder.title().isEmpty()
        ? messages.text("calendar.reminder.untitled")
        : reminder.title();
  }

  /** Returns the time at which it is due; empty without one. */
  public String time(SystemReminder reminder) {
    return reminder.time().map(this::time).orElse("");
  }

  /** Returns since when it is late, as an entry says it; empty if it is not late today. */
  public String lateness(SystemReminder reminder) {
    return reminder.isLateOn(today) ? words.relative(reminder.due().orElseThrow()) : "";
  }

  /** Returns the day and the time at which it is due, in full; empty without a day. */
  public String when(SystemReminder reminder) {
    return reminder
        .due()
        .map(words::full)
        .map(day ->
            reminder.time().map(at -> messages.text("date.with-time", day, time(at))).orElse(day))
        .orElse("");
  }

  /** Returns how urgent it is, in a word; nothing if its list does not say. */
  public Optional<String> priority(SystemReminder reminder) {
    return switch (reminder.priority()) {
      case NONE -> Optional.empty();
      case LOW -> Optional.of(messages.text("calendar.reminder.priority.low"));
      case MEDIUM -> Optional.of(messages.text("calendar.reminder.priority.medium"));
      case HIGH -> Optional.of(messages.text("calendar.reminder.priority.high"));
    };
  }

  /** Returns the day it was done, in full, or only that it is done; nothing if it is not. */
  public Optional<String> done(SystemReminder reminder) {
    if (!reminder.done()) {
      return Optional.empty();
    }
    return Optional.of(
        reminder
            .doneOn()
            .map(day -> messages.text("calendar.reminder.done-on", words.full(day)))
            .orElseGet(() -> messages.text("calendar.reminder.done-alone")));
  }

  private String time(LocalTime time) {
    return words.time(new ClockTime(time.getHour(), time.getMinute()), Optional.empty());
  }

  /** Says whose it is, naming all the calendars that have it, and that it is no entry. */
  public String origin(SystemReminder reminder) {
    return reminder.also().isEmpty()
        ? messages.text("calendar.reminder.origin", reminder.calendar())
        : messages.text(
            "calendar.reminder.origin.several",
            FoundInWords.quoted(reminder.calendars(), messages));
  }

  /** Returns the name of its calendar, and how many others have it: for a row. */
  public CalendarsShort calendarsShort(SystemReminder reminder) {
    return FoundInWords.brief(reminder.calendars(), messages);
  }

  /** Returns the names of all the calendars that have it: for a tooltip. */
  public String calendars(SystemReminder reminder) {
    return FoundInWords.all(reminder.calendars(), messages);
  }

  /** Returns the whole of it, for a screen reader. */
  public String description(SystemReminder reminder) {
    String when = when(reminder);
    return Stream.of(
            title(reminder),
            reminder.isLateOn(today) ? messages.text("date.overdue", when) : when,
            reminder.done() ? messages.text("calendar.reminder.done") : "",
            origin(reminder))
        .filter(text -> !text.isEmpty())
        .collect(Collectors.joining(", "));
  }
}
