package orgami.app.calendar;

import orgami.app.calendar.layout.DayPart;

/**
 * Where days and minutes are, in whole pixels. The origin is the midnight that starts the first
 * day, at the left edge of the control. A day has 24 hours, whatever a time zone does.
 *
 * @param left where the first day starts
 * @param right where the last day ends
 * @param days 1 or more
 */
record GridGeometry(double left, double right, int days, double hourHeight) {
  double height() {
    return 24 * hourHeight;
  }

  /** Returns where a day starts; for the number of days, where the last one ends. */
  double x(int day) {
    return left + Math.round(day * (right - left) / days);
  }

  double width(int day) {
    return x(day + 1) - x(day);
  }

  double y(double minute) {
    return Math.round(minute * hourHeight / 60);
  }

  /** Returns the minute of the day at a height, inside the day whatever the height. */
  double minuteAt(double y) {
    return Math.clamp(y / hourHeight * 60, 0, DayPart.DAY_MINUTES);
  }

  /** Returns the day at a place, the nearest one outside the days. */
  int dayAt(double x) {
    int day = 0;
    while (day < days - 1 && x >= x(day + 1)) {
      day++;
    }
    return day;
  }
}
