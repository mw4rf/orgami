package orgami.app.session;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import orgami.engine.preferences.GitPreferences;
import orgami.engine.sync.FileResolution;
import orgami.engine.sync.GitSync;
import orgami.engine.sync.NeedsChoice;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncListener;
import orgami.engine.sync.SyncLook;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;
import orgami.engine.sync.VersionName;
import orgami.engine.sync.VersionRhythm;
import orgami.engine.sync.VersionRhythm.Due;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Makes the versions of the folder and exchanges them, by itself when {@link VersionRhythm} says so
 * and when the user asks. It has the one timer of git, and starts nothing while something of git
 * runs: what is asked for then waits, once each, and what is due is asked again afterwards.
 *
 * <p>Nothing runs under a dry run, with preferences that have an error, or while git is turned off.
 * With both rhythms on demand nothing runs by itself, not even a look. A failure makes no loop: the
 * rhythm gives every attempt its wait.
 *
 * <p>For the thread of the session.
 */
final class Versions {
  private static final Log LOG = Log.of(Versions.class);

  /** Between two turns, whatever is due: the end of one is no reason for the next. */
  private static final Duration LEAST_WAIT = Duration.ofMinutes(1);

  /** For the last commit, even if the preferences leave less time to the last send. */
  private static final Duration LAST_COMMIT = Duration.ofSeconds(5);

  /** What the versions need of the session. */
  interface Host {
    /** What git has to work on now. */
    Place place();

    /** Runs something later on the thread of the session; the answer takes it back. */
    Runnable later(Runnable work, Duration delay);

    /**
     * Keeps what exchanges brought, for {@link #tellArrivals}. On the thread of git, so that a run
     * that outlives the session has told it too.
     */
    void arrived(List<SyncResult.Arrival> arrivals);

    /** Tells the window what was kept: the files are read again. */
    void tellArrivals();

    /** Shows the choice that waits for the user, or that none does. */
    void show(Optional<NeedsChoice> conflict);
  }

  /** Whether git may run, and on what. */
  sealed interface Place {
    /** Git is turned off, or there is no folder. */
    record Off() implements Place {}

    /** The files are being read. */
    record NotYet() implements Place {}

    /** The preferences do not let it run. */
    record Refused(SyncRecord.Reason reason) implements Place {}

    /**
     * It may.
     *
     * @param about equal as long as what is known of the repository stays true
     * @param ground makes what a turn works with, for a commit that tells of the writes since an
     *     instant
     */
    record Open(
        Object about, GitPreferences git, Function<Optional<Instant>, VersionTurn.Ground> ground)
        implements Place {}
  }

  /** What a turn on the thread of git gives back. */
  private record Turned(VersionTurn turn, SyncRecord.Kind kind) {}

  private final Synchronisation synchronisation;
  private final Clock clock;
  private final Host host;

  /** How many changes of the files were seen; read by the thread of git. */
  private final AtomicLong changes = new AtomicLong();

  private Knowledge known = new Knowledge();
  private Object about;
  private Runnable cancel = () -> {};

  /** What the user has asked for while git worked. */
  private final Deque<Runnable> waiting = new ArrayDeque<>();

  /** Whether what runs is, or what waits has, a synchronisation that the user asked for. */
  private boolean asked;

  private boolean closed;

  Versions(Synchronisation synchronisation, Clock clock, Host host) {
    this.synchronisation = synchronisation;
    this.clock = clock;
    this.host = host;
  }

  // --- By themselves ----------------------------------------------------------

  /** A file of the folder has changed, by whatever program. */
  void changed() {
    changes.incrementAndGet();
    known.changed(clock.instant());
    check();
  }

  /** Runs what is due, or waits until something is. */
  void check() {
    check(false);
  }

  /**
   * Checks as {@link #check} does, and looks at once at a repository that could not be used: the
   * user may come back from a terminal.
   */
  void wake() {
    boolean stuck =
        known
            .look()
            .filter(look -> look.failure().isPresent() || look.noExchange().isPresent())
            .isPresent();
    check(stuck);
  }

