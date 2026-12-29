package orgami.app.calendar;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import orgami.app.calendar.layout.TimedOccurrence;

/**
 * What a time grid shows of one day. Immutable.
 *
 * @param timed what touches the day and has a time, also what began the day before
 * @param allDay what has no time, in the order of the agenda, a repeat due today last
 * @param deadlines with a time or not, in the same order
 */
public record GridDay(
    LocalDate date,
    List<TimedOccurrence<GridItem>> timed,
    List<GridItem> allDay,
    List<GridItem> deadlines) {
  public GridDay {
    timed = List.copyOf(timed);
    allDay = List.copyOf(allDay);
    deadlines = List.copyOf(deadlines);
  }

  public int count() {
    return timed.size() + allDay.size() + deadlines.size();
  }

  /** Returns everything, from the top. */
  Stream<GridItem> items() {
    return Stream.of(allDay.stream(), deadlines.stream(), timed.stream().map(TimedOccurrence::key))
        .flatMap(items -> items);
  }

  boolean contains(GridItem item) {
    return allDay.contains(item)
        || deadlines.contains(item)
        || timed.stream().anyMatch(occurrence -> occurrence.key() == item);
  }
}
