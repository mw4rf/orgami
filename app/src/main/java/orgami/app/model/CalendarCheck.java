package orgami.app.model;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.SortedMap;
import java.util.TreeMap;
import orgami.app.platform.FileCalendar.Fault;
import orgami.engine.calendars.Fetch;
import orgami.engine.calendars.SubscriptionState.Counts;
import orgami.store.LogValue;

/**
 * What a check of the other calendars has found so far: for each source, a line for each step, with
 * a mark and numbers. It is made to be shown to others, by somebody whose calendars are nobody
 * else's business: there is no place in it for a title, a name, an address or a path, as no part of
 * it is a text. Immutable.
 *
 * @param groups in the order of the sources; empty before the first check
 * @param ended when the last line was known; empty while it runs
 */
public record CalendarCheck(List<Group> groups, Optional<Instant> ended) {
  /** Before the first one. */
  public static final CalendarCheck NONE = new CalendarCheck(List.of(), Optional.empty());

  /** How many days the events are counted of, today included. */
  public static final int EVENT_DAYS = 30;

  /** For how many days back a reminder was done lately. */
  public static final int DONE_DAYS = 7;

  public CalendarCheck {
    groups = List.copyOf(groups);
    Objects.requireNonNull(ended);
  }

  /** What is looked at. */
  public enum Part {
    SYSTEM_EVENTS,
    SYSTEM_REMINDERS,
    FILES,
    SUBSCRIPTIONS,
    SHOWN
  }

  /** What is looked at in it. */
  public enum Step {
    SWITCH,
    PACKAGED,
    NAMES,
    PERMISSION,
    CALENDARS,
    LISTS,
    EVENTS,
    REMINDERS,
    UNANSWERED,
    FILES,
    FILE,
    OTHER_FILES,
    SUBSCRIPTIONS,
    SUBSCRIPTION,
    COPIES,
    MERGED,
    MERGES,
    SHOWS
  }

  /** What has become of a step. */
  public enum Mark {
    PASSED,
    FAILED,
    NOT_RUN,
    RUNNING
  }

  /** The sentences that there are, which are in the bundles. */
  public enum Said {
    RUNNING,
    NOT_RUN,
    NO_ANSWER,
    ON,
    OFF,
    DRY_RUN,
    PACKAGED,
    NOT_PACKAGED,
    NAMES_KNOWN,
    NAME_MISSING,
    ALLOWED,
    REFUSED,
    NOT_ASKED,
    NOT_AVAILABLE,
    FAILED,
    NOT_RECORDED,
    ENDED,
    LISTED,
    NOT_LISTED,
    EVENTS,
    REMINDERS,
    NOT_READ,
    NONE,
    UNANSWERED,
    FILES,
    FILE,
    OTHER_FILES,
    FAULT,
    OWN_EXPORT,
    SUBSCRIPTIONS,
    SUBSCRIPTION,
    NOT_REACHED,
    NO_CALENDAR,
    NEVER_READ,
    COPIES_READ,
    COPIES_NOT_READ,
    MERGED
  }

  /** The things that are counted. */
  public enum Noun {
    CALENDAR,
    LIST,
    ACCOUNT,
    OCCASION,
    REMINDER,
    FILE,
    SUBSCRIPTION,
    COPY,
    ITEM
  }

  /** What stands in a sentence. None of these can hold a text. */
  public sealed interface Value {
    /** So many of something. */
    record Count(Noun noun, long number) implements Value {}

    /** A number alone. */
    record Number(long number) implements Value {}

    record Moment(Instant at) implements Value {}

    /** How often each name of the system was not known, by its number. */
    record Names(SortedMap<Integer, Long> times) implements Value {
      public Names {
        times = Collections.unmodifiableSortedMap(new TreeMap<>(times));
      }
    }

    /** What was not understood. */
    record Missed(Counts counts) implements Value {}

    /** Why nothing of a file is shown. */
    record FileFault(Fault fault) implements Value {}

    /** Why an address was not reached. */
    record Reason(Fetch.Kind kind, OptionalInt statusClass) implements Value {}

    /** What was thrown: names of classes, as a {@link LogValue} has no message. */
    record Failure(LogValue classes) implements Value {}
  }

  /**
   * One step.
   *
   * @param number which file or subscription, from 1 in the order of the preferences
   */
  public record Line(Step step, OptionalInt number, Mark mark, Said said, List<Value> values) {
    public Line {
      Objects.requireNonNull(number);
      values = List.copyOf(values);
    }