  private void check(boolean look) {
    cancel.run();
    cancel = () -> {};
    if (closed || synchronisation.isBusy()) {
      return;
    }
    Place place = place();
    show(place);
    if (!(place instanceof Place.Open open) || !Knowledge.isAutomatic(open.git())) {
      return;
    }
    if (look || known.look().isEmpty() || !due(open).isEmpty()) {
      turn(open);
    } else {
      wait(open);
    }
  }

  private Set<Due> due(Place.Open open) {
    return VersionRhythm.due(known.state(false), clock.instant(), open.git());
  }

  private void wait(Place.Open open) {
    Duration wait = VersionRhythm.nextCheck(known.state(false), clock.instant(), open.git());
    cancel = host.later(this::check, wait.isPositive() ? wait : LEAST_WAIT);
  }

  private void turn(Place.Open open) {
    run(
        open,
        SyncRecord.Kind.BY_ITSELF,
        Optional.empty(),
        turn -> {
          turn.due(false, () -> true);
          return SyncRecord.Kind.BY_ITSELF;
        },
        _ -> {});
  }

  // --- Asked for --------------------------------------------------------------

  /** Commits, receives and sends at once; does nothing if that is asked for already. */
  void synchronise() {
    if (closed || asked) {
      return;
    }
    if (synchronisation.isBusy()) {
      asked = true;
      waiting.add(() -> {
        asked = false;
        synchronise();
      });
      return;
    }
    switch (place()) {
      case Place.Off _, Place.NotYet _ -> {}
      case Place.Refused(SyncRecord.Reason reason) ->
          synchronisation.publish(
              synchronisation
                  .state()
                  .after(
                      new SyncRecord(clock.instant(), Map.of(), new SyncRecord.NotStarted(reason)))
                  .with(Standing.refused(reason)));
      case Place.Open open -> {
        asked = true;
        run(
            open,
            SyncRecord.Kind.ASKED,
            Optional.of(SyncStep.STATUS),
            turn ->
                turn.everything() ? SyncRecord.Kind.ASKED : SyncRecord.Kind.ASKED_WITHOUT_REMOTE,
            _ -> asked = false);
      }
    }
  }

  /**
   * Ends the conflict as the user wants, then sends.
   *
   * @param done receives the end of both on this thread
   */
  void resolve(
      NeedsChoice.Sides sides, Map<String, FileResolution> resolutions, Consumer<SyncResult> done) {
    if (closed) {
      return;
    }
    if (synchronisation.isBusy()) {
      waiting.add(() -> resolve(sides, resolutions, done));
      return;
    }
    switch (place()) {
      case Place.Open open ->
          run(
              open,
              SyncRecord.Kind.ASKED,
              Optional.of(SyncStep.STATUS),
              turn -> {
                turn.resolve(sides, resolutions);
                return SyncRecord.Kind.ASKED;
              },
              result ->
                  done.accept(result.orElseGet(() -> GitSync.refused(SyncFailure.INTERRUPTED))));
      case Place.Refused(SyncRecord.Reason reason) ->
          done.accept(
              GitSync.refused(
                  reason == SyncRecord.Reason.DRY_RUN
                      ? SyncFailure.DRY_RUN
                      : SyncFailure.INTERRUPTED));
      case Place.Off _, Place.NotYet _ -> done.accept(GitSync.refused(SyncFailure.INTERRUPTED));
    }
  }

  /**
   * Makes a version under words of the user. Nothing of the remote is asked for.
   *
   * @param done receives the end on this thread
   */
  void mark(VersionName name, Consumer<Marking> done) {
    if (closed) {
      return;
    }
    if (synchronisation.isBusy()) {
      waiting.add(() -> mark(name, done));
      return;
    }
    switch (place()) {
      case Place.Off _, Place.NotYet _ -> done.accept(new Marking.NoGit());
      case Place.Refused(SyncRecord.Reason reason) -> done.accept(new Marking.NotStarted(reason));
      case Place.Open _ when known.conflict().isPresent() ->
          done.accept(new Marking.ConflictWaits());
      case Place.Open open ->
          run(
              open,
              SyncRecord.Kind.MARKED,
              Optional.of(SyncStep.STATUS),
              turn -> {
                turn.mark(name);
                return SyncRecord.Kind.MARKED;
              },
              result -> done.accept(marking(result)));
    }
  }

