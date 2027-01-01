package orgami.app.shell;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongSupplier;
import javafx.animation.PauseTransition;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import orgami.app.model.CalendarCheck;
import orgami.app.model.CalendarCheck.Group;
import orgami.app.model.CalendarCheck.Line;
import orgami.app.model.CalendarCheck.Part;
import orgami.app.model.CalendarCheck.Progress;
import orgami.app.model.CalendarCheck.Step;
import orgami.app.model.CalendarCheckLines;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.SystemCalendar;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemReminder;
import orgami.app.platform.SystemReminders;
import orgami.app.shell.RunningSource.Measured;
import orgami.engine.calendars.SubscribedCalendar;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Runs the check of the other calendars ({@link CalendarCheck}). Each source is looked at on its
 * own thread, and none waits for another; what is known of it is published at once. Only counts
 * leave the thread of a source. The system is asked nothing: a permission that it was never asked
 * for stays so.
 *
 * <p>Each source is waited for during a limited time. One that gives no answer until then has a
 * line that says so, and the check ends; the next check waits for the same answer and asks for no
 * second one. Used on the JavaFX Application Thread.
 */
final class CalendarCheckRunner {
  private static final Log LOG = Log.of(CalendarCheckRunner.class);

  /**
   * For how long an answer is waited for.
   *
   * @param source of a source: longer than the system may take for the reminders of the window and
   *     then for those of the check
   * @param addresses of the addresses, after they were asked again
   * @param look how often to look whether the addresses have answered
   */
  record Limits(Duration source, Duration addresses, Duration look) {
    static final Limits DEFAULT =
        new Limits(Duration.ofSeconds(90), Duration.ofSeconds(30), Duration.ofMillis(100));
  }

  /** What was counted of the calendars of a source. */
  private record Listed(boolean failed, long calendars, long accounts) {}

  /** What a source is asked for a check: a second check while it runs is the same one. */
  private static final class Work {
    Progress progress;

    /** What its last step has found in detail, the line of that step first; empty before. */
    List<Line> details = List.of();

    /** Whether the addresses were asked: how long they may take is another matter. */
    boolean fetching;

    boolean over;

    /** Whether it was given up by the check that began it. */
    boolean late;
  }

  private final OtherCalendars others;
  private final Clock clock;
  private final boolean packaged;
  private final LongSupplier nanos;
  private final Limits limits;
  private final ReadOnlyObjectWrapper<CalendarCheck> check =
      new ReadOnlyObjectWrapper<>(this, "check", CalendarCheck.NONE);
  private final Map<Part, Work> works = new EnumMap<>(Part.class);
  private final Set<PauseTransition> pauses = new HashSet<>();

  private boolean running;

  /** Whether not every source was begun yet: nothing is published before. */
  private boolean starting;

  /** Whether the window is gone. */
  private boolean closed;

  /**
   * @param packaged whether this is the packaged application: the system tells no other
   * @param nanos measures how long a reading takes, on any thread
   */
  CalendarCheckRunner(
      OtherCalendars others, Clock clock, boolean packaged, LongSupplier nanos, Limits limits) {
    this.others = others;
    this.clock = clock;
    this.packaged = packaged;
    this.nanos = nanos;
    this.limits = limits;
  }

  /** What is known of the check that runs, or of the last one. */
  ReadOnlyObjectProperty<CalendarCheck> checkProperty() {
    return check.getReadOnlyProperty();
  }

  /** Starts a check, unless one runs. */
  void start() {
    if (running || closed) {
      return;
    }
    running = true;
    starting = true;
    for (Part part : Part.values()) {
      if (part == Part.SHOWN) {
        continue;
      }
      Work before = works.get(part);
      if (before == null || before.over) {
        Work work = new Work();
        works.put(part, work);
        begin(part, work);
      } else {
        before.late = false;
      }
      Work work = works.get(part);
      if (!work.over) {
        later(limits.source(), () -> giveUp(work));
      }
    }
    starting = false;
    publish();
  }

  /** Ends with the window. */
  void close() {
    closed = true;
    pauses.forEach(PauseTransition::stop);
    pauses.clear();
  }

  private void giveUp(Work work) {
    if (!work.over && !work.fetching) {
      work.late = true;
      publish();
    }
  }

  private void begin(Part part, Work work) {
    switch (part) {
      case SYSTEM_EVENTS -> system(work, CalendarSource.Kind.SYSTEM_EVENTS, Step.CALENDARS);
      case SYSTEM_REMINDERS -> system(work, CalendarSource.Kind.SYSTEM_REMINDERS, Step.LISTS);
      case FILES -> files(work);
      case SUBSCRIPTIONS -> subscriptions(work);
      case SHOWN -> throw new IllegalArgumentException(part.name());
    }
  }

