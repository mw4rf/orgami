package orgami.app.model;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.ToIntFunction;
import java.util.stream.IntStream;
import orgami.app.model.CalendarCheck.Line;
import orgami.app.model.CalendarCheck.Mark;
import orgami.app.model.CalendarCheck.Noun;
import orgami.app.model.CalendarCheck.Said;
import orgami.app.model.CalendarCheck.Step;
import orgami.app.model.CalendarCheck.Value;
import orgami.app.platform.FileCalendar.Finding;
import orgami.app.platform.SystemCalendar.State;
import orgami.engine.calendars.SubscribedCalendar;
import orgami.engine.calendars.SubscriptionState.Counts;
import orgami.engine.calendars.SubscriptionState.NeverRead;
import orgami.engine.calendars.SubscriptionState.NoCalendar;
import orgami.engine.calendars.SubscriptionState.NotReached;
import orgami.engine.calendars.SubscriptionState.Read;
import orgami.store.LogValue;

/** Makes the lines of a {@link CalendarCheck} from what was found. Pure. */
public final class CalendarCheckLines {
  /** A folder of a synchronisation tool has a file for each event: no more have a line each. */
  static final int FILES = 20;

  private static final Counts NOTHING = new Counts(0, 0, 0, 0, 0, 0, 0);

  private CalendarCheckLines() {}

  // --- Of every source ---------------------------------------------------------

  public static Line running(Step step) {
    return Line.of(step, Mark.RUNNING, Said.RUNNING);
  }

  /** There was no answer so far, and it is not waited for any more. */
  static Line noAnswer(Step step, OptionalInt number, Duration waited) {
    return new Line(
        step, number, Mark.FAILED, Said.NO_ANSWER, List.of(new Value.Number(waited.toSeconds())));
  }

  /**
   * @param dryRun whether only a dry run keeps it off
   */
  public static Line source(boolean on, boolean dryRun) {
    return on
        ? Line.of(Step.SWITCH, Mark.PASSED, Said.ON)
        : Line.of(Step.SWITCH, Mark.NOT_RUN, dryRun ? Said.DRY_RUN : Said.OFF);
  }

  // --- The system --------------------------------------------------------------

  public static Line packaged(boolean packaged) {
    return packaged
        ? Line.of(Step.PACKAGED, Mark.PASSED, Said.PACKAGED)
        : Line.of(Step.PACKAGED, Mark.FAILED, Said.NOT_PACKAGED);
  }

  /** The names are looked up before the permission is: who knows the one knows the other. */
  public static Line names(State state, OptionalInt missing) {
    if (missing.isPresent()) {
      return Line.of(
          Step.NAMES, Mark.FAILED, Said.NAME_MISSING, new Value.Number(missing.getAsInt()));
    }
    return switch (state) {
      case ALLOWED, REFUSED, NOT_ASKED -> Line.of(Step.NAMES, Mark.PASSED, Said.NAMES_KNOWN);
      case OFF, NOT_AVAILABLE, FAILED, ENDED_THE_APPLICATION ->
          Line.of(Step.NAMES, Mark.NOT_RUN, Said.NOT_RUN);
    };
  }

  /**
   * @param failure what was thrown, for {@link State#FAILED}; without it, the system was not called
   *     as the record of its trial could not be written
   */
  public static Line permission(State state, Optional<LogValue> failure) {
    return switch (state) {
      case OFF -> Line.of(Step.PERMISSION, Mark.NOT_RUN, Said.NOT_RUN);
      case ALLOWED -> Line.of(Step.PERMISSION, Mark.PASSED, Said.ALLOWED);
      case REFUSED -> Line.of(Step.PERMISSION, Mark.FAILED, Said.REFUSED);
      case NOT_ASKED -> Line.of(Step.PERMISSION, Mark.FAILED, Said.NOT_ASKED);
      case NOT_AVAILABLE -> Line.of(Step.PERMISSION, Mark.FAILED, Said.NOT_AVAILABLE);
      case ENDED_THE_APPLICATION -> Line.of(Step.PERMISSION, Mark.FAILED, Said.ENDED);
      case FAILED ->
          failure.isPresent()
              ? failed(Step.PERMISSION, failure.get())
              : Line.of(Step.PERMISSION, Mark.FAILED, Said.NOT_RECORDED);
    };
  }

  private static Line failed(Step step, LogValue classes) {
    return Line.of(step, Mark.FAILED, Said.FAILED, new Value.Failure(classes));
  }

