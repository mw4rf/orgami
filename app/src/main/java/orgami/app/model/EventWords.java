package orgami.app.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.platform.SystemEvent;
import orgami.orgcore.timestamp.ClockTime;

/** What the user reads of an event of the calendar of the system. For the screen only. */
public final class EventWords {
  private final Messages messages;
  private final DateWords words;

  public EventWords(Messages messages, LocalDate today) {
    this.messages = messages;
    this.words = new DateWords(messages, today);
  }

  public String title(SystemEvent event) {
    return event.title().isEmpty() ? messages.text("calendar.event.untitled") : event.title();
  }

  /** Returns the days and the times, in full. */
  public String when(SystemEvent event) {
    String first = words.full(event.firstDay());
    boolean several = !event.lastDay().equals(event.firstDay());
    if (event.allDay()) {
      return messages.text(
          "calendar.event.all-day",
          several
              ? messages.text("calendar.window.days", first, words.full(event.lastDay()))
              : first);
    }
    return several
        ? messages.text(
            "calendar.window.days",
            messages.text("date.with-time", first, start(event)),
            messages.text(
                "date.with-time", words.full(event.end().toLocalDate()), time(event.end())))
        : messages.text("date.with-time", first, time(event));
  }

  /** Returns the time of one that begins on the day, with its end if it has a length. */
  public String time(SystemEvent event) {
    return words.time(
        clock(event.start()),
        event.end().equals(event.start()) ? Optional.empty() : Optional.of(clock(event.end())));
  }

  public String start(SystemEvent event) {
    return time(event.start());
  }

  private String time(LocalDateTime time) {
    return words.time(clock(time), Optional.empty());
  }

  private static ClockTime clock(LocalDateTime time) {
    return new ClockTime(time.getHour(), time.getMinute());
  }

  /** Says how much there is on a day: an event is not counted as an entry. */
  public String count(int entries, int events) {
    return count(entries, events, messages);
  }

  public static String count(int entries, int events, Messages messages) {
    return count(entries, events, 0, messages);
  }

  /**
   * @param reminders those of the system
   */
  public static String count(int entries, int events, int reminders, Messages messages) {
    if (events + entries + reminders == 0) {
      return messages.text("calendar.day.empty");
    }
    return Stream.of(
            entries == 0 ? "" : messages.count("count.entries", entries),
            events == 0 ? "" : messages.count("calendar.system-events", events),
            reminders == 0 ? "" : messages.count("calendar.system-reminders", reminders))
        .filter(text -> !text.isEmpty())
        .collect(Collectors.joining(", "));
  }

  /** Says whose it is, and that it is no entry. */
  public String origin(SystemEvent event) {
    return event.holiday()
        ? messages.text("calendar.holiday.origin")
        : messages.text("calendar.event.origin", event.calendar());
  }

  /** Returns the whole of it, for a screen reader. */
  public String description(SystemEvent event) {
    return Stream.of(title(event), when(event), event.place().orElse(""), origin(event))
        .filter(text -> !text.isEmpty())
        .collect(Collectors.joining(", "));
  }
}
