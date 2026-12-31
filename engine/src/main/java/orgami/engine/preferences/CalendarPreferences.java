package orgami.engine.preferences;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Set;

/**
 * Section {@code calendar}: what the calendar shows and how it opens, and the events of the
 * calendar of the system and of calendar files, shown beside the entries and never written anywhere
 * (DEC-040, DEC-041).
 *
 * @param systemEvents whether they are asked for at all
 * @param systemCalendars names of the only calendars whose events are shown; empty for all
 * @param ics iCalendar files, and folders with such files, whose events are shown too; a path may
 *     start with {@code ~}, or at the folder of the preferences
 * @param hiddenCalendars names of the calendars whose events are left out
 * @param allDayEvents whether the events of whole days are shown
 * @param eventsInLists whether the events are in the lists of days too, not only in the calendar
 * @param defaultView what the calendar shows as long as nothing was shown before
 * @param reopenAt which date it shows when it comes back
 * @param daysCount how many days {@link View#DAYS} has
 * @param planQuery the entries that the column of the calendar offers to give a date to
 * @param noteLine whether the calendar shows the line of the note of its period
 * @param weekendDays the days of the weekend, each once, Monday first; empty if there is none
 * @param shadeWeekends whether those days have a shade in every view that has days
 */
public record CalendarPreferences(
    boolean systemEvents,
    List<String> systemCalendars,
    List<String> ics,
    List<String> hiddenCalendars,
    boolean allDayEvents,
    boolean eventsInLists,
    View defaultView,
    ReopenAt reopenAt,
    int daysCount,
    String planQuery,
    boolean noteLine,
    List<DayOfWeek> weekendDays,
    boolean shadeWeekends,
    CalendarHours hours,
    CalendarWeek week,
    CalendarMonth month,
    CalendarList list,
    CalendarYear year,
    CalendarEntries entries,
    CalendarGestures gestures) {
  public static final CalendarPreferences DEFAULTS =
      new CalendarPreferences(
          false,
          List.of(),
          List.of(),
          List.of(),
          true,
          true,
          View.WEEK,
          ReopenAt.SAME_DAY,
          3,
          "todo:active and sched:none",
          true,
          List.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
          false,
          CalendarHours.DEFAULTS,
          CalendarWeek.DEFAULTS,
          CalendarMonth.DEFAULTS,
          CalendarList.DEFAULTS,
          CalendarYear.DEFAULTS,
          CalendarEntries.DEFAULTS,
          CalendarGestures.DEFAULTS);

  public CalendarPreferences {
    weekendDays = weekendDays.stream().distinct().sorted().toList();
    systemCalendars = List.copyOf(systemCalendars);
    ics = List.copyOf(ics);
    hiddenCalendars = List.copyOf(hiddenCalendars);
  }

  /** The days of the week that a week leaves out. */
  public Set<DayOfWeek> hiddenInWeek() {
    return hidden(week.showWeekends());
  }

  /** The days of the week that a month leaves out. */
  public Set<DayOfWeek> hiddenInMonth() {
    return hidden(month.showWeekends());
  }

  /** The days of the week that have a shade. */
  public Set<DayOfWeek> shadedDays() {
    return shadeWeekends ? Set.copyOf(weekendDays) : Set.of();
  }

  /** None if nothing would be left. */
  private Set<DayOfWeek> hidden(boolean shown) {
    return shown || weekendDays.size() == DayOfWeek.values().length
        ? Set.of()
        : Set.copyOf(weekendDays);
  }

  /** The views of the calendar. */
  public enum View implements PreferenceWord {
    DAY("day"),
    /** As many days as {@link CalendarPreferences#daysCount} says. */
    DAYS("days"),
    WEEK("week"),
    MONTH("month"),
    YEAR("year"),
    LIST("list");

    private final String word;

    View(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** Which date the calendar shows when it comes back. */
  public enum ReopenAt implements PreferenceWord {
    /** The date that was shown, but today if that was today, on another day. */
    SAME_DAY("same-day"),
    /** Always today. */
    TODAY("today"),
    /** Always the date that was shown. */
    LAST("last");

    private final String word;

    ReopenAt(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
