package orgami.app.model;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.BlockTitle;
import orgami.app.model.ListItem.EventRow;
import orgami.app.model.ListItem.GroupTitle;
import orgami.app.model.ListItem.ReminderRow;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.theme.Tint;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;
import orgami.engine.query.Days;
import orgami.engine.view.ViewEvaluator;

/**
 * Puts the events and the reminders of the system in the blocks of a list that are the agenda of
 * some days. Grouped by day, a block has them under the title of each day that they touch, and a
 * day with them only gets a title; else they are at the top, once each. The reminders come after
 * the events and before the entries. There they are lines to be read: the entries stay the only
 * rows. Immutable.
 */
public final class EventRows {
  /** Before the title of the first block. */
  private static final int NONE = -1;

  /** What takes whole days first, as above the hours of the calendar. */
  private static final Comparator<SystemEvent> ORDER =
      Comparator.comparing((SystemEvent event) -> !event.allDay())
          .thenComparing(SystemEvent::start)
          .thenComparing(SystemEvent::end)
          .thenComparing(SystemEvent::title);

  private final ViewPreferences view;
  private final AgendaPreferences agenda;
  private final LocalDate day;
  private final Messages messages;
  private final EventWords events;
  private final ReminderRows reminderRows;
  private final DateWords dates;

  /**
   * @param agenda says with which day a week begins
   * @param day the one from which the blocks count their days
   * @param today the day to which dates are relative
   */
  public EventRows(
      ViewPreferences view,
      AgendaPreferences agenda,
      LocalDate day,
      Messages messages,
      LocalDate today) {
    this.view = view;
    this.agenda = agenda;
    this.day = day;
    this.messages = messages;
    this.events = new EventWords(messages, today);
    this.reminderRows = new ReminderRows(messages, today);
    this.dates = new DateWords(messages, today);
  }

  /** Whether a view has the agenda of some days. */
  public static boolean concerns(ViewPreferences view) {
    return view.blocks().stream().anyMatch(block -> block.agenda().isPresent());
  }

  /** Returns days that have those of every block; nothing if no block is about days. */
  public Optional<Days> days() {
    return view.blocks().stream()
        .flatMap(block -> days(block).stream())
        .reduce((one, other) ->
            new Days(
                one.first().isBefore(other.first()) ? one.first() : other.first(),
                one.last().isAfter(other.last()) ? one.last() : other.last()));
  }

  private Optional<Days> days(ViewPreferences.Block block) {
    return block.agenda().map(span -> ViewEvaluator.days(span, day, agenda.weekStart()));
  }

  /** Returns the list with the events in it; the same one if there are none. */
  public AgendaList in(AgendaList list, List<SystemEvent> known) {
    return in(list, known, DayReminders.Known.NONE);
  }

  /**
   * Returns the list with the events and the reminders in it; the same one if there are none.
   *
   * @param list the lines of the view
   * @param reminders those of {@link #days}
   */
  public AgendaList in(AgendaList list, List<SystemEvent> known, DayReminders.Known reminders) {
    if (known.isEmpty() && reminders.isEmpty()) {
      return list;
    }
    List<SystemEvent> sorted = known.stream().sorted(ORDER).toList();
    List<ListItem> items = new ArrayList<>();
    // The only block may have no title, and no line either.
    int block = list.size() > 0 && list.items().getFirst() instanceof BlockTitle ? NONE : 0;
    List<ListItem> lines = new ArrayList<>();
    for (ListItem item : list.items()) {
      if (item instanceof BlockTitle title) {
        items.addAll(in(block, lines, sorted, reminders));
        lines.clear();
        items.add(title);
        block = title.block();
      } else {
        lines.add(item);
      }
    }
    items.addAll(in(block, lines, sorted, reminders));
    return new AgendaList(items);
  }

