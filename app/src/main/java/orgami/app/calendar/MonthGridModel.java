package orgami.app.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import orgami.app.model.AgendaList;

/**
 * What a month shows. Immutable, and made in the background by a {@link MonthGridRequest}.
 *
 * @param days six weeks, the first of which has the first day of the month; none before the first
 *     model is there
 * @param rows every entry of the days, for {@link orgami.app.model.EntryMatches#between}
 * @param today the day that is marked as such
 */
public record MonthGridModel(
    YearMonth month, List<MonthDay> days, AgendaList rows, LocalDate today) {
  /** Always, so that a week has the same height in every month. */
  public static final int WEEKS = 6;

  /** A grid without a day. */
  public static final MonthGridModel EMPTY =
      new MonthGridModel(
          YearMonth.from(LocalDate.EPOCH), List.of(), AgendaList.EMPTY, LocalDate.EPOCH);

  public MonthGridModel {
    days = List.copyOf(days);
  }

  /** Returns the place of a day, or -1. */
  int indexOf(LocalDate day) {
    long index = days.isEmpty() ? -1 : day.toEpochDay() - days.getFirst().date().toEpochDay();
    return index >= 0 && index < days.size() ? (int) index : -1;
  }

  boolean isInMonth(LocalDate day) {
    return YearMonth.from(day).equals(month);
  }

  /**
   * Returns the number of the ISO week that has most of the seven days from a day on, which is that
   * of their Thursday. If weeks start on a Monday, it is the ISO week itself.
   */
  static int weekNumber(LocalDate first) {
    return first
        .with(TemporalAdjusters.nextOrSame(DayOfWeek.THURSDAY))
        .get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
  }
}