  private static Marking marking(Optional<SyncResult> result) {
    if (result.isEmpty()) {
      return new Marking.NotStarted(SyncRecord.Reason.DEFECT);
    }
    return result
        .get()
        .failure()
        .<Marking>map(failed -> new Marking.Failed(failed.reason()))
        .orElseGet(Marking.Marked::new);
  }

  /**
   * Receives now, so that a conflict is that of both sides as they are.
   *
   * @param done receives the choice that waits then, on this thread
   */
  void rehearse(Consumer<Optional<NeedsChoice>> done) {
    if (closed) {
      return;
    }
    if (synchronisation.isBusy()) {
      waiting.add(() -> rehearse(done));
      return;
    }
    if (place() instanceof Place.Open open) {
      run(
          open,
          SyncRecord.Kind.BY_ITSELF,
          Optional.of(SyncStep.STATUS),
          turn -> {
            turn.receiveNow();
            return SyncRecord.Kind.BY_ITSELF;
          },
          _ -> done.accept(known.conflict()));
    } else {
      done.accept(known.conflict());
    }
  }

  // --- The thread of git ------------------------------------------------------

  /**
   * @param shown the step to show at once; empty for what is due, which nobody waits for
   * @param done receives all that git did, after it was shown; nothing if there was an error
   */
  private void run(
      Place.Open open,
      SyncRecord.Kind kind,
      Optional<SyncStep> shown,
      Function<VersionTurn, SyncRecord.Kind> work,
      Consumer<Optional<SyncResult>> done) {
    cancel.run();
    cancel = () -> {};
    Instant time = clock.instant();
    Knowledge copy = known.copy();
    VersionTurn.Ground ground = open.ground().apply(known.uncommitted());
    boolean started =
        synchronisation.run(
            shown,
            (SyncListener listener) -> {
              VersionTurn turn = new VersionTurn(ground, clock, changes, listener, copy);
              try {
                return new Turned(turn, work.apply(turn));
              } finally {
                host.arrived(turn.arrivals());
              }
            },
            end -> {
              Optional<SyncResult> result = end.result().flatMap(turned -> turned.turn().result());
              learn(open, end.result());
              SyncState next = synchronisation.state().idle();
              if (end.result().isEmpty()) {
                next =
                    next.after(
                        new SyncRecord(
                            time,
                            end.durations(),
                            new SyncRecord.NotStarted(SyncRecord.Reason.DEFECT),
                            kind));
              } else if (shown.isEmpty() && result.filter(Versions::isIdle).isPresent()) {
                next = next.lookedAt(time);
              } else if (result.isPresent()) {
                next =
                    next.after(
                        new SyncRecord(
                            time,
                            end.durations(),
                            new SyncRecord.Ran(result.get()),
                            end.result().get().kind()));
              }
              Place place = place();
              // Before the end of the run, at which the window looks for what is new.
              host.tellArrivals();
              synchronisation.publish(next.with(standing(place)));
              host.show(known.conflict());
              done.accept(result);
              freed();
            });
    if (!started) {
      throw new IllegalStateException("something runs");
    }
  }

  /** Whether git did nothing but look, so that a run that was due leaves no line in the log. */
  private static boolean isIdle(SyncResult result) {
    return result.outcome() == SyncResult.Outcome.NOTHING_TO_DO && result.lock().isEmpty();
  }

  private void learn(Place.Open open, Optional<Turned> turned) {
    if (!open.about().equals(about)) {
      // It was about another repository.
      return;
    }
    if (turned.isEmpty()) {
      // What was due must not be tried again at once.
      due(open).forEach(due -> known.failed(due, clock.instant(), SyncFailure.GIT_FAILED));
      known.looked(SyncLook.failed(SyncFailure.GIT_FAILED), clock.instant());
      return;
    }
    VersionTurn turn = turned.get().turn();
    Knowledge learned = turn.known();
    if (changes.get() != turn.seen()) {
      learned.addChanges(known);
    }
    known = learned;
  }

