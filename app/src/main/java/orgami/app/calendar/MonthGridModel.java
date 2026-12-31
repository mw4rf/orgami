package orgami.app.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Set;
import orgami.app.model.AgendaList;
import orgami.engine.preferences.CalendarGestures;
import orgami.engine.preferences.CalendarMonth;
import orgami.engine.preferences.Preferences;

/**
 * What a month shows. Immutable, and made in the background by a {@link MonthGridRequest}.
 *
 * @param days whole weeks, the first of which has the first day of the month: six, or as many as
 *     the month needs if the preferences want no more; none before the first model is there. Those
 *     of other months, and those of a weekend that is left out, are there too, without an entry if
 *     they are not {@link #isShown shown}
 * @param rows every entry of the days, for {@link orgami.app.model.EntryMatches#between}
 * @param today the day that is marked as such
 * @param look the preferences that say how the month looks, and what the mouse does there
 */
public record MonthGridModel(
    YearMonth month, List<MonthDay> days, AgendaList rows, LocalDate today, Look look) {
  /**
   * The preferences of a month.
   *
   * @param shaded the days of the week that have a shade
   * @param hidden those that have no column
   */
  public record Look(
      CalendarMonth month,
      CalendarGestures gestures,
      Set<DayOfWeek> shaded,
      Set<DayOfWeek> hidden) {
    static final Look DEFAULTS =
        new Look(CalendarMonth.DEFAULTS, CalendarGestures.DEFAULTS, Set.of(), Set.of());

    static Look of(Preferences preferences) {
      return new Look(
          preferences.calendar().month(),
          preferences.calendar().gestures(),
          preferences.calendar().shadedDays(),
          preferences.calendar().hiddenInMonth());
    }

    /** Whether a day has a cell in a month. */
    boolean shows(LocalDate day, YearMonth in) {
      return !hidden.contains(day.getDayOfWeek())
          && (month.otherMonths() == CalendarMonth.OtherMonths.PALE
              || YearMonth.from(day).equals(in));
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

  /**
   * Whether a day has a cell, if it is one of the days: one of another month or of the weekend may
   * have none.
   */
  boolean isShown(LocalDate day) {
    return look.shows(day, month);
  }

  /** Whether the days of the week of one of the seven columns have a cell. */
  boolean hasColumn(int column) {
    return days.isEmpty() || !isLeftOut(days.get(column).date());
  }

  private boolean isLeftOut(LocalDate day) {
    return look.hidden().contains(day.getDayOfWeek());
  }

  /** Returns a day, or the first one after it (before it, if the step is -1) that has a column. */
  LocalDate withColumn(LocalDate day, int step) {
    LocalDate found = day;
    while (isLeftOut(found)) {
      found = found.plusDays(step);
    }
    return found;
  }

  /** Returns a day, or one near it in its month that has a column. */
  LocalDate withColumn(LocalDate day) {
    LocalDate after = withColumn(day, 1);
    return YearMonth.from(after).equals(YearMonth.from(day)) ? after : withColumn(day, -1);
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
