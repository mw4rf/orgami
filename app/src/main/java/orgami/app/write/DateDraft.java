package orgami.app.write;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.operations.When;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.Delay;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.timestamp.Repeater;

/**
 * What the user wants a date to be. It holds no text of a timestamp: the operations write it.
 * Immutable.
 *
 * @param delay the warning period of a deadline, the delay of a scheduled date
 */
public record DateDraft(
    LocalDate day,
    Optional<Shift> shift,
    Wanted<Times> time,
    Wanted<Repeater> repeater,
    Wanted<Delay> delay) {
  /**
   * How far a date goes from where it is, later or earlier.
   *
   * @param amount below zero for earlier
   * @param unit days, weeks, months or years
   */
  public record Shift(int amount, ChronoUnit unit) {
    /** Returns the new day; past the end of a month, the last day of it. */
    public LocalDate from(LocalDate day) {
      return day.plus(amount, unit);
    }
  }

  /** A time, or a range that may go past midnight, to 25:00. */
  public record Times(ClockTime start, Optional<ClockTime> end) {
    /** Returns those of a date, if it has any. */
    public static Optional<Times> of(DateStamp stamp) {
      return stamp.start().map(start -> new Times(start, stamp.end()));
    }
  }

  /** What becomes of the time, of the repeater or of the delay. */
  public sealed interface Wanted<T> {
    /** Each entry keeps its own, if it has one. */
    record Own<T>() implements Wanted<T> {}

    record None<T>() implements Wanted<T> {}

    record Given<T>(T value) implements Wanted<T> {}

    static <T> Wanted<T> of(Optional<T> value) {
      return value.<Wanted<T>>map(Given::new).orElseGet(None::new);
    }

    /** Returns the one to write for an entry that has another one, or none. */
    default Optional<T> over(Optional<T> old) {
      return switch (this) {
        case Own<T> _ -> old;
        case None<T> _ -> Optional.empty();
        case Given<T>(T value) -> Optional.of(value);
      };
    }
  }

  /** Makes a draft of one day for all. */
  public DateDraft(
      LocalDate day, Wanted<Times> time, Wanted<Repeater> repeater, Wanted<Delay> delay) {
    this(day, Optional.empty(), time, repeater, delay);
  }

  /** Returns the same with each date moved from where it is, and not on one day. */
  public DateDraft moving(Shift by) {
    return new DateDraft(day, Optional.of(by), time, repeater, delay);
  }

  /** Returns the same on a day. */
  DateDraft at(LocalDate value) {
    return new DateDraft(value, time, repeater, delay);
  }

  /**
   * @throws IllegalArgumentException if Org cannot write the year
   */
  public DateDraft {
    Objects.requireNonNull(shift);
    Objects.requireNonNull(time);
    Objects.requireNonNull(repeater);
    Objects.requireNonNull(delay);
    if (!isWritable(day)) {
      throw new IllegalArgumentException("a year has four digits");
    }
  }

  /** Whether Org can write the year, which has four digits. */
  public static boolean isWritable(LocalDate day) {
    return day.getYear() >= 0 && day.getYear() <= 9999;
  }

  /** Returns a day with nothing else. */
  public static DateDraft on(LocalDate day) {
    return new DateDraft(day, new Wanted.None<>(), new Wanted.None<>(), new Wanted.None<>());
  }

  /**
   * Returns a date as it is.
   *
   * @param otherwise the day if that of the date is not in the calendar
   */
  public static DateDraft of(DateStamp stamp, LocalDate otherwise) {
    return new DateDraft(
        stamp.date().toLocalDate().orElse(otherwise),
        Wanted.of(Times.of(stamp)),
        Wanted.of(stamp.repeater()),
        Wanted.of(stamp.delay()));
  }

  /**
   * Returns the day and the times, as operations take them.
   *
   * @param old the times that the entry has
   */
  public When when(Optional<Times> old) {
    Optional<Times> times = time.over(old);
    return new When(OrgDate.of(day), times.map(Times::start), times.flatMap(Times::end));
  }

  /** Returns the date for an entry that does not exist yet. */
  public PlannedDate planned() {
    return new PlannedDate(
        when(Optional.empty()), repeater.over(Optional.empty()), delay.over(Optional.empty()));
  }
}
