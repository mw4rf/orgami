package orgami.app.calendar;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import orgami.app.calendar.layout.DayPart;
import orgami.engine.operations.When;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;

/**
 * When something is in the calendar, and where a drag or a key takes it. A day has 24 hours. What
 * is snapped is the time that results, not the distance; a drag of less than half a step leaves the
 * time as it is, so that 10:05 stays 10:05 on another day. Immutable, pure computation.
 *
 * @param start midnight for a whole day
 * @param end nothing for a time without range and for a whole day
 */
record Slot(LocalDateTime start, Optional<LocalDateTime> end) {
  /** Minutes between two places of an edge. */
  static final int STEP = 15;

  /** The same for who wants it finer. */
  static final int FINE_STEP = 5;

  static Slot day(LocalDate day) {
    return new Slot(day.atStartOfDay(), Optional.empty());
  }

  /**
   * Returns the range that is drawn on an empty place of a day. It has whole steps, among them the
   * one in which the drawing began, and does not leave the day, but may end with it.
   *
   * @param from the minute of the day where it began
   * @param to the minute where it is now, before or after
   */
  static Slot drawn(LocalDate day, double from, double to, int step) {
    long steps = DayPart.DAY_MINUTES / step;
    long first = Math.min((long) (from / step), steps - 1);
    long now = Math.clamp(Math.round(to / step), 0, steps);
    LocalDateTime midnight = day.atStartOfDay();
    return new Slot(
        midnight.plusMinutes(Math.min(first, now) * step),
        Optional.of(midnight.plusMinutes(Math.max(first + 1, now) * step)));
  }

  /** Returns the time, without end, at which the step of a minute of a day starts. */
  static Slot at(LocalDate day, double minute, int step) {
    return new Slot(drawn(day, minute, minute, step).start, Optional.empty());
  }

  Slot plusDays(long days) {
    return new Slot(start.plusDays(days), end.map(time -> time.plusDays(days)));
  }

  Optional<Duration> length() {
    return end.map(time -> Duration.between(start, time));
  }

  /** Whether both have the same length, or none. */
  boolean isAsLongAs(Slot other) {
    return length().equals(other.length());
  }

  private Slot startingAt(LocalDateTime time) {
    return new Slot(time, length().map(time::plus));
  }

  /**
   * Moves by days and then by minutes.
   *
   * @param held the day whose part is under the pointer: the start stays in the day to which that
   *     one goes, or the end if the part under the pointer is the one after midnight
   * @param limit see {@link MovableDate#lastEnd}
   */
  Slot moved(LocalDate held, long days, double minutes, int step, long limit) {
    Slot there = plusDays(days);
    LocalDateTime wanted = snapped(there.start, minutes, step);
    if (wanted.equals(there.start)) {
      return there;
    }
    LocalDateTime midnight = held.plusDays(days).atStartOfDay();
    LocalDateTime first = midnight;
    LocalDateTime last = midnight.plusDays(1).minusMinutes(step);
    if (!start.toLocalDate().equals(held)) {
      Duration length = length().orElse(Duration.ZERO);
      first = ceiling(midnight.plusMinutes(step).minus(length), step);
      last = floor(midnight.plusDays(1).minus(length), step);
    }
    wanted = clamp(wanted, first, last);
    long room = limit - length().map(Duration::toMinutes).orElse(0L);
    if (minuteOfDay(wanted) > room) {
      wanted = floor(wanted.toLocalDate().atStartOfDay().plusMinutes(room), step);
    }
    return startingAt(wanted);
  }

  /**
   * Moves the end, which a time without range gets here.
   *
   * @param shown the end that is drawn: the real one, or that of the default length
   * @param day on which it is drawn, and which it does not leave
   */
  Slot withEnd(LocalDateTime shown, LocalDate day, double minutes, int step, long limit) {
    LocalDateTime wanted = snapped(shown, minutes, step);
    if (wanted.equals(shown)) {
      return this;
    }
    LocalDateTime last = earlier(lastEnd(step, limit), day.plusDays(1).atStartOfDay());
    LocalDateTime first = later(ceiling(start.plusMinutes(step), step), day.atStartOfDay());
    return first.isAfter(last) ? this : new Slot(start, Optional.of(clamp(wanted, first, last)));
  }

