package orgami.engine.journal;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import orgami.engine.preferences.NotePeriod;

/**
 * A week, a month or a year of the journal. Immutable; two periods of the same days with the same
 * start of the week are equal.
 *
 * <p>A week has seven days from {@code agenda.week_start}. It is a week of ISO 8601 only if that is
 * Monday, while the note of a week always is that of an ISO week: {@link #isoWeek} says which one,
 * and {@link #isIsoWeek} whether both have the same days. The words for a period are for who shows
 * it.
 *
 * @param first its first day
 * @param weekStart the first day of a week, also for the weeks by which a month is shown
 */
public record JournalPeriod(NotePeriod kind, LocalDate first, DayOfWeek weekStart) {
  /**
   * @throws IllegalArgumentException if no period of this kind starts on that day
   */
  public JournalPeriod {
    Objects.requireNonNull(weekStart);
    if (!first.equals(start(kind, first, weekStart))) {
      throw new IllegalArgumentException("not the first day of a period");
    }
  }

  /**
   * The number of an ISO week.
   *
   * @param year that of the week, which may be another one than that of some of its days
   */
  public record IsoWeek(int year, int number) {}

  /** Returns the period that has a day. */
  public static JournalPeriod of(NotePeriod kind, LocalDate day, DayOfWeek weekStart) {
    return new JournalPeriod(kind, start(kind, day, weekStart), weekStart);
  }

  private static LocalDate start(NotePeriod kind, LocalDate day, DayOfWeek weekStart) {
    return kind == NotePeriod.WEEK
        ? day.with(TemporalAdjusters.previousOrSame(weekStart))
        : kind.start(day);
  }

  /** Returns its last day, which is in it. */
  public LocalDate last() {
    return next().first.minusDays(1);
  }

  public boolean contains(LocalDate day) {
    return !day.isBefore(first) && day.isBefore(next().first);
  }

  public JournalPeriod next() {
    return new JournalPeriod(
        kind,
        switch (kind) {
          case WEEK -> first.plusWeeks(1);
          case MONTH -> first.plusMonths(1);
          case YEAR -> first.plusYears(1);
        },
        weekStart);
  }

  public JournalPeriod previous() {
    return of(kind, first.minusDays(1), weekStart);
  }

  /** Returns the first day that is shown: that of the first week of a month, else its own. */
  public LocalDate firstShown() {
    return kind == NotePeriod.MONTH ? start(NotePeriod.WEEK, first, weekStart) : first;
  }

  /** Returns the last day that is shown: that of the last week of a month, else its own. */
  public LocalDate lastShown() {
    return kind == NotePeriod.MONTH ? of(NotePeriod.WEEK, last(), weekStart).last() : last();
  }

  /**
   * Returns the periods one level down, in order: the months of a year, the weeks that have a day
   * of a month, of which the first and the last one may have days of other months, and none for a
   * week.
   */
  public List<JournalPeriod> parts() {
    if (kind == NotePeriod.WEEK) {
      return List.of();
    }
    NotePeriod smaller = kind == NotePeriod.YEAR ? NotePeriod.MONTH : NotePeriod.WEEK;
    return Stream.iterate(
            of(smaller, first, weekStart), part -> !part.first.isAfter(last()), JournalPeriod::next)
        .toList();
  }

  /**
   * Returns the day whose period has the note of this one. For a week it is the fourth day, so that
   * the ISO week is the one that has most of its days, four or more.
   */
  public LocalDate dayOfNote() {
    return kind == NotePeriod.WEEK ? first.plusDays(3) : first;
  }

  /** Returns the ISO week whose note is that of a week; for a longer period that of its start. */
  public IsoWeek isoWeek() {
    LocalDate day = dayOfNote();
    return new IsoWeek(
        day.get(IsoFields.WEEK_BASED_YEAR), day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
  }

  /** Whether this is a week with the days of an ISO week, those that its note is about. */
  public boolean isIsoWeek() {
    return kind == NotePeriod.WEEK && first.getDayOfWeek() == DayOfWeek.MONDAY;
  }
}
