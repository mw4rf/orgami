package orgami.app.calendar;

import orgami.app.calendar.layout.HourSpan;

/**
 * Where days and minutes are in a week by lines, in whole pixels: a {@link GridGeometry} turned by
 * a quarter. The origin is the first hour of the first day, at the top of its line. A day has 24
 * hours, whatever a time zone does.
 *
 * @param height of all the lines
 * @param days 1 or more
 * @param hours those that have a place; what is outside is at their edge
 */
record WeekLineGeometry(double height, int days, double hourWidth, HourSpan hours) {
  /** Days with all their hours. */
  WeekLineGeometry(double height, int days, double hourWidth) {
    this(height, days, hourWidth, HourSpan.DAY);
  }

  double width() {
    return hours.length() / 60 * hourWidth;
  }

  /** Returns where the line of a day starts; for the number of days, where the last one ends. */
  double y(int day) {
    return Math.round(day * height / days);
  }

  double height(int day) {
    return y(day + 1) - y(day);
  }

  double x(double minute) {
    return Math.round((hours.clamp(minute) - hours.from()) * hourWidth / 60);
  }

  /** Returns the minute of the day at a place, inside the hours whatever the place. */
  double minuteAt(double x) {
    return hours.clamp(hours.from() + x / hourWidth * 60);
  }

  /** Returns the day at a height, the nearest one outside the days. */
  int dayAt(double y) {
    int day = 0;
    while (day < days - 1 && y >= y(day + 1)) {
      day++;
    }
    return day;
  }

  /**
   * Returns the place in a line of what covers some of the columns of the overlap layout, which are
   * rows here. The rows share the height up to a most, and are in the middle of it.
   *
   * @param room the height that the rows may take, from the top of the line
   * @param most the height of a row that has all the room it wants
   */
  static Span rows(double room, double most, int column, int span, int columns) {
    double row = Math.min(most, room / columns);
    double first = (room - row * columns) / 2;
    double from = Math.round(first + row * column);
    return new Span(from, Math.round(first + row * (column + span)) - from);
  }

  /** A part of a height. */
  record Span(double from, double length) {}
}
