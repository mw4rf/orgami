package orgami.app.model;

import java.time.LocalDate;
import java.util.Set;
import orgami.app.i18n.Messages;

/**
 * What small days are marked with, wherever they stand: a day that has entries has a dot, a day
 * that has a note a turned corner. Immutable.
 *
 * @param entries the days that have entries
 * @param filtered whether only the entries of a filter count
 * @param closed whether an entry counts on the day it was closed too
 * @param notes the days that have a note
 */
public record DayMarks(
    Set<LocalDate> entries, boolean filtered, boolean closed, Set<LocalDate> notes) {
  public static final DayMarks NONE = new DayMarks(Set.of(), false, false, Set.of());

  public DayMarks {
    entries = Set.copyOf(entries);
    notes = Set.copyOf(notes);
  }

  /** Returns the name of a day with what its marks say, for who does not see them. */
  public String spoken(Messages messages, String name, LocalDate day) {
    String withEntries = entries.contains(day) ? messages.text(entriesKey(), name) : name;
    return notes.contains(day) ? messages.text("month.day-with-note", withEntries) : withEntries;
  }

  private String entriesKey() {
    if (filtered) {
      return closed ? "month.day-with-entries.filtered-closed" : "month.day-with-entries.filtered";
    }
    return closed ? "month.day-with-entries.closed" : "month.day-with-entries";
  }
}
