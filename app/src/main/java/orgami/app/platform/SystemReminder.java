package orgami.app.platform;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * A reminder of {@link SystemReminders}, to be looked at only (DEC-052): it cannot be ticked here.
 * It is not one of orgami's own reminders, which are notices before an entry. Its texts are shown
 * and go nowhere else: into no file, export, log or diagnostics, and so not into {@link #toString}.
 * One that is repeated is one reminder, at the date that its source gives. Times are local and
 * floating, as those of the entries, in whole minutes.
 *
 * @param title may be empty
 * @param due the day it is due
 * @param time when it is due on that day; dropped without a day
 * @param doneOn the day it was done, if that is known; dropped if it is not done
 * @param calendar the name of the list that has it
 * @param account that of the system which has the list
 * @param color that of the list, as {@code #rrggbb}
 * @param address as it is written: nothing says that it is one, or that it is safe to open
 * @param also the other calendars that have the same one; empty as a source gives it
 */
public record SystemReminder(
    String title,
    Optional<LocalDate> due,
    Optional<LocalTime> time,
    boolean done,
    Optional<LocalDate> doneOn,
    Priority priority,
    String calendar,
    Optional<String> account,
    Optional<String> color,
    Optional<String> notes,
    Optional<String> address,
    List<FoundIn> also) {
  /** From the least to the most. */
  public enum Priority {
    NONE,
    LOW,
    MEDIUM,
    HIGH
  }

  public SystemReminder {
    title = title.strip();
    Objects.requireNonNull(due);
    time = due.isEmpty() ? Optional.empty() : time.map(at -> at.truncatedTo(ChronoUnit.MINUTES));
    doneOn = done ? Objects.requireNonNull(doneOn) : Optional.empty();
    Objects.requireNonNull(priority);
    Objects.requireNonNull(calendar);
    account = SystemEvent.usable(account);
    Objects.requireNonNull(color);
    notes = SystemEvent.usable(notes);
    address = SystemEvent.usable(address);
    also = List.copyOf(also);
  }

  /** Makes one that no other calendar has. */
  public SystemReminder(
      String title,
      Optional<LocalDate> due,
      Optional<LocalTime> time,
      boolean done,
      Optional<LocalDate> doneOn,
      Priority priority,
      String calendar,
      Optional<String> account,
      Optional<String> color,
      Optional<String> notes,
      Optional<String> address) {
    this(
        title, due, time, done, doneOn, priority, calendar, account, color, notes, address,
        List.of());
  }

  /** Makes one that is not done and has no date. */
  public static SystemReminder undated(String title, String calendar) {
    return new SystemReminder(
        title,
        Optional.empty(),
        Optional.empty(),
        false,
        Optional.empty(),
        Priority.NONE,
        calendar,
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  /** Makes one that is not done and is due on a day, at no time. */
  public static SystemReminder onDay(String title, LocalDate due, String calendar) {
    return undated(title, calendar).withDue(Optional.of(due), Optional.empty());
  }

  /** Makes one that is not done and is due at a time. */
  public static SystemReminder at(String title, LocalDateTime due, String calendar) {
    return undated(title, calendar)
        .withDue(Optional.of(due.toLocalDate()), Optional.of(due.toLocalTime()));
  }

  private SystemReminder withDue(Optional<LocalDate> day, Optional<LocalTime> at) {
    return new SystemReminder(
        title, day, at, done, doneOn, priority, calendar, account, color, notes, address, also);
  }

  /** Returns the same one, done. */
  public SystemReminder withDone(Optional<LocalDate> day) {
    return new SystemReminder(
        title, due, time, true, day, priority, calendar, account, color, notes, address, also);
  }

  public SystemReminder withPriority(Priority other) {
    return new SystemReminder(
        title, due, time, done, doneOn, other, calendar, account, color, notes, address, also);
  }

  public SystemReminder withAccount(Optional<String> other) {
    return new SystemReminder(
        title, due, time, done, doneOn, priority, calendar, other, color, notes, address, also);
  }

  public SystemReminder withColor(Optional<String> other) {
    return new SystemReminder(
        title, due, time, done, doneOn, priority, calendar, account, other, notes, address, also);
  }

  public SystemReminder withNotes(Optional<String> other) {
    return new SystemReminder(
        title, due, time, done, doneOn, priority, calendar, account, color, other, address, also);
  }

  public SystemReminder withAddress(Optional<String> other) {
    return new SystemReminder(
        title, due, time, done, doneOn, priority, calendar, account, color, notes, other, also);
  }

  public SystemReminder withAlso(List<FoundIn> others) {
    return new SystemReminder(
        title, due, time, done, doneOn, priority, calendar, account, color, notes, address, others);
  }

  /** Returns the calendars that have it, its own first. */
  public List<FoundIn> calendars() {
    return Stream.concat(Stream.of(new FoundIn(calendar, account, color)), also.stream()).toList();
  }

  /** Whether it is not done and was due before a day. Its time does not make it late on its day. */
  public boolean isLateOn(LocalDate today) {
    return !done && due.filter(day -> day.isBefore(today)).isPresent();
  }

  /** Whether it is due on a day, done or not. */
  public boolean isOn(LocalDate day) {
    return due.filter(day::equals).isPresent();
  }

  /** Whether it was done on a day or later; not if the day it was done is not known. */
  public boolean isDoneSince(LocalDate day) {
    return doneOn.filter(when -> !when.isBefore(day)).isPresent();
  }

  /** Says nothing of its content: a log or a report may hold this. */
  @Override
  public String toString() {
    return "SystemReminder[]";
  }
}
