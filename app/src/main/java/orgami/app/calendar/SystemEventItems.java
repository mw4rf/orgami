package orgami.app.calendar;

import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.calendar.layout.TimedOccurrence;
import orgami.app.i18n.Messages;
import orgami.app.model.EventWords;
import orgami.app.platform.SystemEvent;
import orgami.app.theme.Tint;
import orgami.engine.preferences.CalendarEntries;

/**
 * Puts the events of the calendar of the system among the entries of a view that is ready. The
 * entries stay as they are and in their order. Without events, the view is the same object.
 */
public final class SystemEventItems {
  /** After every entry that has the same times. */
  private static final int FIRST_RANK = 1 << 30;

  private static final Comparator<SystemEvent> ORDER =
      Comparator.comparing(SystemEvent::start)
          .thenComparing(SystemEvent::end)
          .thenComparing(SystemEvent::title)
          .thenComparing(SystemEvent::calendar);

  private final List<SystemEvent> events;
  private final Messages messages;
  private final CalendarEntries look;

  public SystemEventItems(List<SystemEvent> events, Messages messages) {
    this(events, messages, CalendarEntries.DEFAULTS);
  }

  /**
   * @param look what the preferences have an entry show, which an event does too
   */
  public SystemEventItems(List<SystemEvent> events, Messages messages, CalendarEntries look) {
    this.look = look;
    this.events = events.stream().sorted(ORDER).toList();
    this.messages = messages;
  }

  /** Those with a time go in the hours, unless they last a day or more. */
  public TimeGridModel in(TimeGridModel model) {
    if (events.isEmpty()) {
      return model;
    }
    EventWords words = new EventWords(messages, model.today());
    List<TimedOccurrence<GridItem>> timed = new ArrayList<>();
    for (int i = 0; i < events.size(); i++) {
      SystemEvent event = events.get(i);
      if (isInHours(event)) {
        timed.add(
            TimedOccurrence.between(
                item(i, event, event.firstDay(), words.time(event), words),
                event.start(),
                event.end()));
      }
    }
    return new TimeGridModel(
        model.days().stream()
            .map(day ->
                new GridDay(
                    day.date(),
                    join(
                        day.timed(),
                        timed.stream()
                            .filter(shown -> eventOf(shown.key()).isOn(day.date()))
                            .toList()),
                    join(day.allDay(), on(day.date(), event -> !isInHours(event), false, words)),
                    day.deadlines()))
            .toList(),
        model.rows(),
        model.hours(),
        model.today(),
        model.shaded());
  }

  public MonthGridModel in(MonthGridModel model) {
    if (events.isEmpty()) {
      return model;
    }
    EventWords words = new EventWords(messages, model.today());
    return new MonthGridModel(
        model.month(),
        model.days().stream()
            .map(day ->
                model.isShown(day.date())
                    ? new MonthDay(
                        day.date(),
                        among(day.items(), day.date(), model.look().month().showEndTime(), words))
                    : day)
            .toList(),
        model.rows(),
        model.today(),
        model.look());
  }

  /** A day that has events only is there too. */
  public TimelineModel in(TimelineModel model) {
    if (events.isEmpty()) {
      return model;
    }
    EventWords words = new EventWords(messages, model.today());
    Map<LocalDate, List<GridItem>> days = new TreeMap<>();
    model.days().forEach(day -> days.put(day.date(), day.items()));
    LocalDate first = model.period().first();
    LocalDate last = model.period().last();
    for (SystemEvent event : events) {
      LocalDate from = event.firstDay().isBefore(first) ? first : event.firstDay();
      LocalDate to = event.lastDay().isAfter(last) ? last : event.lastDay();
      for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
        days.putIfAbsent(day, List.of());
      }
    }
    return new TimelineModel(
        model.period(),
        days.entrySet().stream()
            .map(day ->
                new TimelineDay(day.getKey(), among(day.getValue(), day.getKey(), true, words)))
            .toList(),
        model.rows(),
        model.today(),
        model.gestures());
  }

  private static SystemEvent eventOf(GridItem item) {
    return item.event().orElseThrow();
  }

  private static boolean isInHours(SystemEvent event) {
    return !event.allDay()
        && Duration.between(event.start(), event.end()).compareTo(Duration.ofDays(1)) < 0;
  }

  private static <T> List<T> join(List<T> entries, List<T> events) {
    return Stream.concat(entries.stream(), events.stream()).toList();
  }

  /** By time, the entry first if there are two; then what has none. */
  private List<GridItem> among(
      List<GridItem> entries, LocalDate day, boolean withEnd, EventWords words) {
    List<GridItem> items = new ArrayList<>(entries);
    items.addAll(on(day, _ -> true, withEnd, words));
    // The order of the entries is by time first, so that a stable sort keeps it.
    items.sort(Comparator.comparingInt(item -> minute(item, day)));
    return items;
  }

  private static int minute(GridItem item, LocalDate day) {
    if (item.event().isEmpty()) {
      return CalendarItems.timeOfDay(item.reason())
          .map(time -> time.start().toMinutes())
          .orElse(Integer.MAX_VALUE);
    }
    SystemEvent event = eventOf(item);
    return !isInHours(event)
        ? Integer.MAX_VALUE
        : event.firstDay().equals(day)
            ? event.start().getHour() * 60 + event.start().getMinute()
            : 0;
  }

  private List<GridItem> on(
      LocalDate day, Predicate<SystemEvent> wanted, boolean withEnd, EventWords words) {
    List<GridItem> items = new ArrayList<>();
    for (int i = 0; i < events.size(); i++) {
      SystemEvent event = events.get(i);
      if (wanted.test(event) && event.isOn(day)) {
        items.add(item(i, event, day, shownTime(event, day, withEnd, words), words));
      }
    }
    return items;
  }

  /** The time on the day where it begins, then which of its days it is, as for an entry. */
  private String shownTime(SystemEvent event, LocalDate day, boolean withEnd, EventWords words) {
    boolean begins = !event.allDay() && event.firstDay().equals(day);
    int number = (int) ChronoUnit.DAYS.between(event.firstDay(), day) + 1;
    int days = (int) ChronoUnit.DAYS.between(event.firstDay(), event.lastDay()) + 1;
    return Stream.of(
            Optional.of(event)
                .filter(_ -> begins)
                .map(timed -> withEnd && days == 1 ? words.time(timed) : words.start(timed)),
            Optional.of(days)
                .filter(count -> count > 1)
                .map(count -> messages.text("calendar.part", number, count)))
        .flatMap(Optional::stream)
        .collect(Collectors.joining(" "));
  }

  private GridItem item(
      int index, SystemEvent event, LocalDate day, String time, EventWords words) {
    return new GridItem(
        FIRST_RANK + index,
        event,
        day,
        words.title(event),
        Tint.of(event.color(), Tint.NEUTRAL),
        time,
        words.description(event),
        look);
  }

  /** Says how much there is on a day: what is of other calendars is not counted as an entry. */
  static String count(Stream<GridItem> items, Messages messages) {
    List<GridItem> all = items.toList();
    int events = (int) all.stream().filter(item -> item.event().isPresent()).count();
    int reminders = (int) all.stream().filter(item -> item.reminder().isPresent()).count();
    return EventWords.count(all.size() - events - reminders, events, reminders, messages);
  }
}