  // --- The sources of the system -------------------------------------------------

  private void system(Work work, CalendarSource.Kind kind, Step list) {
    RunningSource<?> source = others.source(kind);
    Step read = list == Step.LISTS ? Step.REMINDERS : Step.EVENTS;
    Progress progress =
        new Progress(
            List.of(
                Step.SWITCH,
                Step.PACKAGED,
                Step.NAMES,
                Step.PERMISSION,
                list,
                read,
                Step.UNANSWERED));
    work.progress = progress;
    progress.say(CalendarCheckLines.source(source.isOn(), source.isWished()));
    if (!source.isOn()) {
      end(work);
      return;
    }
    progress.say(CalendarCheckLines.packaged(packaged));
    source.answer(
        false,
        state -> {
          progress.say(CalendarCheckLines.names(state, source.missingName()));
          if (state != State.ALLOWED) {
            if (source.missingName().isEmpty()) {
              progress.say(CalendarCheckLines.permission(state, source.failure()));
            }
            end(work);
            return;
          }
          progress.say(CalendarCheckLines.permission(state, Optional.empty()));
          LocalDate today = LocalDate.now(clock);
          // Both at once: whatever becomes of the source meanwhile, they are run while it is open.
          source.measure(
              nanos,
              CalendarCheckRunner::list,
              listed -> {
                progress.say(
                    listed
                        .found()
                        .filter(found -> !found.failed)
                        .map(found ->
                            CalendarCheckLines.listed(list, found.calendars, found.accounts))
                        .orElseGet(() -> CalendarCheckLines.notListed(list)));
                publish();
              });
          source.measure(
              nanos,
              one -> read(one, today),
              found -> {
                progress.say(line(read, found));
                // After a failure too: a name that is not known may be why.
                progress.say(CalendarCheckLines.unanswered(source.unansweredNames()));
                end(work);
              });
          publish();
        });
  }

  private void end(Work work) {
    work.progress.stop();
    work.over = true;
    publish();
  }

  private static Listed list(CalendarSource<?> source) {
    if (source.events().isPresent()) {
      SystemCalendar calendar = source.events().get();
      long before = calendar.failedCalendarReadings();
      List<CalendarInfo> all = calendar.calendars();
      return listed(all, calendar.failedCalendarReadings() > before);
    }
    SystemReminders reminders = source.reminders().orElseThrow();
    long before = reminders.failedCalendarReadings();
    List<CalendarInfo> all = reminders.calendars();
    return listed(all, reminders.failedCalendarReadings() > before);
  }

  private static Listed listed(List<CalendarInfo> all, boolean failed) {
    return new Listed(
        failed, all.size(), all.stream().flatMap(one -> one.account().stream()).distinct().count());
  }

  /** What was counted in a reading. */
  private sealed interface Found {
    record Events(long count) implements Found {}

    record Reminders(long open, long done, long undated) implements Found {}
  }

  private static Found read(CalendarSource<?> source, LocalDate today) throws Exception {
    if (source.events().isPresent()) {
      SystemCalendar calendar = source.events().get();
      long count = calendar.events(today, today.plusDays(CalendarCheck.EVENT_DAYS - 1)).size();
      return new Found.Events(count);
    }
    SystemReminders reminders = source.reminders().orElseThrow();
    List<SystemReminder> all = reminders.reminders(today.minusDays(CalendarCheck.DONE_DAYS));
    long done = all.stream().filter(SystemReminder::done).count();
    return new Found.Reminders(
        all.size() - done,
        done,
        all.stream().filter(one -> !one.done() && one.due().isEmpty()).count());
  }

  private static Line line(Step read, Measured<Found> measured) {
    if (measured.found().isEmpty()) {
      return CalendarCheckLines.notRead(read, measured.failure().orElseThrow(), measured.took());
    }
    return switch (measured.found().get()) {
      case Found.Events(long count) -> CalendarCheckLines.events(count, measured.took());
      case Found.Reminders(long open, long done, long undated) ->
          CalendarCheckLines.reminders(open, done, undated, measured.took());
    };
  }

  // --- Files and addresses -----------------------------------------------------

  private void files(Work work) {
    RunningSource<?> source = others.source(CalendarSource.Kind.FILES);
    Progress progress = new Progress(List.of(Step.SWITCH, Step.FILES));
    work.progress = progress;
    progress.say(CalendarCheckLines.source(source.isOn(), false));
    if (!source.isOn()) {
      end(work);
      return;
    }
    source.answer(
        true,
        _ -> {
          Optional<LogValue> failure = source.failure();
          if (!source.isOn()) {
            end(work);
            return;
          }
          if (failure.isPresent()) {
            progress.say(CalendarCheckLines.filesFailed(failure.get()));
            end(work);
            return;
          }
          source.measure(
              nanos,
              _ -> others.findings(),
              measured -> {
                measured
                    .found()
                    .ifPresentOrElse(
                        files -> {
                          work.details = CalendarCheckLines.files(files);
                          progress.say(work.details.getFirst());
                        },
                        () ->
                            progress.say(
                                CalendarCheckLines.filesFailed(measured.failure().orElseThrow())));
                end(work);
              });
        });
  }

