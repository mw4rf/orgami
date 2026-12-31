package orgami.engine.journal;

import java.util.List;
import orgami.engine.preferences.JournalPreferences.Part;

/**
 * A part of a day.
 *
 * @param part what it is: one of orgami or a section of the user
 * @param lines in the order in which they are shown; see {@link DayJournal}
 */
public record DayPart(Part part, List<DayLine> lines) {
  public DayPart {
    lines = List.copyOf(lines);
  }

  /** Describes the size only: a name comes from the preferences (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "DayPart[lines=" + lines.size() + "]";
  }
}