  /** Goes on with what waits, once git has ended and that is shown. */
  void freed() {
    Runnable next = waiting.poll();
    if (next != null) {
      next.run();
    }
    if (closed || synchronisation.isBusy()) {
      return;
    }
    if (place() instanceof Place.Open open && Knowledge.isAutomatic(open.git())) {
      cancel.run();
      if (known.look().isEmpty()) {
        turn(open);
      } else {
        wait(open);
      }
    }
  }

  /** Forgets what is known: the repository is another one. */
  void forget() {
    known = new Knowledge();
  }

  // --- What there is to say ---------------------------------------------------

  private Place place() {
    Place place = host.place();
    switch (place) {
      case Place.Open open -> {
        if (!open.about().equals(about)) {
          forget();
          about = open.about();
        }
      }
      case Place.Off _ -> {
        forget();
        about = null;
      }
      case Place.NotYet _, Place.Refused _ -> {}
    }
    return place;
  }

  private void show(Place place) {
    synchronisation.publish(synchronisation.state().with(standing(place)));
    host.show(known.conflict());
  }

  private Standing standing(Place place) {
    Standing next =
        switch (place) {
          case Place.Off _ -> Standing.UNKNOWN;
          case Place.NotYet _ -> synchronisation.state().standing();
          case Place.Refused(SyncRecord.Reason reason) -> Standing.refused(reason);
          case Place.Open open -> known.standing(open.git());
        };
    if (next.kind() != synchronisation.state().standing().kind()) {
      LOG.info("versions: {0}", LogValue.code(next.kind()));
    }
    return next;
  }

  // --- The end ----------------------------------------------------------------

  /** What is left to do for git once nothing is written any more. */
  interface Farewell {
    /** Commits, then sends within the time that the preferences give; completes at the end. */
    CompletionStage<Void> begin();
  }

  /**
   * Starts nothing any more.
   *
   * @return the last turn; empty if nothing runs by itself
   */
  Optional<Farewell> close() {
    closed = true;
    cancel.run();
    waiting.clear();
    long start = System.nanoTime();
    if (!(place() instanceof Place.Open open) || !Knowledge.isAutomatic(open.git())) {
      return Optional.empty();
    }
    VersionTurn.Ground ground = open.ground().apply(known.uncommitted());
    Knowledge copy = known.copy();
    Duration quit = Duration.ofSeconds(open.git().quitSeconds());
    return Optional.of(() -> {
      Duration left = quit.minusNanos(System.nanoTime() - start);
      return lastTurn(new VersionTurn(ground, clock, changes, SyncListener.NONE, copy), left);
    });
  }

  private static CompletionStage<Void> lastTurn(VersionTurn turn, Duration forExchange) {
    CompletableFuture<Void> over = new CompletableFuture<>();
    AtomicBoolean exchanging = new AtomicBoolean();
    AtomicBoolean late = new AtomicBoolean(!forExchange.isPositive());
    Thread thread =
        Thread.ofPlatform()
            .daemon()
            .name("orgami-sync")
            .start(() -> {
              try {
                turn.due(
                    true,
                    () -> {
                      exchanging.set(true);
                      return !late.get();
                    });
              } catch (RuntimeException | Error e) {
                // Its message may have names of files.
                LOG.error("The last work of git failed: {0}", LogValue.type(e));
              } finally {
                over.complete(null);
              }
            });
    Synchronisation.unlessOver(
        over,
        forExchange,
        () -> {
          late.set(true);
          if (exchanging.get()) {
            thread.interrupt();
          }
        });
    Synchronisation.unlessOver(
        over,
        forExchange.compareTo(LAST_COMMIT) > 0 ? forExchange : LAST_COMMIT,
        thread::interrupt);
    return over;
  }
}
