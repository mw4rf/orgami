package orgami.app.calendar;

import java.util.Set;

/**
 * Where the days of a month are, in whole pixels: seven columns, a row for each week. A column that
 * is left out has no width. A band may be under one of the weeks; those after it are lower by its
 * height.
 *
 * @param weeks how many weeks there are, at least one
 * @param bottom that of the last week if there were no band
 * @param opened the week that has the band under it, -1 for none
 * @param band the height of the band, 0 without one
 * @param without the columns that are left out, from 0 to 6, not all of them
 */
record MonthGeometry(
    int weeks,
    double left,
    double top,
    double right,
    double bottom,
    int opened,
    double band,
    Set<Integer> without) {
  /** Weeks with all their days. */
  MonthGeometry(
      int weeks, double left, double top, double right, double bottom, int opened, double band) {
    this(weeks, left, top, right, bottom, opened, band, Set.of());
  }

  /** Returns how many columns have a width. */
  int columns() {
    return 7 - without.size();
  }

  double x(int column) {
    long before = without.stream().filter(one -> one < column).count();
    return left + Math.round((column - before) * (right - left) / columns());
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
