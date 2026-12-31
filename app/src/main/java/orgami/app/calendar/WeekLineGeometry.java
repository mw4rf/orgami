package orgami.app.calendar;

import orgami.app.calendar.layout.DayPart;

/**
 * Where days and minutes are in a week by lines, in whole pixels: a {@link GridGeometry} turned by
 * a quarter. The origin is the midnight that starts the first day, at the top of its line. A day
 * has 24 hours, whatever a time zone does.
 *
 * @param height of all the lines
 * @param days 1 or more
 */
record WeekLineGeometry(double height, int days, double hourWidth) {
  double width() {
    return 24 * hourWidth;
  }

  /** Returns where the line of a day starts; for the number of days, where the last one ends. */
  double y(int day) {
    return Math.round(day * height / days);
  }

  double height(int day) {
    return y(day + 1) - y(day);
  }

  double x(double minute) {
    return Math.round(minute * hourWidth / 60);
  }

  /** Returns the minute of the day at a place, inside the day whatever the place. */
  double minuteAt(double x) {
    return Math.clamp(x / hourWidth * 60, 0, DayPart.DAY_MINUTES);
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
