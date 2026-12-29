package orgami.app.calendar;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The lines of a timeline from its first to its last one, a heading and then the entries for each
 * day, and where they are, in whole pixels from the top. Immutable. It is made anew with each
 * model, in a time that depends on the number of days only.
 */
final class TimelineGeometry {
  private final TimelineModel model;
  private final List<TimelineDay> days;
  private final double heading;
  private final double row;

  /** For each day the number of its first line, then the number of lines. */
  private final int[] lines;

  /** For each day its top, then the height of the whole. */
  private final double[] tops;

  /**
   * @param heading the height of the heading of a day
   * @param row the height of an entry
   */
  TimelineGeometry(TimelineModel model, double heading, double row) {
    this.model = model;
    this.days = model.days();
    this.heading = heading;
    this.row = row;
    lines = new int[days.size() + 1];
    tops = new double[days.size() + 1];
    for (int i = 0; i < days.size(); i++) {
      int items = days.get(i).items().size();
      lines[i + 1] = lines[i] + 1 + items;
      tops[i + 1] = tops[i] + heading + items * row;
    }
  }

  double headingHeight() {
    return heading;
  }

  double rowHeight() {
    return row;
  }

  int size() {
    return lines[days.size()];
  }

  double height() {
    return tops[days.size()];
  }

  /** Returns the number of the day of a line. */
  int dayOf(int line) {
    int found = Arrays.binarySearch(lines, line);
    return found >= 0 ? found : -found - 2;
  }

  TimelineDay day(int line) {
    return days.get(dayOf(line));
  }

  int headingOf(int line) {
    return lines[dayOf(line)];
  }

  boolean isHeading(int line) {
    return headingOf(line) == line;
  }

  /** Returns the entry of a line, nothing for a heading. */
  Optional<GridItem> item(int line) {
    int day = dayOf(line);
    int place = line - lines[day] - 1;
    return place < 0 ? Optional.empty() : Optional.of(days.get(day).items().get(place));
  }

  double top(int line) {
    int day = dayOf(line);
    int place = line - lines[day] - 1;
    return tops[day] + (place < 0 ? 0 : heading + place * row);
  }

  double bottom(int line) {
    return top(line) + heightOf(line);
  }

  double heightOf(int line) {
    return isHeading(line) ? heading : row;
  }

  /** Returns the line at a position; the first or the last one for a position outside, or -1. */
  int at(double y) {
    if (days.isEmpty()) {
      return -1;
    }
    int found = Arrays.binarySearch(tops, y);
    int day = Math.clamp(found >= 0 ? found : -found - 2, 0, days.size() - 1);
    double inDay = y - tops[day] - heading;
    int place = inDay < 0 ? 0 : 1 + (int) (inDay / row);
    return Math.min(lines[day] + place, lines[day + 1] - 1);
  }

  /** Returns the heading of a day, or -1. */
  int indexOf(LocalDate day) {
    int index = model.indexOf(day);
    return index < 0 ? -1 : lines[index];
  }

  /** Returns the line where the cursor is, or -1. */
  int indexOf(GridCursor cursor) {
    int first = cursor.day().map(this::indexOf).orElse(-1);
    if (first < 0 || cursor.item().isEmpty()) {
      return first;
    }
    int place = day(first).items().indexOf(cursor.item().get());
    return place < 0 ? -1 : first + 1 + place;
  }
}