    public static Line of(Step step, Mark mark, Said said, Value... values) {
      return new Line(step, OptionalInt.empty(), mark, said, List.of(values));
    }

    static Line of(Step step, int number, Mark mark, Said said, Value... values) {
      return new Line(step, OptionalInt.of(number), mark, said, List.of(values));
    }

    /** Returns it as codes and counts, for the log. Moments are left out. */
    LogValue logged() {
      List<LogValue> all = new ArrayList<>(List.of(LogValue.code(step)));
      number.ifPresent(which -> all.add(LogValue.number(which)));
      all.add(LogValue.code(mark));
      all.add(LogValue.code(said));
      values.forEach(value -> all.addAll(logged(value)));
      return LogValue.words(all.toArray(LogValue[]::new));
    }

    private static List<LogValue> logged(Value value) {
      return switch (value) {
        case Value.Count(_, long count) -> List.of(LogValue.number(count));
        case Value.Number(long one) -> List.of(LogValue.number(one));
        case Value.Moment _ -> List.of();
        case Value.Names(SortedMap<Integer, Long> times) ->
            times.entrySet().stream()
                .flatMap(one ->
                    List.of(LogValue.number(one.getKey()), LogValue.number(one.getValue()))
                        .stream())
                .toList();
        case Value.Missed(Counts counts) ->
            List.of(
                LogValue.number(counts.unknownZones()),
                LogValue.number(counts.unknownRules()),
                LogValue.number(counts.undatedEvents()),
                LogValue.number(counts.undatedReminders()),
                LogValue.number(counts.repeatedReminders()));
        case Value.FileFault(Fault fault) -> List.of(LogValue.code(fault));
        case Value.Reason(Fetch.Kind kind, OptionalInt status) ->
            status.isPresent()
                ? List.of(LogValue.code(kind), LogValue.number(status.getAsInt()))
                : List.of(LogValue.code(kind));
        case Value.Failure(LogValue classes) -> List.of(classes);
      };
    }
  }

  /** The lines of a source. */
  public record Group(Part part, List<Line> lines) {
    public Group {
      Objects.requireNonNull(part);
      lines = List.copyOf(lines);
    }

    /** Returns its lines as codes and counts, for the log. */
    public LogValue logged() {
      return LogValue.list(lines.stream().map(Line::logged).toList());
    }
  }

  public boolean hasEnded() {
    return ended.isPresent();
  }

  public boolean isRunning() {
    return !groups.isEmpty() && ended.isEmpty();
  }

  /** Returns every line. */
  public List<Line> lines() {
    return groups.stream().map(Group::lines).flatMap(Collection::stream).toList();
  }

  /**
   * The steps of a source of the system, one after the other: what is known is said, the next one
   * runs, and the others are not there yet. Used on one thread.
   */
  public static final class Progress {
    private final List<Step> steps;
    private final List<Line> known = new ArrayList<>();

    public Progress(List<Step> steps) {
      this.steps = List.copyOf(steps);
    }

    /** Says what has become of the next step. */
    public void say(Line line) {
      if (isOver() || steps.get(known.size()) != line.step()) {
        throw new IllegalStateException(line.step().name());
      }
      known.add(line);
    }

    /** What is left is not run. */
    public void stop() {
      for (Step step : left()) {
        known.add(Line.of(step, Mark.NOT_RUN, Said.NOT_RUN));
      }
    }

    private List<Step> left() {
      return List.copyOf(steps.subList(known.size(), steps.size()));
    }

    public boolean isOver() {
      return known.size() == steps.size();
    }

    /**
     * Returns the lines as they are now.
     *
     * @param waited for how long the next step was waited for, if it is not waited for any more
     */
    public List<Line> lines(Optional<Duration> waited) {
      List<Line> lines = new ArrayList<>(known);
      List<Step> left = left();
      if (left.isEmpty()) {
        return lines;
      }
      if (waited.isEmpty()) {
        lines.add(CalendarCheckLines.running(left.getFirst()));
        return lines;
      }
      lines.add(CalendarCheckLines.noAnswer(left.getFirst(), OptionalInt.empty(), waited.get()));
      left.stream()
          .skip(1)
          .map(step -> Line.of(step, Mark.NOT_RUN, Said.NOT_RUN))
          .forEach(lines::add);
      return lines;
    }
  }

  /** Returns how often each name was not known, for {@link Value.Names}. */
  static Value.Names names(Map<Integer, Long> times) {
    return new Value.Names(new TreeMap<>(times));
  }
}