  /**
   * @param step {@link Step#CALENDARS} or {@link Step#LISTS}
   */
  public static Line listed(Step step, long calendars, long accounts) {
    return Line.of(
        step,
        Mark.PASSED,
        Said.LISTED,
        new Value.Count(step == Step.LISTS ? Noun.LIST : Noun.CALENDAR, calendars),
        new Value.Count(Noun.ACCOUNT, accounts));
  }

  /** The calendars could not be read, which is not the same as none. */
  public static Line notListed(Step step) {
    return Line.of(step, Mark.FAILED, Said.NOT_LISTED);
  }

  public static Line events(long events, Duration took) {
    return Line.of(
        Step.EVENTS,
        Mark.PASSED,
        Said.EVENTS,
        new Value.Count(Noun.OCCASION, events),
        new Value.Number(took.toMillis()));
  }

  /**
   * @param undated how many of the open ones have no date
   */
  public static Line reminders(long open, long done, long undated, Duration took) {
    return Line.of(
        Step.REMINDERS,
        Mark.PASSED,
        Said.REMINDERS,
        new Value.Number(open),
        new Value.Number(done),
        new Value.Number(undated),
        new Value.Number(took.toMillis()));
  }

  public static Line notRead(Step step, LogValue classes, Duration took) {
    return Line.of(
        step,
        Mark.FAILED,
        Said.NOT_READ,
        new Value.Failure(classes),
        new Value.Number(took.toMillis()));
  }

  /** What an object did not know is missing in what is shown of it. */
  public static Line unanswered(Map<Integer, Long> times) {
    return times.isEmpty()
        ? Line.of(Step.UNANSWERED, Mark.PASSED, Said.NONE)
        : Line.of(Step.UNANSWERED, Mark.FAILED, Said.UNANSWERED, CalendarCheck.names(times));
  }

  // --- Files -------------------------------------------------------------------

  /** The files were not looked at, as something was thrown. */
  public static Line filesFailed(LogValue classes) {
    return failed(Step.FILES, classes);
  }

  /**
   * Returns a line for all the files, one for each and, of more than {@value #FILES}, one for the
   * others: those with a fault or with something that was not understood have a line of their own
   * first.
   */
  public static List<Line> files(List<Finding> files) {
    long faults = files.stream().filter(file -> file.fault().isPresent()).count();
    List<Line> lines = new ArrayList<>();
    lines.add(
        Line.of(
            Step.FILES,
            files.isEmpty() || faults > 0 ? Mark.FAILED : Mark.PASSED,
            Said.FILES,
            new Value.Count(Noun.FILE, files.size() - faults),
            new Value.Number(faults)));
    List<Integer> own =
        IntStream.range(0, files.size())
            .boxed()
            .sorted(Comparator.comparing(i -> !isRemarkable(files.get(i))))
            .limit(FILES)
            .sorted()
            .toList();
    own.forEach(i -> lines.add(file(i + 1, files.get(i))));
    if (files.size() > own.size()) {
      List<Finding> others =
          IntStream.range(0, files.size())
              .filter(i -> !own.contains(i))
              .mapToObj(files::get)
              .toList();
      Counts sum = sum(others.stream().flatMap(file -> file.counts().stream()).toList());
      lines.add(
          Line.of(
              Step.OTHER_FILES,
              others.stream().anyMatch(file -> file.fault().isPresent())
                  ? Mark.FAILED
                  : Mark.PASSED,
              Said.OTHER_FILES,
              new Value.Count(Noun.FILE, others.size()),
              new Value.Count(Noun.OCCASION, sum.events()),
              new Value.Count(Noun.REMINDER, sum.reminders()),
              new Value.Missed(sum)));
    }
    return lines;
  }

  private static boolean isRemarkable(Finding file) {
    return file.fault().isPresent() || file.counts().filter(c -> missed(c) > 0).isPresent();
  }

  /** Returns how much was not understood. */
  static int missed(Counts counts) {
    return counts.unknownZones()
        + counts.unknownRules()
        + counts.undatedEvents()
        + counts.undatedReminders()
        + counts.repeatedReminders();
  }

  private static Counts sum(List<Counts> all) {
    return new Counts(
        sum(all, Counts::events),
        sum(all, Counts::reminders),
        sum(all, Counts::unknownZones),
        sum(all, Counts::unknownRules),
        sum(all, Counts::undatedEvents),
        sum(all, Counts::undatedReminders),
        sum(all, Counts::repeatedReminders));
  }

