package orgami.app.platform;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

/**
 * An event of a {@link SystemCalendar}, to be looked at only (DEC-040). Its texts are shown and go
 * nowhere else: into no file, export, log or diagnostics, and so not into {@link #toString}. One
 * that is repeated is one event for each time that it takes place. Times are local and floating, as
 * those of the entries, in whole minutes.
 *
 * @param title may be empty
 * @param start midnight of the first day if it takes whole days
 * @param end not before the start; the midnight after the last day if it takes whole days
 * @param allDay whether it takes whole days and has no time
 * @param calendar the name of the calendar that has it
 * @param color that of the calendar, as {@code #rrggbb}
 * @param place where it takes place
 */
public record SystemEvent(
    String title,
    LocalDateTime start,
    LocalDateTime end,
    boolean allDay,
    String calendar,
    Optional<String> color,
    Optional<String> place) {
  public SystemEvent {
    title = title.strip();
    start = start.truncatedTo(ChronoUnit.MINUTES);
    end = end.truncatedTo(ChronoUnit.MINUTES);
    Objects.requireNonNull(calendar);
    Objects.requireNonNull(color);
    place = place.map(String::strip).filter(text -> !text.isEmpty());
    if (end.isBefore(start)) {
      end = start;
    }
  }

  /** Makes an event with times. */
  public static SystemEvent timed(
      String title,
      LocalDateTime start,
      LocalDateTime end,
      String calendar,
      Optional<String> color,
      Optional<String> place) {
    return new SystemEvent(title, start, end, false, calendar, color, place);
  }

  /**
   * Makes an event that takes whole days.
   *
   * @param last included
   */
  public static SystemEvent allDay(
      String title,
      LocalDate first,
      LocalDate last,
      String calendar,
      Optional<String> color,
      Optional<String> place) {
    return new SystemEvent(
        title, first.atStartOfDay(), last.plusDays(1).atStartOfDay(), true, calendar, color, place);
  }

  public LocalDate firstDay() {
    return start.toLocalDate();
  }

  /** Returns the last day that it touches: one that ends at midnight does not touch the next. */
  public LocalDate lastDay() {
    boolean atMidnight = end.isAfter(start) && end.equals(end.toLocalDate().atStartOfDay());
    return atMidnight ? end.toLocalDate().minusDays(1) : end.toLocalDate();
  }

  public boolean isOn(LocalDate day) {
    return !day.isBefore(firstDay()) && !day.isAfter(lastDay());
  }

  /** Says nothing of its content: a log or a report may hold this. */
  @Override
  public String toString() {
    return "SystemEvent[allDay=" + allDay + "]";
  }
}
