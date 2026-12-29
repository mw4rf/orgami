package orgami.app.calendar;

/** Where the days of a month are, in whole pixels: seven columns, a row for each week. */
record MonthGeometry(double left, double top, double right, double bottom) {
  double x(int column) {
    return left + Math.round(column * (right - left) / 7);
  }

  double y(int week) {
    return top + Math.round(week * (bottom - top) / MonthGridModel.WEEKS);
  }

  /** Returns the index of the day at a place, that of the nearest one outside the days. */
  int dayAt(double x, double y) {
    int column = 0;
    while (column < 6 && x >= x(column + 1)) {
      column++;
    }
    int week = 0;
    while (week < MonthGridModel.WEEKS - 1 && y >= y(week + 1)) {
      week++;
    }
    return 7 * week + column;
  }
}
