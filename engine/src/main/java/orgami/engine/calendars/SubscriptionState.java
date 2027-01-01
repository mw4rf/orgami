package orgami.engine.calendars;

import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.engine.ical.ReadCalendar;

/**
 * How a subscription stands. It has instants, codes and counts only: no text of a calendar and
 * nothing of its address, so that it may be said anywhere.
 */
public sealed interface SubscriptionState {
  /** It has not been asked yet, and there is no copy from before. */
  record NeverRead() implements SubscriptionState {}

  /**
   * The last answer was a calendar, or that it has not changed.
   *
   * @param at the instant of that answer, which may be one of an earlier run
   */
  record Read(Instant at, Counts counts) implements SubscriptionState {}

  /**
   * The last answer was a failure. The calendar that was read before, if there is one, is still
   * shown.
   *
   * @param since the first failure after the last success, of this run
   * @param kind of the last failure; never {@link Fetch.Kind#NOT_A_CALENDAR}
   * @param statusClass the first digit of the status, if and only if the kind is {@link
   *     Fetch.Kind#REFUSED}
   * @param lastSuccess nothing if there is no calendar
   */
  record NotReached(
      Instant since, Fetch.Kind kind, OptionalInt statusClass, Optional<Instant> lastSuccess)
      implements SubscriptionState {}

  /**
   * The last answer was no calendar, or not a whole one. What was read before is still shown.
   *
   * @param since the first failure after the last success, of this run and of any kind
   * @param lastSuccess nothing if there is no calendar
   */
  record NoCalendar(Instant since, Optional<Instant> lastSuccess) implements SubscriptionState {}

  /**
   * What a {@link ReadCalendar} has.
   *
   * @param events each counted once whatever its repeats
   * @param reminders those that are done included
   * @param unknownZones how many events and reminders have a time zone that is not known
   * @param unknownRules how many events repeat in a way that is not understood
   * @param undatedEvents how many events are left out as their start cannot be read
   * @param undatedReminders how many reminders have a date that cannot be read, and so none
   * @param repeatedReminders how many reminders repeat, and are there once
   */
  record Counts(
      int events,
      int reminders,
      int unknownZones,
      int unknownRules,
      int undatedEvents,
      int undatedReminders,
      int repeatedReminders) {
    public static Counts of(ReadCalendar calendar) {
      return new Counts(
          calendar.events(),
          calendar.tasks().size(),
          calendar.unknownZones() + calendar.unknownTaskZones(),
          calendar.unknownRules(),
          calendar.undated(),
          calendar.undatedTasks(),
          calendar.repeatedTasks());
    }
  }
}
