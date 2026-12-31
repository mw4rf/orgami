package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.NONE;
import static orgami.app.views.preferences.Declaring.span;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import orgami.engine.preferences.AgendaPreferences;

/**
 * Calendar: the table {@code [calendar]}, and the keys of {@code [agenda]} on the days, the hours
 * and the colours of the calendar.
 */
final class CalendarPages {
  private CalendarPages() {}

  static List<Page> pages() {
    return List.of(display(), others());
  }

  private static Page display() {
    AgendaPreferences defaults = NONE.agenda();
    return Page.of(
        Category.CALENDAR,
        "calendar/display",
        Block.of(
            "days",
            span(
                    "agenda.default_span",
                    false,
                    ((AgendaPreferences.NamedSpan) defaults.defaultSpan()).word())
                .withOrg("org-agenda-span"),
            Field.choice(
                    "agenda.week_start",
                    "week-start",
                    Stream.of(DayOfWeek.values())
                        .map(day -> day.name().toLowerCase(Locale.ROOT))
                        .toList(),
                    defaults.weekStart().name().toLowerCase(Locale.ROOT))
                .withOrg("org-agenda-start-on-weekday"),
            Field.whole("agenda.day_start_hour", defaults.dayStartHour()),
            Field.whole("agenda.day_end_hour", defaults.dayEndHour()),
            Field.whole("agenda.default_event_minutes", defaults.defaultEventMinutes())),
        Block.of(
            "colours",
            Field.choice(
                "agenda.color_by",
                "color-by",
                AgendaPreferences.ColorBy.values(),
                defaults.colorBy())));
  }

  private static Page others() {
    var defaults = NONE.calendar();
    return Page.of(
        Category.CALENDAR,
        "calendar/others",
        Block.of(
            "events",
            Part.fields(
                Field.flag("calendar.system_events", defaults.systemEvents()),
                Field.lines("calendar.system_calendars", defaults.systemCalendars()),
                Field.lines("calendar.ics", defaults.ics())),
            Part.other(context -> new StateLine(context.systemCalendar()))));
  }
}
