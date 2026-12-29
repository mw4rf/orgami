package orgami.engine.agenda;

import java.time.LocalDate;

/**
 * The days on which a timestamp with a repeater is repeated. The three kinds of repeaters, {@code
 * +}, {@code ++} and {@code .+}, give the same ones: they only differ when an entry is done.
 *
 * <p>A step that lands on a missing day of a month overflows into the next month, and every step is
 * counted from the first date, so the overflow does not last: 31 January {@code +1m} gives 2 March,
 * then 31 March. Hours are counted without a time zone, from the hour of the timestamp, its minutes
 * left out; a day with several repeats has one (oracle {@code agenda/calendar-edges.org}, {@code
 * agenda/repeaters-*.org}).
 *
 * @param start the first date; only its hour counts, not the day to which a late hour belongs
 * @param amount 0 for a repeater without effect, such as {@code +0d}: there is then one day only,
 *     the one to which the date and its hour together belong
 * @param unit {@code h}, {@code d}, {@code w}, {@code m} or {@code y}
 */
record Repetition(DateText start, long amount, char unit) {

  /** Returns whether a day, counted from 1970-01-01, is the first date or a repeat. */
  boolean occursOn(long day) {
    if (amount == 0) {
      return day == start.dayWithTime();
    }
    long elapsed = day - start.day();
    if (elapsed <= 0) {
      return elapsed == 0;
    }
    return switch (unit) {
      case 'h' -> {
        // Hours at the start of the day since the last repeat before it.
        long since = Math.floorMod(24 * elapsed - start.hour(), amount);
        yield since == 0 || amount - since < 24;
      }
      case 'd' -> elapsed % amount == 0;
      case 'w' -> elapsed % (7 * amount) == 0;
      case 'm' -> occursEvery(amount, day);
      default -> occursEvery(12 * amount, day);
    };
  }

  /**
   * An overflow goes at most three days into the next month, so a repeat comes from the month of
   * the day or from the one before it.
   */
  private boolean occursEvery(long months, long day) {
    LocalDate date = LocalDate.ofEpochDay(day);
    long first = 12L * start.year() + start.month() - 1;
    long month = 12L * date.getYear() + date.getMonthValue() - 1;
    for (long from = month - 1; from <= month; from++) {
      if (from > first
          && (from - first) % months == 0
          && DateText.day(from, start.dayOfMonth()) == day) {
        return true;
      }
    }
    return false;
  }
}
