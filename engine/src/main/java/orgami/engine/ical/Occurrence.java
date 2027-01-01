package orgami.engine.ical;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import orgami.engine.query.Days;

/**
 * One time that an event of a calendar takes place, in the time zone of the user.
 *
 * @param title may be empty
 * @param end not before {@code start}; for whole days, the midnight after the last one
 * @param notes never empty if there are any; the lines are separated by {@code \n}
 * @param address as written, not checked to be one: nothing may open it without a look at it
 */
public record Occurrence(
    String title,
    Optional<String> place,
    LocalDateTime start,
    LocalDateTime end,
    boolean wholeDay,
    Optional<String> notes,
    Optional<String> address) {
  /** One that has no notes and no address. */
  public Occurrence(
      String title,
      Optional<String> place,
      LocalDateTime start,
      LocalDateTime end,
      boolean wholeDay) {
    this(title, place, start, end, wholeDay, Optional.empty(), Optional.empty());
  }

  /** Returns the days that it touches: one that ends at midnight does not touch the next. */
  public Days days() {
    LocalDate last = end.toLocalDate();
    boolean atMidnight = end.isAfter(start) && end.equals(last.atStartOfDay());
    return new Days(start.toLocalDate(), atMidnight ? last.minusDays(1) : last);
  }

  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Occurrence[wholeDay=" + wholeDay + "]";
  }
}
