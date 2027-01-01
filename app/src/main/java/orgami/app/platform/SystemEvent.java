package orgami.app.platform;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * An event of a {@link SystemCalendar}, or a holiday of the preferences, to be looked at only
 * (DEC-040). Its texts are shown and go nowhere else: into no file, export, log or diagnostics, and
 * so not into {@link #toString}. One that is repeated is one event for each time that it takes
 * place. Times are local and floating, as those of the entries, in whole minutes.
 *
 * @param title may be empty
 * @param start midnight of the first day if it takes whole days
 * @param end not before the start; the midnight after the last day if it takes whole days
 * @param allDay whether it takes whole days and has no time
 * @param calendar the name of the calendar that has it
 * @param color that of the calendar, as {@code #rrggbb}
 * @param place where it takes place
 * @param holiday whether the preferences have it, and no calendar; {@code calendar} is then the
 *     word for holidays
 * @param account that of the system which has the calendar
 * @param address as it is written: nothing says that it is one, or that it is safe to open
 * @param also the other calendars that have the same one; empty as a source gives it
 */
public record SystemEvent(
    String title,
    LocalDateTime start,
    LocalDateTime end,
    boolean allDay,
    String calendar,
    Optional<String> color,
    Optional<String> place,
    boolean holiday,
    Optional<String> account,
    Optional<String> notes,
    Optional<String> address,
    List<FoundIn> also) {
  public SystemEvent {
    title = title.strip();
    start = start.truncatedTo(ChronoUnit.MINUTES);
    end = end.truncatedTo(ChronoUnit.MINUTES);
    Objects.requireNonNull(calendar);
    Objects.requireNonNull(color);
    place = usable(place);
    account = usable(account);
    notes = usable(notes);
    address = usable(address);
    also = List.copyOf(also);
    if (end.isBefore(start)) {
      end = start;
    }
  }

  /** Makes one that no other calendar has. */
  public SystemEvent(
      String title,
      LocalDateTime start,
      LocalDateTime end,
      boolean allDay,
      String calendar,
      Optional<String> color,
      Optional<String> place,
      boolean holiday,
      Optional<String> account,
      Optional<String> notes,
      Optional<String> address) {
    this(
        title, start, end, allDay, calendar, color, place, holiday, account, notes, address,
        List.of());
  }

  /** Makes an event without an account, notes or an address. */
  public SystemEvent(
      String title,
      LocalDateTime start,
      LocalDateTime end,
      boolean allDay,
      String calendar,
      Optional<String> color,
      Optional<String> place,
      boolean holiday) {
    this(
        title,
        start,
        end,
        allDay,
        calendar,
        color,
        place,
        holiday,
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  /** Returns a text without the spaces around it, or nothing if there is no more to it. */
  static Optional<String> usable(Optional<String> text) {
    return text.map(String::strip).filter(rest -> !rest.isEmpty());
  }

  /** Makes an event with times. */
  public static SystemEvent timed(
      String title,
      LocalDateTime start,
      LocalDateTime end,
      String calendar,
      Optional<String> color,
      Optional<String> place) {
    return new SystemEvent(title, start, end, false, calendar, color, place, false);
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
        title,
        first.atStartOfDay(),
        last.plusDays(1).atStartOfDay(),
        true,
        calendar,
        color,
        place,
        false);
  }

  /** Makes a holiday of the preferences. */
  public static SystemEvent holiday(String name, LocalDate day, String word) {
    return new SystemEvent(
        name,
        day.atStartOfDay(),
        day.plusDays(1).atStartOfDay(),
        true,
        word,
        Optional.empty(),
        Optional.empty(),
        true);
  }

  public SystemEvent withAccount(Optional<String> other) {
    return new SystemEvent(
        title, start, end, allDay, calendar, color, place, holiday, other, notes, address, also);
  }

  public SystemEvent withNotes(Optional<String> other) {
    return new SystemEvent(
        title, start, end, allDay, calendar, color, place, holiday, account, other, address, also);
  }

  public SystemEvent withAddress(Optional<String> other) {
    return new SystemEvent(
        title, start, end, allDay, calendar, color, place, holiday, account, notes, other, also);
  }

  public SystemEvent withAlso(List<FoundIn> others) {
    return new SystemEvent(
        title, start, end, allDay, calendar, color, place, holiday, account, notes, address,
        others);
  }

  /** Returns the calendars that have it, its own first. */
  public List<FoundIn> calendars() {
    return Stream.concat(Stream.of(new FoundIn(calendar, account, color)), also.stream()).toList();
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
