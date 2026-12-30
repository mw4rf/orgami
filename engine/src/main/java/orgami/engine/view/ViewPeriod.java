package orgami.engine.view;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
import orgami.engine.clock.ClockedTime;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.Preferences;
import orgami.engine.query.DateField;
import orgami.engine.query.DateTest;
import orgami.engine.query.Query;
import orgami.engine.query.QueryMatcher;
import orgami.engine.query.TagGroups;

/**
 * The days that a block is about, and which date of an entry they concern: {@code
 * closed:last-month}, {@code clocked:2026-01..2026-03}. Immutable.
 *
 * @param field the date; nothing for the clock lines
 * @param dates a day or a period, never {@code any} or {@code none}
 */
public record ViewPeriod(Optional<DateField> field, DateTest dates) {
  private static final String CLOCKED = "clocked";

  public ViewPeriod {
    if (dates instanceof DateTest.Presence) {
      throw new IllegalArgumentException("no period");
    }
  }

  /** Reads a period as a block has it; nothing if it is none. */
  public static Optional<ViewPeriod> parse(String text) {
    int colon = text.indexOf(':');
    if (colon < 0) {
      return Optional.empty();
    }
    String name = text.substring(0, colon);
    Optional<DateField> field =
        Stream.of(DateField.values()).filter(date -> date.filter().equals(name)).findFirst();
    if (field.isEmpty() && !name.equals(CLOCKED)) {
      return Optional.empty();
    }
    return DateTest.parse(text.substring(colon + 1))
        .filter(dates -> !(dates instanceof DateTest.Presence))
        .map(dates -> new ViewPeriod(field, dates));
  }

  /** Returns its spelling in the preferences. */
  public String print() {
    return field.map(DateField::filter).orElse(CLOCKED) + ":" + dates.print();
  }

  /** Returns the same date of the entries on other days. */
  public ViewPeriod with(DateTest other) {
    return new ViewPeriod(field, other);
  }

  /** Returns the only time that counts in clock lines; nothing if the period is about a date. */
  Optional<ClockedTime.Period> clocked(LocalDate today, DayOfWeek weekStart) {
    return field.isPresent()
        ? Optional.empty()
        : dates
            .days(today, weekStart)
            .map(days -> ClockedTime.Period.ofDays(days.first(), days.last()));
  }

  /** Tells which entries are listed: for clock lines, those with some time in the period. */
  Predicate<EntryInfo> matcher(Preferences preferences, LocalDate today) {
    if (field.isPresent()) {
      return new QueryMatcher(
          new Query.Dated(field.get(), dates), preferences, TagGroups.NONE, today);
    }
    Optional<ClockedTime.Period> time = clocked(today, preferences.agenda().weekStart());
    // A range that ends before it starts has no day, hence no entry.
    return entry -> time.isPresent() && ClockedTime.of(entry, time) > 0;
  }
}
