package orgami.app.calendar;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.calendar.layout.TimedOccurrence;
import orgami.app.controls.ReminderMark;
import orgami.app.i18n.Messages;
import orgami.app.model.DayReminders;
import orgami.app.model.EventSource;
import orgami.app.model.ReminderWords;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.engine.preferences.CalendarEntries;

/**
 * Puts the reminders of the system among the entries and the events of a view that is ready, as
 * {@link SystemEventItems} does with the events, which come first. What is there stays as it is and
 * in its order. Without reminders, the view is the same object.
 *
 * <p>What a day shows is the answer of {@link DayReminders}: one that is late is on the day it was
 * due and on today.
 */
public final class SystemReminderItems {
  /** After every event, which are after every entry, that has the same times. */
  private static final int FIRST_RANK = (1 << 30) + (1 << 29);

  /** Those of the days wanted, and of the days before today that may be late. */
  private final TreeMap<LocalDate, List<SystemReminder>> byDay;

  private final LocalDate today;
  private final DayReminders.Rule rule;
  private final Messages messages;
  private final ReminderWords words;
  private final CalendarEntries look;

  /**
   * Asks for the reminders of some days at once. The rest may be done on another thread.
   *
   * @param last included
   * @param look what the preferences have an entry show, which a reminder does too
   */
  public SystemReminderItems(
      EventSource source,
      LocalDate first,
      LocalDate last,
      LocalDate today,
      DayReminders.Rule rule,
      Messages messages,
      CalendarEntries look) {
    boolean hasToday = !today.isBefore(first) && !today.isAfter(last);
    LocalDate earliest = today.minusDays(rule.lateDays());
    this.byDay =
        source.reminders(hasToday && earliest.isBefore(first) ? earliest : first, last).stream()
            .filter(reminder -> reminder.due().isPresent())
            .collect(
                Collectors.groupingBy(
                    reminder -> reminder.due().orElseThrow(), TreeMap::new, Collectors.toList()));
    this.today = today;
    this.rule = rule;
    this.messages = messages;
    this.words = new ReminderWords(messages, today);
    this.look = look;
  }

  /** What was asked for, so that the rule is that of every page. */
  private final class Known implements EventSource {
    @Override
    public List<SystemEvent> between(LocalDate first, LocalDate last) {
      return List.of();
    }

    @Override
    public List<SystemReminder> reminders(LocalDate first, LocalDate last) {
      return last.isBefore(first)
          ? List.of()
          : byDay.subMap(first, true, last, true).values().stream().flatMap(List::stream).toList();
    }
  }

  /**
   * One with a time is at that time in the hours, and takes none; the others are after the whole
   * days, those that are late last, at whatever time they were due.
   */
  public TimeGridModel in(TimeGridModel model) {
    if (byDay.isEmpty()) {
      return model;
    }
    Ranks ranks = new Ranks();
    return new TimeGridModel(
        model.days().stream()
            .map(day -> {
              List<TimedOccurrence<GridItem>> timed = new ArrayList<>(day.timed());
              List<GridItem> allDay = new ArrayList<>(day.allDay());
              for (GridItem item : on(day.date(), ranks)) {
                SystemReminder reminder = item.reminder().orElseThrow();
                Optional<LocalDateTime> at =
                    reminder.time().filter(_ -> !item.isLate()).map(day.date()::atTime);
                if (at.isPresent()) {
                  timed.add(TimedOccurrence.between(item, at.get(), at.get()));
                } else {
                  allDay.add(item);
                }
              }
              return new GridDay(day.date(), timed, allDay, day.deadlines());
            })
            .toList(),
        model.rows(),
        model.hours(),
        model.today(),
        model.shaded());
  }

  /** They are the last lines of their day. */
  public MonthGridModel in(MonthGridModel model) {
    if (byDay.isEmpty()) {
      return model;
    }
    Ranks ranks = new Ranks();
    return new MonthGridModel(
        model.month(),
        model.days().stream()
            .map(day ->
                model.isShown(day.date())
                    ? new MonthDay(
                        day.date(),
                        Stream.concat(day.items().stream(), on(day.date(), ranks).stream())
                            .toList())
                    : day)
            .toList(),
        model.rows(),
        model.today(),
        model.look());
  }

  /**
   * They are together after the last event of their day, and before every entry on a day without an
   * event. A day that has reminders only is there too.
   */
  public TimelineModel in(TimelineModel model) {
    if (byDay.isEmpty()) {
      return model;
    }
    Ranks ranks = new Ranks();
    LocalDate first = model.period().first();
    LocalDate last = model.period().last();
    Map<LocalDate, List<GridItem>> days = new TreeMap<>();
    model.days().forEach(day -> days.put(day.date(), day.items()));
    byDay.subMap(first, true, last, true).keySet().forEach(day -> days.putIfAbsent(day, List.of()));
    if (!today.isBefore(first) && !today.isAfter(last)) {
      days.putIfAbsent(today, List.of());
    }
    List<TimelineDay> all = new ArrayList<>();
    days.forEach((date, items) -> {
      List<GridItem> reminders = on(date, ranks);
      boolean wasThere = model.indexOf(date) >= 0;
      if (wasThere || !reminders.isEmpty()) {
        List<GridItem> joined = new ArrayList<>(items);
        joined.addAll(afterEvents(items), reminders);
        all.add(new TimelineDay(date, joined));
      }
    });
    return new TimelineModel(model.period(), all, model.rows(), model.today(), model.gestures());
  }

  private static int afterEvents(List<GridItem> items) {
    int at = items.size();
    while (at > 0 && items.get(at - 1).event().isEmpty()) {
      at--;
    }
    return at;
  }

  private static final class Ranks {
    private int next = FIRST_RANK;
  }

  private List<GridItem> on(LocalDate day, Ranks ranks) {
    return DayReminders.of(new Known(), day, today, rule).stream()
        .map(reminder -> item(ranks.next++, reminder, day))
        .toList();
  }

  private GridItem item(int rank, SystemReminder reminder, LocalDate day) {
    boolean late = !reminder.isOn(day);
    return new GridItem(
        rank,
        new GridItem.Reminder(
            reminder,
            late,
            words.calendarsShort(reminder),
            reminder.also().isEmpty() ? "" : words.calendars(reminder)),
        day,
        words.title(reminder),
        ReminderMark.tint(reminder),
        late ? words.lateness(reminder) : words.time(reminder),
        words.description(reminder),
        look);
  }
}
