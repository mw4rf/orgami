package orgami.app.views.preferences;

import static orgami.app.views.preferences.Declaring.ABSENT;
import static orgami.app.views.preferences.Declaring.NONE;
import static orgami.app.views.preferences.Declaring.span;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.model.CalendarLines.Group;
import orgami.app.platform.CalendarInfo;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.CalendarEntries;
import orgami.engine.preferences.CalendarGestures;
import orgami.engine.preferences.CalendarHours;
import orgami.engine.preferences.CalendarList;
import orgami.engine.preferences.CalendarMonth;
import orgami.engine.preferences.CalendarPreferences;
import orgami.engine.preferences.CalendarSubscription;
import orgami.engine.preferences.CalendarWeek;
import orgami.engine.preferences.CalendarYear;
import orgami.engine.preferences.PreferencePath;

/**
 * Calendar: the table {@code [calendar]}, and the keys of {@code [agenda]} on the days, the hours
 * and the colours of the calendar.
 */
final class CalendarPages {
  private static final PreferencePath CATEGORY_COLORS =
      PreferencePath.of("agenda", "category_color");

  /** The page of the other calendars, where their check is. */
  static final Page OTHERS = others();

  private CalendarPages() {}

  static List<Page> pages() {
    return List.of(display(), hours(), periods(), gestures(), OTHERS);
  }

