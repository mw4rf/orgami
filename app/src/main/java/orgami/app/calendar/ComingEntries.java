package orgami.app.calendar;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.theme.Tint;
import orgami.app.write.DateDraft.Times;
import orgami.app.write.SelectedEntry;
import orgami.app.write.TimeBlock;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.timestamp.ClockTime;

/**
 * Entries of a list that the user holds over a calendar, and how it shows where they would be: as
 * one chip, whatever their number. Immutable.
 *
 * @param rows at least one
 * @param tint the colour of the chip
 * @param defaultLength the minutes given to an entry that has no range, 0 for no end
 */
public record ComingEntries(List<EntryRow> rows, Tint tint, int defaultLength) {
  public ComingEntries {
    rows = List.copyOf(rows);
  }

  /** Returns rows that are held, as the preferences have them. */
  public static ComingEntries of(List<EntryRow> rows, Preferences preferences) {
    return new ComingEntries(
        rows,
        rows.size() == 1 ? EntryColors.of(preferences).of(rows.getFirst().entry()) : Tint.NEUTRAL,
        TimeBlock.addedMinutes(preferences));
  }

  /** Returns the item to draw at a place. */
  GridItem item(TimeBlock block, Messages messages, DateWords words) {
    Optional<EntryRow> only = rows.size() == 1 ? Optional.of(rows.getFirst()) : Optional.empty();
    String time =
        only.flatMap(row -> block.times(new SelectedEntry(row.entry()), defaultLength))
            .map(times -> words.time(times.start(), times.end()))
            .or(() -> block.start().map(start -> words.time(start, Optional.empty())))
            .orElse("");
    return GridItem.coming(
        only, only.map(EntryRow::plainTitle).orElseGet(() -> title(messages)), tint, time);
  }

  private String title(Messages messages) {
    return messages.count("inspector.several", rows.size());
  }

  /** Returns the time from the first start to the last end if there is one, or the day. */
  Slot slot(TimeBlock block) {
    if (block.start().isEmpty()) {
      return Slot.day(block.day());
    }
    List<Times> times =
        rows.stream()
            .flatMap(row -> block.times(new SelectedEntry(row.entry()), defaultLength).stream())
            .toList();
    int start = times.stream().mapToInt(one -> one.start().toMinutes()).min().orElseThrow();
    OptionalInt end =
        times.stream().flatMap(one -> one.end().stream()).mapToInt(ClockTime::toMinutes).max();
    LocalDateTime midnight = block.day().atStartOfDay();
    return new Slot(
        midnight.plusMinutes(start),
        end.isPresent() ? Optional.of(midnight.plusMinutes(end.getAsInt())) : Optional.empty());
  }
}
