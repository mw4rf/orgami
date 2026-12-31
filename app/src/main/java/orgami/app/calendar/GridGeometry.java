package orgami.app.calendar;

import orgami.app.calendar.layout.HourSpan;

/**
 * Where days and minutes are, in whole pixels. The origin is the first hour of the first day, at
 * the left edge of the control. A day has 24 hours, whatever a time zone does.
 *
 * @param left where the first day starts
 * @param right where the last day ends
 * @param days 1 or more
 * @param hours those that have a place; what is outside is at their edge
 */
record GridGeometry(double left, double right, int days, double hourHeight, HourSpan hours) {
  /** Days with all their hours. */
  GridGeometry(double left, double right, int days, double hourHeight) {
    this(left, right, days, hourHeight, HourSpan.DAY);
  }

  double height() {
    return hours.length() / 60 * hourHeight;
  }

  /** Returns where a day starts; for the number of days, where the last one ends. */
  double x(int day) {
    return left + Math.round(day * (right - left) / days);
  }

  double width(int day) {
    return x(day + 1) - x(day);
  }

  double y(double minute) {
    return Math.round((hours.clamp(minute) - hours.from()) * hourHeight / 60);
  }

  /** Returns the minute of the day at a height, inside the hours whatever the height. */
  double minuteAt(double y) {
    return hours.clamp(hours.from() + y / hourHeight * 60);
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