  /** Returns the lines of a block, without its title. */
  private List<ListItem> in(
      int number, List<ListItem> lines, List<SystemEvent> sorted, DayReminders.Known reminders) {
    if (number == NONE || days(view.blocks().get(number)).isEmpty()) {
      return List.copyOf(lines);
    }
    ViewPreferences.Block block = view.blocks().get(number);
    Days days = days(block).orElseThrow();
    List<SystemEvent> shown =
        sorted.stream()
            .filter(event -> days.overlaps(new Days(event.firstDay(), event.lastDay())))
            .toList();
    if (block.groupBy() == NamedGroup.DAY) {
      return underTheirDays(number, days, lines, shown, reminders);
    }
    boolean oneDay = days.first().equals(days.last());
    return Stream.of(
            shown.stream()
                .map(event -> row(event, oneDay ? time(event, days.first()) : date(event))),
            reminders.due(days.first(), days.last()).stream()
                .map(reminder ->
                    oneDay
                        ? reminderRows.on(reminder, days.first())
                        : reminderRows.dated(reminder)),
            reminders.late(days.first(), days.last()).stream().map(reminderRows::late),
            lines.stream())
        .<ListItem>flatMap(rows -> rows)
        .toList();
  }

  private List<ListItem> underTheirDays(
      int number,
      Days days,
      List<ListItem> lines,
      List<SystemEvent> shown,
      DayReminders.Known reminders) {
    List<ListItem> before = new ArrayList<>();
    Map<LocalDate, List<ListItem>> groups = new TreeMap<>();
    // What has no day, and the total.
    List<ListItem> after = new ArrayList<>();
    List<ListItem> part = before;
    for (ListItem line : lines) {
      if (line instanceof GroupTitle title) {
        part = title.day().map(date -> group(groups, date)).orElse(after);
      } else if (line instanceof ListItem.TotalRow) {
        part = after;
      }
      part.add(line);
    }
    Map<LocalDate, List<ListItem>> rows = new TreeMap<>();
    for (SystemEvent event : shown) {
      LocalDate first = event.firstDay().isBefore(days.first()) ? days.first() : event.firstDay();
      LocalDate last = event.lastDay().isAfter(days.last()) ? days.last() : event.lastDay();
      first
          .datesUntil(last.plusDays(1))
          .forEach(date -> group(rows, date).add(row(event, time(event, date))));
    }
    if (!reminders.isEmpty()) {
      days.first()
          .datesUntil(days.last().plusDays(1))
          .forEach(date -> {
            List<SystemReminder> ofDay = reminders.on(date);
            if (!ofDay.isEmpty()) {
              List<ListItem> group = group(rows, date);
              ofDay.forEach(reminder -> group.add(reminderRows.on(reminder, date)));
            }
          });
    }
    rows.forEach((date, added) -> {
      List<ListItem> group = group(groups, date);
      GroupTitle title =
          group.isEmpty()
              ? new GroupTitle(
                  number,
                  dates.title(date),
                  0,
                  "",
                  Optional.empty(),
                  OptionalInt.empty(),
                  Optional.of(date))
              : (GroupTitle) group.removeFirst();
      group.addAll(0, added);
      group.addFirst(title.counting(count(title.rows(), added)));
    });
    return Stream.of(List.of(before), groups.values(), List.of(after))
        .flatMap(parts -> parts.stream().flatMap(List::stream))
        .toList();
  }

  private String count(int entries, List<ListItem> added) {
    int reminders = (int) added.stream().filter(ReminderRow.class::isInstance).count();
    return EventWords.count(entries, added.size() - reminders, reminders, messages);
  }

  private static List<ListItem> group(Map<LocalDate, List<ListItem>> groups, LocalDate date) {
    return groups.computeIfAbsent(date, _ -> new ArrayList<>());
  }

  /** Returns what an event has of a day. */
  private String time(SystemEvent event, LocalDate date) {
    if (event.allDay()) {
      return messages.text("calendar.all-day");
    }
    if (event.firstDay().equals(event.lastDay())) {
      return events.time(event);
    }
    return event.firstDay().equals(date)
        ? events.start(event)
        : messages.text("calendar.event.goes-on");
  }

  /** Returns the date of an event where no title says it, with the time if it has one day. */
  private String date(SystemEvent event) {
    String first = dates.date(event.firstDay());
    if (!event.firstDay().equals(event.lastDay())) {
      return messages.text("calendar.window.days", first, dates.date(event.lastDay()));
    }
    return event.allDay() ? first : messages.text("date.with-time", first, events.time(event));
  }

  private EventRow row(SystemEvent event, String time) {
    return new EventRow(
        event,
        time,
        events.title(event),
        events.calendarsShort(event),
        event.also().isEmpty() ? "" : events.calendars(event),
        Tint.of(event.color(), Tint.NEUTRAL),
        events.description(event));
  }
}