  private static int sum(List<Counts> all, ToIntFunction<Counts> count) {
    return all.stream().mapToInt(count).sum();
  }

  private static Line file(int number, Finding file) {
    if (file.fault().isPresent()) {
      return Line.of(
          Step.FILE, number, Mark.FAILED, Said.FAULT, new Value.FileFault(file.fault().get()));
    }
    if (file.ownExport()) {
      return Line.of(Step.FILE, number, Mark.PASSED, Said.OWN_EXPORT);
    }
    Counts counts = file.counts().orElse(NOTHING);
    return Line.of(
        Step.FILE,
        number,
        Mark.PASSED,
        Said.FILE,
        new Value.Count(Noun.OCCASION, counts.events()),
        new Value.Count(Noun.REMINDER, counts.reminders()),
        new Value.Missed(counts));
  }

  // --- Addresses ---------------------------------------------------------------

  /** The copies of the addresses were not looked at, as something was thrown. */
  public static Line subscriptionsFailed(LogValue classes) {
    return failed(Step.SUBSCRIPTIONS, classes);
  }

  /** None is what is left when no address of the preferences could be taken. */
  public static Line subscriptions(int count) {
    return Line.of(
        Step.SUBSCRIPTIONS,
        count == 0 ? Mark.FAILED : Mark.PASSED,
        Said.SUBSCRIPTIONS,
        new Value.Count(Noun.SUBSCRIPTION, count));
  }

  /** An answer of this one is waited for. */
  public static Line awaited(int number) {
    return Line.of(Step.SUBSCRIPTION, number, Mark.RUNNING, Said.RUNNING);
  }

  public static Line noAnswer(int number, Duration waited) {
    return noAnswer(Step.SUBSCRIPTION, OptionalInt.of(number), waited);
  }

  /**
   * @param number from 1 in the order of the preferences
   */
  public static Line subscription(int number, SubscribedCalendar one) {
    return switch (one.state()) {
      case NeverRead _ -> Line.of(Step.SUBSCRIPTION, number, Mark.FAILED, Said.NEVER_READ);
      case Read _ when one.ownExport() ->
          Line.of(Step.SUBSCRIPTION, number, Mark.PASSED, Said.OWN_EXPORT);
      case Read(Instant at, Counts counts) ->
          Line.of(
              Step.SUBSCRIPTION,
              number,
              Mark.PASSED,
              Said.SUBSCRIPTION,
              new Value.Moment(at),
              new Value.Count(Noun.OCCASION, counts.events()),
              new Value.Count(Noun.REMINDER, counts.reminders()),
              new Value.Missed(counts));
      // The first failure is that of this run only: since the last success, it was not reached.
      case NotReached failed ->
          Line.of(
              Step.SUBSCRIPTION,
              number,
              Mark.FAILED,
              Said.NOT_REACHED,
              new Value.Moment(failed.lastSuccess().orElse(failed.since())),
              new Value.Reason(failed.kind(), failed.statusClass()));
      case NoCalendar _ -> Line.of(Step.SUBSCRIPTION, number, Mark.FAILED, Said.NO_CALENDAR);
    };
  }

  /**
   * @param unreadable how many copies of an earlier run could not be read
   */
  public static Line copies(int unreadable) {
    return unreadable == 0
        ? Line.of(Step.COPIES, Mark.PASSED, Said.COPIES_READ)
        : Line.of(
            Step.COPIES, Mark.FAILED, Said.COPIES_NOT_READ, new Value.Count(Noun.COPY, unreadable));
  }

  // --- What is shown -----------------------------------------------------------

  /**
   * @param any whether a source is on
   * @param merged how many items are shown once for several calendars
   * @param merges whether the preferences want it so
   * @param shows whether the window shows other calendars at all
   */
  public static List<Line> shown(boolean any, int merged, boolean merges, boolean shows) {
    return List.of(
        any && merges && shows
            ? Line.of(Step.MERGED, Mark.PASSED, Said.MERGED, new Value.Count(Noun.ITEM, merged))
            : Line.of(Step.MERGED, Mark.NOT_RUN, Said.NOT_RUN),
        Line.of(Step.MERGES, Mark.PASSED, merges ? Said.ON : Said.OFF),
        Line.of(Step.SHOWS, Mark.PASSED, shows ? Said.ON : Said.OFF));
  }
}
