package orgami.engine.query;

import java.time.LocalDate;
import java.util.Optional;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.DiarySexp;
import orgami.orgcore.timestamp.OrgTimestamp;

/**
 * Consecutive days.
 *
 * @param first {@link LocalDate#MIN} if there is no first one
 * @param last included, not before {@code first}; {@link LocalDate#MAX} if there is no last one
 */
public record Days(LocalDate first, LocalDate last) {
  public Days {
    if (last.isBefore(first)) {
      throw new IllegalArgumentException("ends before it starts");
    }
  }

  static Days of(LocalDate day) {
    return new Days(day, day);
  }

  /**
   * Returns the days that a timestamp covers as written: a repeater adds none. A date that is not
   * in the calendar and a diary expression, for which see {@link ComputedDays}, have no day; a
   * range that ends before it starts, or at no day, has its first day only.
   */
  public static Optional<Days> of(OrgTimestamp stamp) {
    return switch (stamp) {
      case DateStamp date -> date.date().toLocalDate().map(Days::of);
      case DateRange range ->
          range
              .start()
              .date()
              .toLocalDate()
              .map(start ->
                  range
                      .end()
                      .date()
                      .toLocalDate()
                      .filter(end -> !end.isBefore(start))
                      .map(end -> new Days(start, end))
                      .orElseGet(() -> of(start)));
      case DiarySexp _ -> Optional.empty();
    };
  }

  public boolean overlaps(Days other) {
    return !first.isAfter(other.last) && !other.first.isAfter(last);
  }
}
