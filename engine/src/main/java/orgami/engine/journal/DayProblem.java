package orgami.engine.journal;

import orgami.engine.preferences.JournalPreferences.Part;
import orgami.engine.view.ViewProblem;

/**
 * A query of the preferences that finds nothing because it cannot be evaluated, and not because no
 * entry matches.
 *
 * @param part the section of the user whose query it is, or {@code under-way} for {@code
 *     ui.journal.under_way}, a part that may have other lines
 * @param reason what a view says of a block with this query: it is never about the sorting
 */
public record DayProblem(Part part, ViewProblem reason) {
  /** Describes the kind only: a query and a name are the user's (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "DayProblem[" + reason.getClass().getSimpleName() + "]";
  }
}