  private void subscriptions(Work work) {
    RunningSource<?> source = others.source(CalendarSource.Kind.SUBSCRIPTIONS);
    Progress progress = new Progress(List.of(Step.SWITCH, Step.SUBSCRIPTIONS));
    work.progress = progress;
    progress.say(CalendarCheckLines.source(source.isOn(), false));
    if (!source.isOn()) {
      end(work);
      return;
    }
    source.answer(
        false,
        _ -> {
          if (!source.isOn()) {
            end(work);
            return;
          }
          if (source.failure().isPresent()) {
            progress.say(CalendarCheckLines.subscriptionsFailed(source.failure().get()));
            end(work);
            return;
          }
          // Those whose answer is waited for already are not asked twice.
          others.addresses().refresh();
          work.fetching = true;
          // It has answered after all: the addresses have a limit of their own.
          work.late = false;
          long until = nanos.getAsLong() + limits.addresses().toNanos();
          look(work, until);
        });
  }

  /** Says which addresses have answered, and looks again until all have or the time is over. */
  private void look(Work work, long until) {
    Set<String> awaited = others.addresses().awaited();
    List<SubscribedCalendar> all = others.addresses().subscriptions();
    boolean late = nanos.getAsLong() - until >= 0;
    List<Line> lines = new ArrayList<>();
    lines.add(CalendarCheckLines.subscriptions(all.size()));
    for (int i = 0; i < all.size(); i++) {
      SubscribedCalendar one = all.get(i);
      lines.add(
          !awaited.contains(one.key())
              ? CalendarCheckLines.subscription(i + 1, one)
              : late
                  ? CalendarCheckLines.noAnswer(i + 1, limits.addresses())
                  : CalendarCheckLines.awaited(i + 1));
    }
    boolean over = late || all.stream().noneMatch(one -> awaited.contains(one.key()));
    lines.add(
        over
            ? CalendarCheckLines.copies(others.addresses().unreadableCopies())
            : CalendarCheckLines.running(Step.COPIES));
    boolean same = lines.equals(work.details);
    work.details = lines;
    if (over) {
      work.progress.say(lines.getFirst());
      end(work);
      return;
    }
    if (!same) {
      publish();
    }
    later(limits.look(), () -> look(work, until));
  }

  // --- All of them -------------------------------------------------------------

  /** Shows the lines as they are now; ends the check if nothing is waited for any more. */
  private void publish() {
    if (!running || starting || closed) {
      return;
    }
    List<Group> groups = new ArrayList<>();
    works.forEach((part, work) -> groups.add(new Group(part, lines(work))));
    boolean over = works.values().stream().allMatch(work -> work.over || work.late);
    groups.add(
        new Group(
            Part.SHOWN,
            over
                ? CalendarCheckLines.shown(
                    others.onProperty().get(), others.merged(), others.merges(), others.shows())
                : List.of(CalendarCheckLines.running(Step.MERGED))));
    if (!over) {
      check.set(new CalendarCheck(groups, Optional.empty()));
      return;
    }
    running = false;
    pauses.forEach(PauseTransition::stop);
    pauses.clear();
    for (Group group : groups) {
      LOG.info("calendar check, {0}: {1}", LogValue.code(group.part()), group.logged());
    }
    check.set(new CalendarCheck(groups, Optional.of(clock.instant())));
  }

  /** Returns the lines of its steps, and what the last of them has found in detail. */
  private List<Line> lines(Work work) {
    List<Line> steps =
        work.progress.lines(
            work.late && !work.over ? Optional.of(limits.source()) : Optional.empty());
    if (work.details.isEmpty()) {
      return steps;
    }
    // The first of the details is the line of the last step.
    List<Line> all = new ArrayList<>(steps.stream().limit(1).toList());
    all.addAll(work.details);
    return all;
  }

  /** Runs something later on this thread, unless the check ends before. */
  private void later(Duration delay, Runnable action) {
    if (closed) {
      return;
    }
    PauseTransition pause = new PauseTransition(javafx.util.Duration.millis(delay.toMillis()));
    pauses.add(pause);
    pause.setOnFinished(_ -> {
      pauses.remove(pause);
      action.run();
    });
    pause.play();
  }
}
