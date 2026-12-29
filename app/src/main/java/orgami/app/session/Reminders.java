package orgami.app.session;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import orgami.app.session.ReminderState.Due;
import orgami.engine.preferences.Preferences;
import orgami.engine.reminders.Reminder;
import orgami.engine.reminders.ReminderId;
import orgami.engine.reminders.ReminderPlanner;
import orgami.engine.reminders.ReminderSchedule;
import orgami.store.Scheduler;

/**
 * Follows which reminders are due. {@link ReminderPlanner} says when each one is; this class knows
 * up to which instant they were shown, and wakes at the next one.
 *
 * <p>Nothing is counted: each time, everything between the instant seen last and now is looked at.
 * So it makes no difference whether the time in between was waited for, slept through, or skipped
 * by a clock that was set. The timer of the JVM stands still while the machine sleeps, which is why
 * the time is compared at least once a minute.
 *
 * <p>A reminder is announced if it falls due after the instant seen last. That instant follows the
 * clock two minutes behind, so one that a change of the files puts earlier, such as an entry
 * planned for an hour ago, is not announced: whoever made the change knows. An entry planned for
 * this very minute still is.
 *
 * <p>Another date of an entry is another reminder, whatever became of the former one. The same
 * reminder gets another time only if the preferences have another {@code all_day_at}. If that time
 * is still to come, it falls due again then, even if it was dismissed; if it is past, the reminder
 * stays as it is, listed or dismissed, with the new time.
 *
 * <p>Announced ones are remembered for as long as {@link ReminderPlanner#MISSED_DAYS}, so that none
 * comes twice, and one whose entry was closed by mistake comes back when that is undone.
 *
 * <p>For the thread of the session.
 */
final class Reminders {
  /** How far ahead the next reminder is looked for. */
  private static final Duration AHEAD = Duration.ofDays(1);

  /** After how long the time is compared again, whatever the timer was set to. */
  private static final Duration LONGEST_WAIT = Duration.ofMinutes(1);

  /**
   * What is told later than that was missed. A clock that is put back by less has only been
   * corrected, and what was told stays so.
   */
  private static final Duration SLACK = LONGEST_WAIT.multipliedBy(2);

  /**
   * How old the kept instant may get before a look renews it although nothing fell due. After a
   * crash, what a change of the files put in that time may be listed as missed.
   */
  private static final Duration KEPT = Duration.ofMinutes(5);

  /** What was announced. */
  private static final class Told {
    private final boolean missed;
    private Reminder reminder;

    /** Whether the files still have it. */
    private boolean there = true;

    private boolean dismissed;

    Told(Reminder reminder, boolean missed) {
      this.reminder = reminder;
      this.missed = missed;
    }

    boolean isShown() {
      return there && !dismissed;
    }
  }

  private final Clock clock;
  private final Scheduler scheduler;
  private final Environment.Reminding services;
  private final Consumer<ReminderState> publisher;

  private final Map<ReminderId, Told> told = new LinkedHashMap<>();

  /** Those that the notifier was told of last, without having been told that they are gone. */
  private Set<ReminderId> announced = Set.of();

  private ReminderState published = ReminderState.NONE;

  /** Whether there was no rule the last time. */
  private boolean off;

  /** Null as long as there is no rule or no file was read. */
  private ReminderPlanner planner;

  private Preferences preferences;
  private WorkspaceContent content;

  /**
   * All that was due until then was shown, that instant included. What fell due later may have been
   * shown as well, and is remembered. Null if nobody has looked.
   */
  private Instant seen;

  /** The instant that the next start finds, as far as is known. */
  private Instant kept;

  /** When something is to be done next. */
  private Instant next;

  private Runnable timer = () -> {};

  /**
   * @param publisher receives each state that differs from the one before
   */
  Reminders(
      Clock clock,
      Scheduler scheduler,
      Environment.Reminding services,
      Consumer<ReminderState> publisher) {
    this.clock = clock;
    this.scheduler = scheduler;
    this.services = services;
    this.publisher = publisher;
  }

  /** Goes on with other files or other preferences. */
  void follow(Preferences preferences, WorkspaceContent content) {
    if (preferences.reminders().isEmpty()) {
      turnOff();
      return;
    }
    off = false;
    advance();
    this.preferences = preferences;
    this.content = content;
    this.planner = new ReminderPlanner(preferences, content.agenda());
    look();
  }

  /** Waits for {@link #follow}: the files are being read again. What is shown stays. */
  void pause() {
    advance();
    stopTimer();
    planner = null;
    content = null;
  }

  /** Shows nothing any more of the files that were followed. */
  void forget() {
    pause();
    if (seen != null && now().isBefore(next)) {
      // What was shown in the last minutes is not remembered any more.
      seen = now();
    }
    told.clear();
    publish(ReminderState.NONE);
  }

  /** Compares the time; to be called when it may have jumped. */
  void wake() {
    if (planner == null) {
      return;
    }
    Instant now = now();
    if (now.isBefore(next) && !now.isBefore(seen)) {
      advance();
      startTimer();
    } else {
      look();
    }
  }

  /** Takes reminders off the list. They do not come back, and nothing is written in a file. */
  void dismiss(Collection<ReminderId> reminders) {
    for (ReminderId id : reminders) {
      Told one = told.get(id);
      if (one != null) {
        one.dismissed = true;
      }
    }
    publish(new ReminderState(shown(), published.problems()));
  }

