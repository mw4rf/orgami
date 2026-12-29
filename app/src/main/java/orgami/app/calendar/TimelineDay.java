package orgami.app.calendar;

import java.time.LocalDate;
import java.util.List;

/**
 * What a timeline shows of one day. Immutable.
 *
 * @param items in the order of the agenda; none for today only
 */
public record TimelineDay(LocalDate date, List<GridItem> items) {
  public TimelineDay {
    items = List.copyOf(items);
  }
}
