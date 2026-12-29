package orgami.engine.agenda;

import java.time.LocalDate;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The date at the start of the text of a timestamp, with its digits as written.
 *
 * <p>Org turns digits that make no date into the date they overflow to: {@code 2024-02-30} is 1
 * March, {@code 2024-02-14 24:30} is 15 February (oracle {@code agenda/calendar-edges.org} and
 * {@code agenda/past-midnight.org}).
 */
record DateText(int year, int month, int dayOfMonth, int hour, int minute) {
  private static final Pattern DATE =
      Pattern.compile(
          "([0-9]{4})-([0-9]{2})-([0-9]{2})(?: +[^\\]+0-9>\\r\\n -]+)?"
              + "(?: +([0-9]{1,2}):([0-9]{2}))?");

  /** Reads the text of a timestamp without its opening bracket. */
  static Optional<DateText> read(String text) {
    Matcher date = DATE.matcher(text);
    return date.lookingAt()
        ? Optional.of(
            new DateText(
                Integer.parseInt(date.group(1)),
                Integer.parseInt(date.group(2)),
                Integer.parseInt(date.group(3)),
                date.group(4) == null ? 0 : Integer.parseInt(date.group(4)),
                date.group(5) == null ? 0 : Integer.parseInt(date.group(5))))
        : Optional.empty();
  }

  /** Returns the day of the date alone, counted from 1970-01-01. */
  long day() {
    return day(12L * year + month - 1, dayOfMonth);
  }

  /** Returns the day of the date and time together: midnight and later belong to the next one. */
  long dayWithTime() {
    return day() + (60L * hour + minute) / (24 * 60);
  }

  /** Returns whether the digits are a date of the calendar. */
  boolean inCalendar() {
    LocalDate date = LocalDate.ofEpochDay(day());
    return date.getYear() == year
        && date.getMonthValue() == month
        && date.getDayOfMonth() == dayOfMonth;
  }

  /**
   * Returns a day given by a month, counted from January of year 0, and a day of that month, which
   * overflows into the next month when it is missing there.
   */
  static long day(long months, int dayOfMonth) {
    return LocalDate.of(Math.toIntExact(Math.floorDiv(months, 12L)), 1, 1)
            .plusMonths(Math.floorMod(months, 12L))
            .toEpochDay()
        + dayOfMonth
        - 1;
  }
}
