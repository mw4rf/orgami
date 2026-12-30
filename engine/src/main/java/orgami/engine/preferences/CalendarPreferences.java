package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code calendar}: the events of the calendar of the system, shown beside the entries and
 * never written anywhere (DEC-040).
 *
 * @param systemEvents whether they are asked for at all
 * @param systemCalendars names of the only calendars whose events are shown; empty for all
 */
public record CalendarPreferences(boolean systemEvents, List<String> systemCalendars) {
  public static final CalendarPreferences DEFAULTS = new CalendarPreferences(false, List.of());

  public CalendarPreferences {
    systemCalendars = List.copyOf(systemCalendars);
  }
}
