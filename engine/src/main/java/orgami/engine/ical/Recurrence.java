package orgami.engine.ical;

import java.time.LocalDate;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import orgami.orgcore.timestamp.Interval;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.timestamp.Repeater;

/**
 * The days on which a date is repeated, those of the agenda (plan/ORG-FORMAT.md §9): every step is
 * counted from the first date, and one that lands on a missing day overflows into the next month.
 * Days count from 1970-01-01 and are those of the date as written, before a late hour moves them.
 *
 * @param date as written, in the calendar or not
 * @param hour that of the first date, 0 if it has no time; it matters to a repeater of hours only
 */
record Recurrence(OrgDate date, int hour, Repeater repeater) {
  private static final int HOURS = 24;
  private static final int MONTHS = 12;

  /** The digits of a date go up to 99, so that a day may be that many months after its own. */
  private static final int OVERFLOW_MONTHS = 4;

  /** Returns the day of a date, which overflows when its digits are not in the calendar. */
  static long day(OrgDate date) {
    return day(month(date), date.day());
  }

  private static long month(OrgDate date) {
    return (long) MONTHS * date.year() + date.month() - 1;
  }

  /**
   * @param month counted from January of year 0
   */
  private static long day(long month, int dayOfMonth) {
    return LocalDate.of(Math.toIntExact(Math.floorDiv(month, (long) MONTHS)), 1, 1)
            .plusMonths(Math.floorMod(month, MONTHS))
            .toEpochDay()
        + dayOfMonth
        - 1;
  }

  /** Returns the rule that has exactly the days of this recurrence, if there is one. */
  Optional<String> rule() {
    long amount = repeater.interval().amount();
    if (repeater.kind() != Repeater.Kind.CUMULATE
        || amount == 0
        || date.toLocalDate().isEmpty()
        || hour >= HOURS
            && repeater.interval().unit() != Interval.Unit.DAY
            && repeater.interval().unit() != Interval.Unit.WEEK) {
      return Optional.empty();
    }
    return switch (repeater.interval().unit()) {
      case HOUR ->
          amount <= HOURS
              ? Optional.of(rule("DAILY", 1))
              : amount % HOURS == 0 ? Optional.of(rule("DAILY", amount / HOURS)) : Optional.empty();
      case DAY -> Optional.of(rule("DAILY", amount));
      case WEEK -> Optional.of(rule("WEEKLY", amount));
      case MONTH ->
          (amount % MONTHS == 0 ? everyYearHasIt() : date.day() <= 28)
              ? Optional.of(rule("MONTHLY", amount))
              : Optional.empty();
      case YEAR -> everyYearHasIt() ? Optional.of(rule("YEARLY", amount)) : Optional.empty();
    };
  }

  private boolean everyYearHasIt() {
    return date.month() != 2 || date.day() != 29;
  }

  private static String rule(String frequency, long interval) {
    return "FREQ=" + frequency + (interval == 1 ? "" : ";INTERVAL=" + interval);
  }

  /** Returns the days of a period, both ends included, that have a repeat after the first date. */
  SortedSet<Long> repeats(long from, long to) {
    SortedSet<Long> found = new TreeSet<>();
    long amount = repeater.interval().amount();
    if (amount == 0) {
      return found;
    }
    switch (repeater.interval().unit()) {
      case HOUR -> addHours(amount, hour % HOURS, from, to, found);
      case DAY -> addHours(HOURS * amount, 0, from, to, found);
      case WEEK -> addHours(7 * HOURS * amount, 0, from, to, found);
      case MONTH -> addMonths(amount, from, to, found);
      case YEAR -> addMonths(MONTHS * amount, from, to, found);
    }
    long first = day(date);
    found.removeIf(day -> day <= first || day < from || day > to);
    return found;
  }

  private void addHours(long step, int start, long from, long to, SortedSet<Long> found) {
    long first = HOURS * day(date) + start;
    long count = Math.max(1, Math.floorDiv(HOURS * from - first, step));
    for (long at = first + count * step; at < HOURS * (to + 1); at += step) {
      found.add(Math.floorDiv(at, (long) HOURS));
    }
  }

  private void addMonths(long step, long from, long to, SortedSet<Long> found) {
    long first = month(date);
    long start = month(OrgDate.of(LocalDate.ofEpochDay(from))) - OVERFLOW_MONTHS;
    long end = month(OrgDate.of(LocalDate.ofEpochDay(to)));
    long count = Math.max(1, Math.floorDiv(start - first, step));
    for (long at = first + count * step; at <= end; at += step) {
      found.add(day(at, date.day()));
    }
  }
}
