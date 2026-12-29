package orgami.app.calendar;

import java.time.LocalDate;
import java.util.List;

/**
 * What a month shows of one day. Immutable.
 *
 * @param items in the order of the agenda
 */
public record MonthDay(LocalDate date, List<GridItem> items) {
  public MonthDay {
    items = List.copyOf(items);
  }
}
