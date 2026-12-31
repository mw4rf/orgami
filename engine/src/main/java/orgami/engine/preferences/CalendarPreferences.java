package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code calendar}: the events of the calendar of the system and of calendar files, shown
 * beside the entries and never written anywhere (DEC-040, DEC-041).
 *
 * @param systemEvents whether they are asked for at all
 * @param systemCalendars names of the only calendars whose events are shown; empty for all
 * @param ics iCalendar files, and folders with such files, whose events are shown too; a path may
 *     start with {@code ~}, or at the folder of the preferences
 */
public record CalendarPreferences(
    boolean systemEvents,
    List<String> systemCalendars,
    List<String> ics,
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
          CalendarHours.DEFAULTS,
          CalendarWeek.DEFAULTS,
          CalendarMonth.DEFAULTS,
          CalendarList.DEFAULTS,
          CalendarYear.DEFAULTS,
          CalendarEntries.DEFAULTS,
          CalendarGestures.DEFAULTS);

  public CalendarPreferences {
    systemCalendars = List.copyOf(systemCalendars);
    ics = List.copyOf(ics);
  }
}