  private static Page display() {
    AgendaPreferences defaults = NONE.agenda();
    CalendarPreferences calendar = NONE.calendar();
    return Page.of(
        Category.CALENDAR,
        "calendar/display",
        Block.of(
            "view",
            Field.choice(
                "calendar.default_view",
                "calendar-view",
                CalendarPreferences.View.values(),
                calendar.defaultView()),
            Field.choice(
                "calendar.reopen_at",
                "reopen-at",
                CalendarPreferences.ReopenAt.values(),
                calendar.reopenAt()),
            Field.whole("calendar.days_count", calendar.daysCount())),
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
                    Stream.of(DayOfWeek.values()).map(CalendarPages::name).toList(),
                    name(defaults.weekStart()))
                .withOrg("org-agenda-start-on-weekday"),
            Field.whole("agenda.day_start_hour", defaults.dayStartHour()),
            Field.whole("agenda.day_end_hour", defaults.dayEndHour()),
            Field.whole("agenda.default_event_minutes", defaults.defaultEventMinutes()),
            Field.choice(
                "calendar.week.style",
                "week-style",
                CalendarWeek.Style.values(),
                calendar.week().style()),
            Field.choice(
                "calendar.week.starts_on",
                "week-first",
                CalendarWeek.StartsOn.values(),
                calendar.week().startsOn())),
        Block.of(
            "colours",
            Part.fields(
                Field.choice(
                    "agenda.color_by",
                    "color-by",
                    AgendaPreferences.ColorBy.values(),
                    defaults.colorBy())),
            new NameList.Kind(
                "category",
                CalendarPages::categories,
                true,
                (_, category) -> CATEGORY_COLORS.key(category),
                List.of(Declaring.color("category.color")))),
        Block.of(
            "entries",
            Field.choice(
                "calendar.entries.done_look",
                "done-look",
                CalendarEntries.DoneLook.values(),
                calendar.entries().doneLook()),
            Field.of(
                "calendar.entries.show",
                new Field.Checks("entry-detail", Field.words(CalendarEntries.Detail.values())),
                calendar.entries().show().stream().map(CalendarEntries.Detail::word).toList())),
        Block.of(
            "beside",
            Field.flag("calendar.note_line", calendar.noteLine()),
            Field.text("calendar.plan_query", calendar.planQuery())));
  }

  /** Those that have a colour; the others are known only once a workspace is open. */
  private static List<String> categories(PreferenceStore store) {
    return store.value(CATEGORY_COLORS).orElse(null) instanceof Map<?, ?> table
        ? table.keySet().stream().map(Object::toString).toList()
        : List.of();
  }

  private static Page hours() {
    CalendarHours defaults = NONE.calendar().hours();
    return Page.of(
        Category.CALENDAR,
        "calendar/hours",
        Block.of(
            "hours",
            Field.choice(
                "calendar.hours.open_at",
                "hours-open",
                CalendarHours.OpenAt.values(),
                defaults.openAt()),
            Field.flag("calendar.hours.shade_outside", defaults.shadeOutside()),
            Field.flag("calendar.hours.only_working_day", defaults.onlyWorkingDay()),
            Field.flag("calendar.hours.show_now", defaults.showNow())),
        Block.of(
            "lanes",
            Field.whole("calendar.hours.lane_lines", defaults.laneLines()),
            Field.choice(
                "calendar.hours.deadlines",
                "deadline-place",
                CalendarHours.Deadlines.values(),
                defaults.deadlines()),
            Field.whole("calendar.hours.max_columns", defaults.maxColumns())));
  }

  private static String name(DayOfWeek day) {
    return day.name().toLowerCase(Locale.ROOT);
  }

  /** The month, the year, the list, and the days that they and the week leave out. */
  private static Page periods() {
    CalendarMonth month = NONE.calendar().month();
    CalendarYear year = NONE.calendar().year();
    CalendarList list = NONE.calendar().list();
    return Page.of(
        Category.CALENDAR,
        "calendar/periods",
        Block.of(
            "month",
            Field.flag("calendar.month.week_numbers", month.weekNumbers()),
            Field.choice(
                "calendar.month.weeks", "month-weeks", CalendarMonth.Weeks.values(), month.weeks()),
            Field.choice(
                "calendar.month.other_months",
                "other-months",
                CalendarMonth.OtherMonths.values(),
                month.otherMonths()),
            Field.flag("calendar.month.show_end_time", month.showEndTime()),
            Field.flag("calendar.month.click_opens_day", month.clickOpensDay())),
        Block.of(
            "year",
            Field.choice(
                    "calendar.year.steps",
                    "year-steps",
                    List.of(whole(year.steps()), whole(List.of(1, 4, 8, 12))),
                    whole(year.steps()))
                .orOther(CalendarPages::joined, CalendarPages::numbers),
            Field.choice(
                "calendar.year.click_opens",
                "year-opens",
                CalendarYear.Opens.values(),
                year.clickOpens())),
        Block.of(
            "list",
            Field.flag("calendar.list.empty_days", list.emptyDays()),
            Field.whole("calendar.list.days", list.days())),
        Block.of(
            "weekends",
            Field.of(
                    "calendar.weekend_days",
                    new Field.Checks(
                        "week-start",
                        Stream.of(DayOfWeek.values()).map(CalendarPages::name).toList()),
                    NONE.calendar().weekendDays().stream().map(CalendarPages::name).toList())
                .withOrg("org-agenda-weekend-days"),
            Field.flag("calendar.shade_weekends", NONE.calendar().shadeWeekends()),
            Field.flag("calendar.week.show_weekends", NONE.calendar().week().showWeekends()),
            Field.flag("calendar.month.show_weekends", month.showWeekends())));
  }

  private static Page gestures() {
    CalendarGestures defaults = NONE.calendar().gestures();
    return Page.of(
        Category.CALENDAR,
        "calendar/gestures",
        Block.of(
            "moving",
            Field.flag("calendar.gestures.drag_entries", defaults.dragEntries()),
            Field.choice(
                "calendar.gestures.drag_step_minutes",
                "minutes",
                whole(CalendarGestures.DRAG_STEPS),
                (long) defaults.dragStepMinutes()),
            Field.choice(
                "calendar.gestures.fine_step_minutes",
                "minutes",
                whole(CalendarGestures.FINE_STEPS),
                (long) defaults.fineStepMinutes()),
            Field.flag("calendar.gestures.drop_adds_end", defaults.dropAddsEnd())),
        Block.of(
            "clicks",
            Field.choice(
                "calendar.gestures.open_with",
                "calendar-open",
                CalendarGestures.OpenWith.values(),
                defaults.openWith()),
            Field.flag("calendar.gestures.double_click_creates", defaults.doubleClickCreates()),
            Field.flag("calendar.gestures.new_entry_with_end", defaults.newEntryWithEnd())));
  }

  /** Returns numbers as the file has them. */
  private static List<Long> whole(List<Integer> numbers) {
    return numbers.stream().map(Integer::longValue).toList();
  }

  private static String joined(Object numbers) {
    return numbers instanceof List<?> list
        ? list.stream().map(Object::toString).collect(Collectors.joining(" "))
        : numbers.toString();
  }

  /** Returns the numbers of a text; if it has something else, the text, which is then refused. */
  private static Object numbers(String text) {
    try {
      return Stream.of(text.split("[\\s,;]+"))
          .filter(word -> !word.isEmpty())
          .map(Long::valueOf)
          .toList();
    } catch (NumberFormatException e) {
      return text;
    }
  }

  private static Page others() {
    var defaults = NONE.calendar();
    return Page.of(
        Category.CALENDAR,
        "calendar/others",
        Block.of(
            "system",
            new SystemSourceSection.Kind(
                Group.SYSTEM,
                "calendar.system",
                Field.flag("calendar.system_events", defaults.systemEvents()),
                List.of(),
                _ -> true)),
        Block.of(
            "reminders",
            new SystemSourceSection.Kind(
                Group.REMINDERS,
                "calendar.reminders",
                Field.flag("calendar.system_reminders", defaults.systemReminders()),
                List.of(
                    Field.flag("calendar.reminders.show_done", defaults.reminders().showDone()),
                    Field.whole("calendar.reminders.late_days", defaults.reminders().lateDays())),
                store -> isAnyOn(store, "system_reminders", "ics", "subscription"))),
        Block.of(
            "subscriptions",
            new SubscriptionsSection.Kind(
                List.of(
                    Field.text("subscription.name", ""),
                    Field.address("subscription.url").asRequired(),
                    Field.choice(
                            "subscription.color",
                            "subscription-color",
                            Stream.concat(Stream.of(ABSENT), CalendarInfo.colors().stream())
                                .toList(),
                            ABSENT)
                        .orOther(Object::toString, String::strip),
                    Field.whole(
                        "subscription.refresh_minutes", CalendarSubscription.REFRESH_MINUTES),
                    Field.flag("subscription.allow_http", false)))),
        Block.of(
            "files",
            Part.fields(Field.lines("calendar.ics", defaults.ics())),
            Part.other(context -> new StateLine(context.calendars().files()))),
        Block.of(
            "shown",
            Part.folding(
                // The public holidays are in the lists too, without any other calendar.
                (store, field) ->
                    !field.key().equals("events_in_lists")
                        && !isAnyOn(
                            store, "system_events", "system_reminders", "ics", "subscription"),
                Field.lines("calendar.system_calendars", defaults.systemCalendars()),
                Field.lines("calendar.hidden_calendars", defaults.hiddenCalendars()),
                Field.flag("calendar.all_day_events", defaults.allDayEvents()),
                Field.flag("calendar.events_in_lists", defaults.eventsInLists()),
                Field.flag("calendar.merge_duplicates", defaults.mergeDuplicates()))),
        Block.of(
            "check",
            Part.other(
                context -> new CalendarCheckSection(context.calendarCheck(), context.messages()))));
  }

  /** Whether the file asks for a source: the key is true, or has something in it. */
  private static boolean isAnyOn(PreferenceStore store, String... keys) {
    return Stream.of(keys)
        .flatMap(key -> store.value(PreferencePath.of("calendar", key)).stream())
        .anyMatch(value -> value instanceof List<?> some ? !some.isEmpty() : value.equals(true));
  }
}
