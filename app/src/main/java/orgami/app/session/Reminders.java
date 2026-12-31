package orgami.app.session;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
import orgami.app.session.Environment.Waiting;
import orgami.app.session.ReminderState.Due;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.QuietHours;
import orgami.engine.preferences.ReminderPreferences.LeadTime;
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
 * <p>One that is older than {@code notifications.missed_days} is not announced. Announced ones are
 * remembered for as long, and for {@value #REMEMBERED_DAYS} days at least, so that none comes
 * twice, and one whose entry was closed by mistake comes back when that is undone.
 *
 * <p><b>Again.</b> The user may put a listed one off: it leaves the list and comes back later as a
 * new one would. What waits so is kept for the next start as well, by a digest and two instants.
 *
 * <p><b>Quiet hours.</b> What falls due in them is listed, and the state says that nothing is to be
 * announced; the end of them is a state of its own. What came in them is kept too: the next start
 * may be after their end, and nobody was told of it.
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

  /** For how many days what was announced is remembered at least. */
  private static final int REMEMBERED_DAYS = 7;

  /** What was announced. */
  private static final class Told {
    private boolean missed;
    private Reminder reminder;

    /** Whether the files still have it. */
    private boolean there = true;

    private boolean dismissed;

    /** When it comes back; null if it was never put off. */
    private Instant until;

    /** Whether it has not come back yet. */
    private boolean waits;

    Told(Reminder reminder, boolean missed) {
      this.reminder = reminder;
      this.missed = missed;
    }

    void putOff(Instant until) {
      this.until = until;
      waits = true;
    }

    /** Says that it is back, if it is. */
    void comeBack(Instant now) {
      if (waits && !isPutOff(now)) {
        waits = false;
        missed = until.isBefore(now.minus(SLACK));
      }
    }

    boolean isShown(Instant now) {
      return there && !dismissed && !isPutOff(now);
    }

    boolean isPutOff(Instant now) {
      return until != null && until.isAfter(now);
    }

    /** When it was to be announced the last time. */
    Instant came(ZoneId zone) {
      return until == null ? due(reminder, zone) : until;
    }
  }

  private final Clock clock;
  private final Scheduler scheduler;
  private final Environment.LastSeen lastSeen;
  private final Consumer<ReminderState> publisher;

  private final Map<ReminderId, Told> told = new LinkedHashMap<>();

  /** What the last start left, by its digest, as long as the files do not have it. */
  private final Map<String, Waiting> left = new HashMap<>();

  /** What the next start finds. */
  private List<Waiting> keptWaiting = List.of();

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
      Environment.LastSeen lastSeen,
      Consumer<ReminderState> publisher) {
    this.clock = clock;
    this.scheduler = scheduler;
    this.lastSeen = lastSeen;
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
    // The files may be opened again.
    waiting().forEach(one -> left.put(one.reminder(), one));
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
    keepWaiting();
    publish(new ReminderState(shown(), published.problems(), published.quiet()));
  }

  /** Takes reminders off the list until some time from now, when they come back as if new. */
  void putOff(Collection<ReminderId> reminders, LeadTime time) {
    if (planner == null) {
      return;
    }
    ZonedDateTime now = now().atZone(clock.getZone());
    ZonedDateTime until =
        switch (time.unit()) {
          case MINUTE -> now.plusMinutes(time.amount());
          case HOUR -> now.plusHours(time.amount());
          case DAY -> now.plusDays(time.amount());
          case WEEK -> now.plusWeeks(time.amount());
        };
    for (ReminderId id : reminders) {
      Told one = told.get(id);
      if (one != null && !one.dismissed) {
        one.putOff(until.toInstant());
      }
    }
    keepWaiting();
    look();
  }

  /**
   * Ends everything: nothing is due any more. To be called while the files are still followed: the
   * next start goes on from here.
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
      lastSeen.save(Optional.of(instant));
    }
  }

  private void turnOff() {
    forget();
    if (off) {
      return;
    }
    off = true;
    // What falls due from now on is not missed: nobody wants to know.
    if (seen != null || lastSeen.read().isPresent()) {
      lastSeen.save(Optional.empty());
    }
    left.clear();
    keptWaiting = List.of();
    if (!lastSeen.waiting().isEmpty()) {
      lastSeen.saveWaiting(List.of());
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
      kept = lastSeen.read().orElse(null);
      seen = kept == null ? now : kept;
      keptWaiting = lastSeen.waiting();
      keptWaiting.forEach(one -> left.put(one.reminder(), one));
    }
    ZoneId zone = clock.getZone();
    int missedDays = preferences.notifications().missedDays();
    Instant forgotten =
        now.atZone(zone).minusDays(Math.max(missedDays, REMEMBERED_DAYS)).toInstant();
    // What fell due a moment ago was not missed, even if nothing that was missed is wanted.
    Instant oldest = earlier(now.atZone(zone).minusDays(missedDays).toInstant(), now.minus(SLACK));
    // If the clock was put back, what is not due yet by the new time falls due again.
    told.values()
        .removeIf(one -> {
          Instant due = due(one.reminder, zone);
          return one.came(zone).isBefore(forgotten) || due.isAfter(now.plus(SLACK));
        });
    left.values().removeIf(one -> one.until().isBefore(forgotten));

    Instant until = now.plus(AHEAD);
    ReminderSchedule schedule = between(first(forgotten, zone), until, zone);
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
      } else if (isLeft(reminder, due, oldest)) {
        Waiting one = left.remove(digest(reminder.id()));
        Told back = new Told(reminder, false);
        if (!one.until().equals(due)) {
          back.putOff(one.until());
        }
        told.put(reminder.id(), back);
        fresh = true;
      } else if (due.isAfter(seen) && !due.isBefore(oldest)) {
        told.put(reminder.id(), new Told(reminder, due.isBefore(now.minus(SLACK))));
        fresh = true;
      }
    }
    for (Told one : told.values()) {
      one.comeBack(now);
      if (one.there && !one.dismissed && one.isPutOff(now)) {
        next = earlier(next, one.until);
      }
    }
    Optional<QuietHours> hours = preferences.notifications().quietHours();
    LocalDateTime local = LocalDateTime.ofInstant(now, zone);
    if (hours.isPresent()) {
      Instant change = hours.get().nextChange(local).atZone(zone).toInstant();
      // An hour that a clock change repeats is there twice.
      next = earlier(next, change.isAfter(now) ? change : now.plus(LONGEST_WAIT));
    }
    boolean quiet = hours.filter(some -> some.contains(local)).isPresent();
    seenAt(now);
    publish(new ReminderState(shown(), schedule.problems(), quiet));
    keepWaiting();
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

  /** Returns from when on reminders are looked for: what waits may have been due long ago. */
  private Instant first(Instant forgotten, ZoneId zone) {
    return Stream.concat(
            told.values().stream()
                .filter(one -> one.until != null)
                .map(one -> due(one.reminder, zone)),
            left.values().stream().map(Waiting::due))
        .reduce(forgotten, Reminders::earlier);
  }

  private boolean isLeft(Reminder reminder, Instant due, Instant oldest) {
    if (left.isEmpty()) {
      return false;
    }
    Waiting one = left.get(digest(reminder.id()));
    return one != null && one.due().equals(due) && !one.until().isBefore(oldest);
  }

  /** Returns what the next start has to know: what waits, and what nobody was told of. */
  private List<Waiting> waiting() {
    Instant now = now();
    ZoneId zone = clock.getZone();
    return told.values().stream()
        .filter(one ->
            !one.dismissed && (one.isPutOff(now) || one.there && isUntold(one.came(zone), now)))
        .map(one -> new Waiting(digest(one.reminder.id()), due(one.reminder, zone), one.came(zone)))
        .toList();
  }

  /** Whether something came in the quiet hours that it is now. */
  private boolean isUntold(Instant came, Instant now) {
    if (!published.quiet() || preferences == null) {
      return false;
    }
    LocalDateTime local = LocalDateTime.ofInstant(came, clock.getZone());
    return preferences
        .notifications()
        .quietHours()
        .filter(hours ->
            hours.contains(local)
                && hours.nextChange(local).atZone(clock.getZone()).toInstant().isAfter(now))
        .isPresent();
  }

  private void keepWaiting() {
    List<Waiting> all =
        Stream.concat(left.values().stream(), waiting().stream())
            .sorted(Comparator.comparing(Waiting::until).thenComparing(Waiting::reminder))
            .toList();
    if (!all.equals(keptWaiting)) {
      keptWaiting = all;
      lastSeen.saveWaiting(all);
    }
  }

  /** Names a reminder for the state file, which says nothing of the entries. */
  private static String digest(ReminderId id) {
    // It leaves the entry out, whose name may hold any text.
    String text = id.entry() + "\n" + id;
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest, 0, 16);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Instant earlier(Instant one, Instant other) {
    return one.isBefore(other) ? one : other;
  }

  private static Instant due(Reminder reminder, ZoneId zone) {
    return reminder.due().atZone(zone).toInstant();
  }

  private List<Due> shown() {
    Instant now = now();
    // The sort is stable: what fell due together stays in the order in which it was found.
    return told.values().stream()
        .filter(one -> one.isShown(now))
        .map(one ->
            new Due(
                one.reminder,
                preferences.reminders().get(one.reminder.id().rule()),
                one.missed,
                Optional.ofNullable(one.until)
                    .map(until -> LocalDateTime.ofInstant(until, clock.getZone()))))
        .sorted(Comparator.comparing(Due::came).reversed())
        .toList();
  }

  private void publish(ReminderState state) {
    if (!state.equals(published)) {
      published = state;
      publisher.accept(state);
    }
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
