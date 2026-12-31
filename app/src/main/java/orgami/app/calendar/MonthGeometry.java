package orgami.app.calendar;

/**
 * Where the days of a month are, in whole pixels: seven columns, a row for each week. A band may be
 * under one of the weeks; those after it are lower by its height.
 *
 * @param weeks how many weeks there are, at least one
 * @param bottom that of the last week if there were no band
 * @param opened the week that has the band under it, -1 for none
 * @param band the height of the band, 0 without one
 */
record MonthGeometry(
    int weeks, double left, double top, double right, double bottom, int opened, double band) {
  double x(int column) {
    return left + Math.round(column * (right - left) / 7);
  }

  /** Returns where a week begins. */
  double y(int week) {
    return line(week) + (opened >= 0 && week > opened ? band : 0);
  }

  /** Returns where a week ends, which is where the band under it begins. */
  double end(int week) {
    return line(week + 1) + (opened >= 0 && week > opened ? band : 0);
  }

  private double line(int week) {
    return top + Math.round(week * (bottom - top) / weeks);
  }

  /**
   * Returns the index of the day at a place, that of the nearest one outside the days, and -1 on
   * the band, which is of no day.
   */
  int dayAt(double x, double y) {
    int column = 0;
    while (column < 6 && x >= x(column + 1)) {
      column++;
    }
    int week = 0;
    while (week < weeks - 1 && y >= y(week + 1)) {
      week++;
    }
    return week == opened && y >= end(week) ? -1 : 7 * week + column;
  }
}
