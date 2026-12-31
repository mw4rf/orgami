package orgami.engine.journal;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.engine.index.EntryInfo;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.ViewResult;

/**
 * A line of a day: an entry, and why it is there.
 *
 * @param item what the agenda lists, if the line comes from it. A line of a query, of a clock, of a
 *     note taken or of the note of an earlier day has none
 * @param start the minute of the day, from 0 to 1439: that of the date, or that of the record in
 *     {@code done}; 0 for a clock started on an earlier day. Nothing if there is no time
 * @param end the minute at which it ends, which may be on the next day; nothing if it is not known
 * @param blocked whether it is to look pale, as in the views
 */
public record DayLine(
    EntryInfo entry,
    Optional<AgendaItem> item,
    DaySign sign,
    OptionalInt start,
    OptionalInt end,
    boolean blocked) {
  /** Returns the row that a view has for this line, for what shows the rows of views. */
  public ViewResult.Row row() {
    return new ViewResult.Row(entry, item, List.of(), blocked);
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "DayLine[item=" + item + ", sign=" + sign + ", start=" + start + "]";
  }
}
