package orgami.app.calendar;

import java.time.LocalDate;
import java.util.Optional;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.write.SelectedEntry;
import orgami.engine.view.AgendaItem;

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

  /**
   * Returns the selected entry; an event or a reminder of the system is none. It has no chip of its
   * own if it is behind a "+N".
   */
  public Optional<EntryRow> row() {
    return more ? Optional.empty() : item.flatMap(GridItem::entry);
  }

  /**
   * Returns the line of the agenda that the entry is there for; what is of other calendars has
   * none.
   */
  public Optional<AgendaItem> reason() {
    return item.filter(on -> !on.isForeign()).map(GridItem::reason);
  }

  /**
   * Returns the selected entry for the commands that change entries. A repeat stands for its entry:
   * to complete it is to complete the entry, whose date then goes on (plan/FIDELITY.md, F02).
   */
  public Optional<SelectedEntry> entry() {
    return row().map(selected -> new SelectedEntry(selected.entry()));
  }
}
