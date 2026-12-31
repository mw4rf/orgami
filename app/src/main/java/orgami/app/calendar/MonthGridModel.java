package orgami.app.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import orgami.app.model.AgendaList;
import orgami.engine.preferences.CalendarGestures;
import orgami.engine.preferences.CalendarMonth;
import orgami.engine.preferences.Preferences;

/**
 * What a month shows. Immutable, and made in the background by a {@link MonthGridRequest}.
 *
 * @param days whole weeks, the first of which has the first day of the month: six, or as many as
 *     the month needs if the preferences want no more; none before the first model is there. Those
 *     of other months are there too, without an entry if they are not {@link #isShown shown}
 * @param rows every entry of the days, for {@link orgami.app.model.EntryMatches#between}
 * @param today the day that is marked as such
 * @param look the preferences that say how the month looks, and what the mouse does there
 */
public record MonthGridModel(
    YearMonth month, List<MonthDay> days, AgendaList rows, LocalDate today, Look look) {
  /** The preferences of a month. */
  public record Look(CalendarMonth month, CalendarGestures gestures) {
    static final Look DEFAULTS = new Look(CalendarMonth.DEFAULTS, CalendarGestures.DEFAULTS);

    static Look of(Preferences preferences) {
      return new Look(preferences.calendar().month(), preferences.calendar().gestures());
    }
  }

  /** The most weeks, always shown by default, so that one has the same height in every month. */
  public static final int WEEKS = 6;

  /** A grid without a day. */
  public static final MonthGridModel EMPTY =
      new MonthGridModel(
          YearMonth.from(LocalDate.EPOCH), List.of(), AgendaList.EMPTY, LocalDate.EPOCH);

  public MonthGridModel {
    days = List.copyOf(days);
  }

  /** A month that looks as the preferences have it by default. */
  public MonthGridModel(YearMonth month, List<MonthDay> days, AgendaList rows, LocalDate today) {
    this(month, days, rows, today, Look.DEFAULTS);
  }

  /** Returns the place of a day among the days, or -1 if it is not shown. */
  int indexOf(LocalDate day) {
    long index = days.isEmpty() ? -1 : day.toEpochDay() - days.getFirst().date().toEpochDay();
    return index >= 0 && index < days.size() && isShown(day) ? (int) index : -1;
  }

  /** Whether a day has a cell, if it is one of the days: one of another month may have none. */
  boolean isShown(LocalDate day) {
    return isInMonth(day) || look.month().otherMonths() == CalendarMonth.OtherMonths.PALE;
  }

  /** Returns how many weeks there are. */
  int weeks() {
    return days.size() / 7;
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
