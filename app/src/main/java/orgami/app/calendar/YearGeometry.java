package orgami.app.calendar;

/**
 * Where the twelve months of a year are, in whole pixels, from the top of the first one. All months
 * have the same size: a title, the names of the days, and six weeks.
 *
 * @param columns how many months are side by side
 * @param dayWidth the width of a day, at which a month has seven
 * @param rowHeight the height of a week, of the title and of the names of the days
 */
record YearGeometry(
    double left, int columns, double monthWidth, double dayWidth, double rowHeight) {
  /** The space between two months, in rows or days. */
  private static final double GAP = 1;

  private static final int ROWS = 8;

  /**
   * Chooses how many months are side by side: as many as make the days the largest. If the days are
   * then smaller than they may be, the year is higher than the room there is.
   *
   * @param least the smallest side of a day
   * @param most the largest height of a week
   */
  static YearGeometry of(double width, double height, double least, double most) {
    int best = 1;
    double size = 0;
    for (int columns : new int[] {1, 2, 3, 4, 6}) {
      double day = width / (columns * (7 + GAP));
      double row = height / (12.0 / columns * (ROWS + GAP));
      // Where the height is not enough anyway, more columns make the year less high.
      double possible = Math.min(day, Math.max(row, least));
      if (possible > size || possible == size && day >= least) {
        size = possible;
        best = columns;
      }
    }
    double monthWidth = Math.floor(width / best);
    double dayWidth = Math.floor(monthWidth / (7 + GAP));
    double rowHeight =
        Math.floor(Math.clamp(height / (12.0 / best * (ROWS + GAP)), least, Math.max(least, most)));
    double used = best * monthWidth;
    return new YearGeometry(
        Math.floor((width - used) / 2), best, monthWidth, Math.max(1, dayWidth), rowHeight);
  }

  double height() {
    return 12 / columns * monthHeight();
  }

  double monthHeight() {
    return Math.round((ROWS + GAP) * rowHeight);
  }

  /** Returns where the days of a month start, 0 for January. */
  double x(int month) {
    return left + month % columns * monthWidth + Math.floor((monthWidth - 7 * dayWidth) / 2);
  }

  double y(int month) {
    return month / columns * monthHeight();
  }

  /** Returns where a week starts from the top of its month. */
  double week(int week) {
    return (2 + week) * rowHeight;
  }
}
