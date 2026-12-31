package orgami.engine.ical;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import orgami.engine.agenda.ComputedDate;
import orgami.engine.agenda.TimeOfDay;
import orgami.engine.agenda.UnevaluatedDate.Place;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.InlineTimestamps;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.IcalPreferences.DateKind;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.diary.DateOrder;
import orgami.orgcore.diary.DiaryExpression;
import orgami.orgcore.diary.DiaryRule;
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
   * @param summary instead of the title of the entry
   */
  record Event(
      EntryInfo entry,
      String date,
      Optional<LocalDate> repeat,
      boolean wholeDay,
      LocalDateTime start,
      Optional<LocalDateTime> end,
      Optional<String> rule,
      Optional<String> summary) {
    /** Returns the kind of date that the name tells. */
    DateKind kind() {
      return switch (date.substring(0, 2)) {
        case "SC" -> DateKind.SCHEDULED;
        case "DL" -> DateKind.DEADLINE;
        case "TS" -> DateKind.TIMESTAMP;
        case "DS" -> DateKind.DIARY;
        default -> throw new IllegalStateException("another name of a date");
      };
    }
  }

  /**
   * How long something lasts, whatever its day.
   *
   * @param start in minutes from the start of the day
   * @param length in minutes; nothing if it is not known
   */
  private record Shape(boolean wholeDay, long start, Optional<Long> length) {}

  private static final int DAY = 24 * 60;
  private static final int LAST_YEAR = 9999;

  /** A time at the start of the text of a diary line, which the event has already. */
  private static final Pattern LEADING_TIME =
      Pattern.compile(
          "\\s*TIME(?:--?TIME)?(?:\\s+|$)"
              .replace("TIME", "(?:[0-2]?[0-9]:[0-5][0-9](?:[ap]m)?|[0-2]?[0-9][ap]m)"),
          Pattern.CASE_INSENSITIVE);

  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofPattern("uuuuMMdd", Locale.ROOT);
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss", Locale.ROOT);

  /** The agenda overlooks the repeater of a plain timestamp when something follows it. */
  private static final Pattern FINAL_REPEATER = Pattern.compile("\\+[0-9]+[hdwmy]>$");

  private final AgendaPreferences preferences;
  private final Set<DateKind> kinds;
  private final int horizonDays;
  private final long today;
  private int unevaluated;

  /**
   * @param preferences those of the agenda and of the export count
   */
  EntryEvents(Preferences preferences, LocalDate today) {
    this.preferences = preferences.agenda();
    this.kinds = Set.copyOf(preferences.ical().dates());
    this.horizonDays = preferences.ical().horizonDays();
    this.today = today.toEpochDay();
  }

  /** Returns how many diary expressions were met of which only Emacs knows the days. */
  int unevaluated() {
    return unevaluated;
  }

  /**
   * Returns the events of an entry, without its children: scheduled, deadline, the other
   * timestamps, then the lines of the diary.
   */
  List<Event> of(EntryInfo entry) {
    List<Event> events = new ArrayList<>();
    List<ComputedDate> computed = ComputedDate.of(entry);
    boolean done = entry.state().filter(EntryInfo.State.DONE::equals).isPresent();
    if (kinds.contains(DateKind.SCHEDULED) && (!done || !preferences.skipScheduledIfDone())) {
      addPlanned(entry, PlanningKeyword.SCHEDULED, "SC", done, computed, events);
    }
    if (kinds.contains(DateKind.DEADLINE) && (!done || !preferences.skipDeadlineIfDone())) {
      addPlanned(entry, PlanningKeyword.DEADLINE, "DL", done, computed, events);
    }
    if (kinds.contains(DateKind.TIMESTAMP) && (!done || !preferences.skipTimestampIfDone())) {
      int number = 0;
      for (InlineTimestamp stamp : InlineTimestamps.of(entry)) {
        if (stamp.value().active()) {
          String name = "TS" + ++number;
          if (stamp.value() instanceof DiarySexp) {
            addComputed(
                entry,
                computed.stream().filter(date -> date.span().equals(stamp.span())).findFirst(),
                name,
                events);
          } else {
            addPlain(entry, stamp, name, events);
          }
        }
      }
    }
    if (!kinds.contains(DateKind.DIARY)) {
      return events;
    }
    int line = 0;
    for (ComputedDate date : computed) {
      if (date.place() == Place.LINE) {
        addComputed(entry, Optional.of(date), "DS" + ++line, events);
      }
    }
    return events;
  }

  private void addPlanned(
      EntryInfo entry,
      PlanningKeyword keyword,
      String name,
      boolean done,
      List<ComputedDate> computed,
      List<Event> events) {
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
        Place place = keyword == PlanningKeyword.DEADLINE ? Place.DEADLINE : Place.SCHEDULED;
        addComputed(
            entry,
            computed.stream().filter(date -> date.place() == place).findFirst(),
            name,
            events);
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
                today - horizonDays);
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

  // --- Dates of the diary ----------------------------------------------------

  /**
   * Adds the events of a date that an expression gives: one with a rule if the days are exactly
   * those of a rule and the text is the same on each, else one for each day of a period from today.
   *
   * @param found nothing if the agenda does not find the date
   */
  private void addComputed(
      EntryInfo entry, Optional<ComputedDate> found, String name, List<Event> events) {
    DateOrder order = preferences.diaryDateStyle().order();
    Optional<DiaryRule> rule = found.flatMap(date -> date.rule(order));
    if (rule.isEmpty()) {
      unevaluated++;
      return;
    }
    ComputedDate date = found.get();
    DiaryExpression expression = date.expression().orElseThrow();
    Optional<List<String>> texts = rule.get().texts();
    if (texts.isPresent()) {
      boolean nextDay =
          texts.get().stream().anyMatch(text -> shape(entry, date, text).start() >= DAY);
      Optional<DiaryRepeat> repeat =
          DiaryRepeat.of(expression, order, rule.get(), LocalDate.ofEpochDay(today), nextDay);
      if (repeat.isPresent()) {
        addTexts(entry, date, name, Optional.empty(), repeat.get(), texts.get(), events);
        return;
      }
    }
    LocalDate last = LocalDate.ofEpochDay(today + horizonDays);
    Optional<LocalDate> day = rule.get().next(LocalDate.ofEpochDay(today));
    while (day.isPresent() && !day.get().isAfter(last)) {
      DiaryRepeat once = new DiaryRepeat(day.get(), Optional.empty(), Optional.empty());
      addTexts(entry, date, name, day, once, rule.get().on(day.get()), events);
      day = rule.get().next(day.get().plusDays(1));
    }
  }

  /** Adds an event for each line that the agenda has for a day. */
  private void addTexts(
      EntryInfo entry,
      ComputedDate date,
      String name,
      Optional<LocalDate> repeat,
      DiaryRepeat days,
      List<String> texts,
      List<Event> events) {
    for (int i = 0; i < texts.size(); i++) {
      String text = texts.get(i);
      Shape shape = shape(entry, date, text);
      LocalDateTime start = days.first().atStartOfDay().plusMinutes(shape.start());
      Optional<LocalDateTime> end = shape.length().map(start::plusMinutes);
      if (end.orElse(start).getYear() > LAST_YEAR) {
        continue;
      }
      Optional<String> until =
          days.last()
              .map(last -> last.atStartOfDay().plusMinutes(shape.start()))
              .map(last -> ";UNTIL=" + (shape.wholeDay() ? DATE : DATE_TIME).format(last));
      Optional<String> summary =
          Optional.of(PlainTitle.of(LEADING_TIME.matcher(text).replaceFirst("")))
              .filter(shown -> !shown.isEmpty());
      events.add(
          new Event(
              entry,
              name + (i == 0 ? "" : "P" + (i + 1)),
              repeat,
              shape.wholeDay(),
              start,
              end,
              days.rule().map(rule -> rule + until.orElse("")),
              summary));
    }
  }

  private Shape shape(EntryInfo entry, ComputedDate date, String text) {
    Optional<TimeOfDay> time = date.time(entry.file().document().source(), text);
    if (time.isEmpty()) {
      return new Shape(true, 0, Optional.of((long) DAY));
    }
    Shape shape =
        new Shape(
            false,
            time.get().start().toMinutes(),
            time.get().minutes().map(Integer::longValue).filter(length -> length > 0));
    return date.place() == Place.DEADLINE ? shape : withLength(shape);
  }

  private long horizon() {
    return today + horizonDays;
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
        events.add(
            new Event(entry, name, repeat, shape.wholeDay(), start, end, rule, Optional.empty()));
      }
    }
  }
}