  /** Moves the start of a range, which does not leave its day. */
  Slot withStart(double minutes, int step) {
    LocalDateTime wanted = snapped(start, minutes, step);
    if (wanted.equals(start)) {
      return this;
    }
    LocalDateTime midnight = start.toLocalDate().atStartOfDay();
    LocalDateTime last =
        earlier(
            floor(end.orElseThrow().minusMinutes(step), step),
            midnight.plusDays(1).minusMinutes(step));
    return last.isBefore(midnight) ? this : new Slot(clamp(wanted, midnight, last), end);
  }

  /** Moves by one step, to the next time that is on one, within the day. */
  Slot stepped(int direction, long limit) {
    LocalDateTime wanted = next(start, direction);
    long length = length().map(Duration::toMinutes).orElse(0L);
    return wanted.toLocalDate().equals(start.toLocalDate()) && minuteOfDay(wanted) + length <= limit
        ? startingAt(wanted)
        : this;
  }

  /** Moves the end by one step. */
  Slot endStepped(LocalDateTime shown, int direction, long limit) {
    LocalDateTime wanted = next(shown, direction);
    return wanted.isBefore(start.plusMinutes(STEP)) || wanted.isAfter(lastEnd(STEP, limit))
        ? this
        : new Slot(start, Optional.of(wanted));
  }

  /** From 24 hours on, it would be in the lane of the whole days. */
  private LocalDateTime lastEnd(int step, long limit) {
    return earlier(
        floor(start.plusDays(1).minusMinutes(1), step),
        floor(start.toLocalDate().atStartOfDay().plusMinutes(limit), step));
  }

  // --- Steps -----------------------------------------------------------------

  private static LocalDateTime snapped(LocalDateTime time, double minutes, int step) {
    if (Math.abs(minutes) < step / 2.0) {
      return time;
    }
    long wanted = Math.round((minuteOfDay(time) + minutes) / step) * step;
    return time.toLocalDate().atStartOfDay().plusMinutes(wanted);
  }

  private static LocalDateTime next(LocalDateTime time, int direction) {
    return direction > 0
        ? floor(time, STEP).plusMinutes(STEP)
        : ceiling(time, STEP).minusMinutes(STEP);
  }

  private static LocalDateTime floor(LocalDateTime time, int step) {
    return time.minusMinutes(minuteOfDay(time) % step);
  }

  private static LocalDateTime ceiling(LocalDateTime time, int step) {
    return floor(time.plusMinutes(step - 1), step);
  }

  private static int minuteOfDay(LocalDateTime time) {
    return time.getHour() * 60 + time.getMinute();
  }

  private static LocalDateTime clamp(LocalDateTime time, LocalDateTime first, LocalDateTime last) {
    return time.isBefore(first) ? first : time.isAfter(last) ? last : time;
  }

  private static LocalDateTime earlier(LocalDateTime one, LocalDateTime other) {
    return one.isBefore(other) ? one : other;
  }

  private static LocalDateTime later(LocalDateTime one, LocalDateTime other) {
    return one.isAfter(other) ? one : other;
  }

  /** Returns the end that is drawn, on the same day if there is no real one. */
  LocalDateTime shownEnd(int defaultLength) {
    LocalDateTime midnight = start.toLocalDate().plusDays(1).atStartOfDay();
    return end.orElseGet(() -> earlier(start.plusMinutes(defaultLength), midnight));
  }

  /** Whether the end is written with an hour of the day of the start. */
  boolean endsBeforeMidnight() {
    return end.filter(time -> !time.toLocalDate().equals(start.toLocalDate())).isEmpty();
  }

  /** Returns the date and time to write. Midnight at the end of the day is the hour 24. */
  When when() {
    return new When(
        OrgDate.of(start.toLocalDate()),
        Optional.of(clock(minuteOfDay(start))),
        end.map(_ -> clock(endMinutes())));
  }

  private static ClockTime clock(int minutes) {
    return new ClockTime(minutes / 60, minutes % 60);
  }

  /** Returns the minutes of the end from the midnight before the start. */
  int endMinutes() {
    LocalDateTime midnight = start.toLocalDate().atStartOfDay();
    return (int) Duration.between(midnight, end.orElseThrow()).toMinutes();
  }
}
