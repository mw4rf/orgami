package orgami.engine.ical;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.InlineTimestamps;
import orgami.engine.preferences.AgendaPreferences;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.DiarySexp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.timestamp.Repeater;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.TimestampNode;

/** Turns the dates of entries into events, by the rules of {@link CalendarExport}. */
final class EntryEvents {
  /**
   * An event.
   *
   * @param date which date of the entry it comes from: {@code SC}, {@code DL}, {@code TS1}…
   * @param repeat the day of the repeat that this event alone stands for
   * @param start at midnight if {@code wholeDay}
   * @param end not included; after {@code start}
   */
  record Event(
      EntryInfo entry,
      String date,
      Optional<LocalDate> repeat,
      boolean wholeDay,
      LocalDateTime start,
      Optional<LocalDateTime> end,
      Optional<String> rule) {}

  /**
   * How long something lasts, whatever its day.
   *
   * @param start in minutes from the start of the day
   * @param length in minutes; nothing if it is not known
   */
  private record Shape(boolean wholeDay, long start, Optional<Long> length) {}

  private static final int DAY = 24 * 60;
  private static final int LAST_YEAR = 9999;

  /** The agenda overlooks the repeater of a plain timestamp when something follows it. */
  private static final Pattern FINAL_REPEATER = Pattern.compile("\\+[0-9]+[hdwmy]>$");

  private final AgendaPreferences preferences;
  private final long today;
  private int unevaluated;

  EntryEvents(AgendaPreferences preferences, LocalDate today) {
    this.preferences = preferences;
    this.today = today.toEpochDay();
  }

  /** Returns how many diary expressions were met. */
  int unevaluated() {
    return unevaluated;
  }

  /** Returns the events of an entry, without its children: scheduled, deadline, then the others. */
  List<Event> of(EntryInfo entry) {
    List<Event> events = new ArrayList<>();
    boolean done = entry.state().filter(EntryInfo.State.DONE::equals).isPresent();
    if (!done || !preferences.skipScheduledIfDone()) {
      addPlanned(entry, PlanningKeyword.SCHEDULED, "SC", done, events);
    }
    if (!done || !preferences.skipDeadlineIfDone()) {
      addPlanned(entry, PlanningKeyword.DEADLINE, "DL", done, events);
    }
    if (!done || !preferences.skipTimestampIfDone()) {
      int number = 0;
      for (InlineTimestamp stamp : InlineTimestamps.of(entry)) {
        if (stamp.value().active()) {
          if (stamp.value() instanceof DiarySexp) {
            unevaluated++;
          } else {
            addPlain(entry, stamp, "TS" + ++number, events);
          }
        }
      }
    }
    return events;
  }

  private void addPlanned(
      EntryInfo entry, PlanningKeyword keyword, String name, boolean done, List<Event> events) {
    Optional<OrgTimestamp> value =
        entry
            .entry()
            .planning()
            .flatMap(line -> line.agendaPair(keyword))
            .flatMap(PlanningPair::timestamp)
            .map(TimestampNode::value)
            .filter(OrgTimestamp::active);
    if (value.isEmpty()) {
      return;
    }
    DateStamp first;
    Shape shape;
    Optional<Repeater> repeater;
    switch (value.get()) {
      case DateStamp stamp -> {
        first = stamp;
        shape = shape(stamp);
        repeater = stamp.repeater();
      }
      case DateRange range -> {
        first = range.start();
        shape = isBackwards(range) ? shape(first) : shape(range);
        repeater = first.repeater().or(() -> range.end().repeater());
      }
      case DiarySexp _ -> {
        unevaluated++;
        return;
      }
    }
    // A deadline is a point in time.
    Shape known = keyword == PlanningKeyword.DEADLINE ? shape : withLength(shape);
    new Dates(entry, name, known, horizon(), events)
        .add(first, true, done ? Optional.empty() : repeater, today);
  }

  private void addPlain(EntryInfo entry, InlineTimestamp stamp, String name, List<Event> events) {
    switch (stamp.value()) {
      case DateStamp date -> {
        String text = entry.file().document().source().text(stamp.span());
        new Dates(entry, name, withLength(shape(date)), horizon(), events)
            .add(
                date,
                date.date().toLocalDate().isPresent(),
                date.repeater().filter(_ -> FINAL_REPEATER.matcher(text).find()),
                today - CalendarExport.HORIZON_DAYS);
      }
      case DateRange range -> {
        if (!isBackwards(range)) {
          new Dates(entry, name, withLength(shape(range)), horizon(), events)
              .add(range.start(), true, Optional.empty(), today);
        }
      }
      case DiarySexp _ -> throw new IllegalArgumentException("not a date");
    }
  }

  private long horizon() {
    return today + CalendarExport.HORIZON_DAYS;
  }

  private static boolean isBackwards(DateRange range) {
    return Recurrence.day(range.end().date()) < Recurrence.day(range.start().date());
  }

  private static Shape shape(DateStamp stamp) {
    if (stamp.start().isEmpty()) {
      return new Shape(true, 0, Optional.of((long) DAY));
    }
    long start = stamp.start().get().toMinutes();
    return new Shape(
        false, start, stamp.end().map(end -> end.toMinutes() - start).filter(length -> length > 0));
  }

  private static Shape shape(DateRange range) {
    long days = Recurrence.day(range.end().date()) - Recurrence.day(range.start().date());
    Optional<ClockTime> start = range.start().start();
    Optional<ClockTime> end = range.end().end().or(() -> range.end().start());
    if (start.isEmpty() && end.isEmpty()) {
      return new Shape(true, 0, Optional.of((days + 1) * DAY));
    }
    long from = start.map(ClockTime::toMinutes).orElse(0);
    long to = days * DAY + end.map(ClockTime::toMinutes).orElse(DAY);
    return new Shape(false, from, Optional.of(to - from).filter(length -> length > 0));
  }

  private Shape withLength(Shape shape) {
    return new Shape(
        shape.wholeDay(),
        shape.start(),
        shape.length().or(() -> Optional.of((long) preferences.defaultEventMinutes())));
  }

  /**
   * Adds the events of one date of an entry.
   *
   * @param last the last day whose repeats are written out if there is no rule
   */
  private record Dates(EntryInfo entry, String name, Shape shape, long last, List<Event> events) {
    /**
     * @param itself whether the first date is an event, and not only its repeats
     * @param from the first day whose repeats are written out if there is no rule
     */
    private void add(DateStamp first, boolean itself, Optional<Repeater> repeater, long from) {
      Optional<Recurrence> recurrence =
          repeater.map(value ->
              new Recurrence(
                  first.date(), first.start().map(time -> time.toMinutes() / 60).orElse(0), value));
      Optional<String> rule = recurrence.flatMap(Recurrence::rule);
      if (itself) {
        add(Recurrence.day(first.date()), Optional.empty(), rule);
      }
      if (recurrence.isPresent() && rule.isEmpty()) {
        for (long day : recurrence.get().repeats(from, last)) {
          add(day, Optional.of(LocalDate.ofEpochDay(day)), Optional.empty());
        }
      }
    }

    private void add(long day, Optional<LocalDate> repeat, Optional<String> rule) {
      LocalDateTime start = LocalDate.ofEpochDay(day).atStartOfDay().plusMinutes(shape.start());
      Optional<LocalDateTime> end = shape.length().map(start::plusMinutes);
      // A date has four digits.
      if (start.getYear() >= 1 && end.orElse(start).getYear() <= LAST_YEAR) {
        events.add(new Event(entry, name, repeat, shape.wholeDay(), start, end, rule));
      }
    }
  }
}
