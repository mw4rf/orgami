package orgami.app.calendar;

import java.time.LocalDate;
import java.util.Optional;
import orgami.app.model.ListItem.EntryRow;

/**
 * Where the user is in a time grid.
 *
 * @param day nothing before the user has gone anywhere
 * @param item the entry on that day, if the user is on one
 * @param more whether the user is on a "+N" as a whole, of which {@code item} is only the first
 */
public record GridCursor(Optional<LocalDate> day, Optional<GridItem> item, boolean more) {
  static final GridCursor NONE = new GridCursor(Optional.empty(), Optional.empty(), false);

  static GridCursor on(LocalDate day) {
    return new GridCursor(Optional.of(day), Optional.empty(), false);
  }

  static GridCursor on(LocalDate day, GridItem item) {
    return new GridCursor(Optional.of(day), Optional.of(item), false);
  }

  static GridCursor on(LocalDate day, DayArrangement.Stop stop) {
    return new GridCursor(Optional.of(day), Optional.of(stop.first()), stop.more());
  }

  /** Returns the selected entry, which has no chip of its own if it is behind a "+N". */
  public Optional<EntryRow> row() {
    return more ? Optional.empty() : item.map(GridItem::row);
  }
}
