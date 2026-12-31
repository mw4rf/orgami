package orgami.engine.ical;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import orgami.engine.ical.CalendarText.HolidayEvent;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.QueryError;
import orgami.engine.query.QueryMatcher;
import orgami.engine.query.QueryParser;
import orgami.engine.query.TagGroups;

/**
 * The entries that the query {@code ical.include} matches, as the text of a calendar (RFC 5545).
 *
 * <p><b>Which entries.</b> Those of the files given, without the archived and commented ones, which
 * lists leave out too. Done entries stay unless a setting {@code agenda.skip_*_if_done} leaves
 * their kind of date out of the agenda.
 *
 * <p><b>Which dates.</b> The scheduled date, the deadline and each active timestamp of the title,
 * the body and the properties, where {@link orgami.engine.index.InlineTimestamps} finds them.
 * Inactive timestamps, {@code CLOSED} and clock lines give nothing. A date that is not in the
 * calendar overflows when it is planned and is left out when it is not, as in the agenda. A range
 * that ends before the day it starts gives nothing, unless it is planned: its first date then
 * counts.
 *
 * <p>{@code ical.dates} leaves some kinds of dates out. A line of the diary is a kind of its own;
 * an expression in a timestamp is what the timestamp is. The numbers in {@code UID} count what is
 * left out too, so that an event keeps its own whatever the others.
 *
 * <p><b>Titles and categories.</b> {@code ical.scheduled_prefix} and {@code ical.deadline_prefix}
 * come before the title, and {@code ical.categories} says what the categories are, each once and in
 * the order of the preferences, as {@code org-icalendar-categories} does.
 *
 * <p><b>Times</b> are floating: no time zone, as in Org. Hours of 24 and more are in the next day.
 * A date without time is a whole day, even if the title has a time. A time without end lasts {@code
 * agenda.default_event_minutes}, as in the views of the application, but a deadline is an instant
 * and has no end. A range with a time at one end only goes from midnight or to midnight at the
 * other. An end that is not after its start is ignored.
 *
 * <p><b>Repeaters.</b> {@code +N} becomes a rule when each step is on a day that the rule gives as
 * well. That excludes months and years from a day that some of them lack, where Org overflows into
 * the next month and a rule skips. A repeater of hours is on each of its days once, as in the
 * agenda. The other repeaters, {@code ++} and {@code .+} among them since their next date depends
 * on when the entry is done, become one event per date: the first date, then the repeats up to
 * {@code ical.horizon_days} days after today, from today for a planned date, and from as many days
 * before today for another one. A planned date of a done entry does not repeat, and neither does a
 * range outside the planning line. A plain timestamp repeats only if its repeater is the last thing
 * in it.
 *
 * <p><b>Dates of the diary.</b> The expressions that orgami reads, in a timestamp or on a line
 * {@code %%(…)}, are on the days of the agenda, with its text for a line. As in the export of Org
 * they are a rule where one exists; it is written only when it has exactly these days ({@link
 * DiaryRepeat}) and each day has the same text. The others are one event for each day from today up
 * to {@code ical.horizon_days} days after it, as for the repeats. That is no behaviour of Org: it
 * looks for the days of {@code org-anniversary} and {@code org-class} over 14 days, and its export
 * fails if there is one (oracle {@code agenda/diary-forms.org.ical}). The expressions that are not
 * read are counted.
 *
 * <p><b>Holidays</b> of the preferences belong to no file. They are there if {@code
 * ical.include_holidays} asks for them, on each of their days from today up to {@code
 * ical.horizon_days} days after it, whatever {@code ical.include} says.
 *
 * <p><b>{@code UID}</b>: {@code SC-}, {@code DL-} or {@code TS}<i>n</i>{@code -} for the <i>n</i>th
 * active timestamp of the entry, or {@code DS}<i>n</i>{@code -} for its <i>n</i>th line of the
 * diary, with {@code P}<i>n</i> for the further texts that {@code org-class} gives a day; then what
 * {@link EntryIdentities} gives for the entry, then {@code @orgami}. A repeat that is an event of
 * its own has its date before the hyphen.
 *
 * <p><b>Alarms.</b> With {@code ical.alarm_minutes} each event with a time has one alarm so many
 * minutes before its start, which shows its title, as {@code org-icalendar-alarm-time} gives; one
 * of a whole day has none, as in Org. Org writes {@code -P0DT0H15M0S} where this writes the same
 * length as {@code -PT15M}. The property {@code APPT_WARNTIME} of an entry, warning periods and
 * delays are not exported.
 *
 * <p><b>Descriptions.</b> With {@code ical.description} each event has the text of its entry, as
 * {@code org-icalendar-include-body} gives, whole, as Org has it by default: see {@link EntryText}.
 */
public sealed interface CalendarExport {
  /**
   * The start of every calendar that orgami writes, by which it knows its own files. Changing it
   * makes orgami refuse to replace the files it wrote before.
   */
  String MARKER =
      "BEGIN:VCALENDAR\r\n"
          + "PRODID:-//orgami//iCalendar export//EN\r\n"
          + "X-ORGAMI-EXPORT:TRUE\r\n";

  /**
   * A calendar.
   *
   * @param text starts with {@link #MARKER}; holds titles and tags, so it never goes to a log
   * @param events how many events it has
   * @param unevaluated how many diary expressions of the matching entries are not in it, as only
   *     Emacs can read them
   */
  record Calendar(String text, int events, int unevaluated) implements CalendarExport {
    /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Calendar[events=" + events + ", unevaluated=" + unevaluated + "]";
    }
  }

  /** The preferences do not turn the export on. */
  record Disabled() implements CalendarExport {}

  /** {@code ical.include} is not a query. */
  record InvalidQuery(QueryError error) implements CalendarExport {}

  /**
   * Returns the calendar of some files. A pure function of its arguments.
   *
   * @param files those that contribute to the agenda, in the order in which their events are
   *     written
   * @param roots the folders of the workspace, absolute; see {@link EntryIdentities}
   * @param clock read once: its instant stamps the events, its zone tells which day is today
   */
  static CalendarExport of(
      List<FileOutline> files, List<Path> roots, Preferences preferences, Clock clock) {
    if (!preferences.ical().enabled()) {
      return new Disabled();
    }
    return switch (QueryParser.parse(preferences.ical().include(), preferences.properties())) {
      case ParsedQuery.Invalid(QueryError error) -> new InvalidQuery(error);
      case ParsedQuery.Valid(var query) -> {
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, clock.getZone());
        QueryMatcher matcher =
            new QueryMatcher(query, preferences, TagGroups.of(files, preferences), today);
        EntryIdentities identities = new EntryIdentities(files, roots);
        EntryEvents dates = new EntryEvents(preferences, today);
        List<EntryEvents.Event> events = new ArrayList<>();
        for (FileOutline file : files) {
          for (EntryInfo entry : file.entries()) {
            if (!entry.hidden() && matcher.test(entry)) {
              events.addAll(dates.of(entry));
            }
          }
        }
        List<HolidayEvent> holidays =
            preferences.ical().includeHolidays()
                ? preferences.agenda().holidays().stream()
                    .flatMap(holiday ->
                        holiday
                            .between(today, today.plusDays(preferences.ical().horizonDays()))
                            .stream()
                            .map(day -> new HolidayEvent(holiday.name(), day)))
                    .distinct()
                    .sorted(Comparator.comparing(HolidayEvent::day))
                    .toList()
                : List.of();
        yield new Calendar(
            CalendarText.of(events, holidays, identities, preferences.ical(), now),
            events.size() + holidays.size(),
            dates.unevaluated());
      }
    };
  }
}