  /**
   * Ends everything; what was announced outside the window goes away. To be called while the files
   * are still followed: the next start goes on from here.
   */
  void close() {
    if (planner != null) {
      Instant now = now();
      if (now.isBefore(next)) {
        keep(now);
      } else if (seen.isAfter(kept)) {
        // Something fell due that was not shown. What was, is not after the instant kept.
        keep(seen);
      }
    }
    forget();
  }

  /** Moves the instant seen last if nothing fell due since: the files may be others soon. */
  private void advance() {
    Instant now = now();
    if (planner != null && now.isBefore(next)) {
      seenAt(now);
    }
  }

  private void seenAt(Instant now) {
    Instant almost = now.minus(SLACK);
    if (now.isBefore(seen)) {
      seen = now;
    } else if (almost.isAfter(seen)) {
      seen = almost;
    }
  }

  private void keep(Instant instant) {
    if (!instant.equals(kept)) {
      kept = instant;
      services.lastSeen().save(Optional.of(instant));
    }
  }

  private void turnOff() {
    forget();
    if (off) {
      return;
    }
    off = true;
    // What falls due from now on is not missed: nobody wants to know.
    if (seen != null || services.lastSeen().read().isPresent()) {
      services.lastSeen().save(Optional.empty());
    }
    seen = null;
    kept = null;
  }

  private Instant now() {
    // A reminder is due at a whole minute, and what is kept between two starts has no fractions.
    return clock.instant().truncatedTo(ChronoUnit.SECONDS);
  }

  private void look() {
    stopTimer();
    Instant now = now();
    next = now;
    if (seen == null) {
      kept = services.lastSeen().read().orElse(null);
      seen = kept == null ? now : kept;
    }
    ZoneId zone = clock.getZone();
    Instant oldest = now.atZone(zone).minusDays(ReminderPlanner.MISSED_DAYS).toInstant();
    // If the clock was put back, what is not due yet by the new time falls due again.
    told.values()
        .removeIf(one -> {
          Instant due = due(one.reminder, zone);
          return due.isBefore(oldest) || due.isAfter(now.plus(SLACK));
        });

    Instant until = now.plus(AHEAD);
    ReminderSchedule schedule = between(oldest, until, zone);
    told.values().forEach(one -> one.there = false);
    next = until;
    boolean fresh = false;
    for (Reminder reminder : schedule.reminders()) {
      Instant due = due(reminder, zone);
      Told before = told.get(reminder.id());
      // One that the clock, put back by a second, makes due again was told all the same.
      if (before != null && (before.reminder.due().equals(reminder.due()) || !due.isAfter(now))) {
        before.reminder = reminder;
        before.there = true;
      } else if (due.isAfter(now)) {
        told.remove(reminder.id());
        next = due.isBefore(next) ? due : next;
      } else if (due.isAfter(seen) && !due.isBefore(oldest)) {
        told.put(reminder.id(), new Told(reminder, due.isBefore(now.minus(SLACK))));
        fresh = true;
      }
    }
    seenAt(now);
    publish(new ReminderState(shown(), schedule.problems()));
    if (fresh || kept == null || now.isBefore(kept) || !now.isBefore(kept.plus(KEPT))) {
      keep(now);
    }
    startTimer();
  }

  /**
   * The planner thinks in local times, which are not in order on a day of clock change: it is asked
   * for more, and the caller compares instants.
   */
  private ReminderSchedule between(Instant from, Instant to, ZoneId zone) {
    return planner.between(
        content.listedFiles(),
        LocalDateTime.ofInstant(from, zone).minusDays(1),
        LocalDateTime.ofInstant(to, zone).plusDays(1));
  }

  private static Instant due(Reminder reminder, ZoneId zone) {
    return reminder.due().atZone(zone).toInstant();
  }

  private List<Due> shown() {
    // The sort is stable: what fell due together stays in the order in which it was found.
    return told.values().stream()
        .filter(Told::isShown)
        .sorted(Comparator.comparing((Told one) -> one.reminder.due()).reversed())
        .map(one ->
            new Due(
                one.reminder, preferences.reminders().get(one.reminder.id().rule()), one.missed))
        .toList();
  }

  private void publish(ReminderState state) {
    if (!state.equals(published)) {
      published = state;
      publisher.accept(state);
    }
    Set<ReminderId> now = new HashSet<>();
    List<Due> fresh = new ArrayList<>();
    for (Due due : state.due()) {
      now.add(due.reminder().id());
      if (!announced.contains(due.reminder().id())) {
        fresh.add(due);
      }
    }
    Set<ReminderId> before = announced;
    announced = now;
    before.stream().filter(id -> !now.contains(id)).forEach(services.notifier()::gone);
    // The earliest first, as they fell due.
    fresh.reversed().forEach(due -> services.notifier().due(due.reminder(), due.missed()));
  }

  private void startTimer() {
    stopTimer();
    Duration wait = Duration.between(clock.instant(), next);
    timer =
        scheduler.schedule(
            this::wake,
            wait.isNegative()
                ? Duration.ZERO
                : wait.compareTo(LONGEST_WAIT) < 0 ? wait : LONGEST_WAIT);
  }

  private void stopTimer() {
    timer.run();
    timer = () -> {};
  }
}
