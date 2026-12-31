package orgami.engine.sync;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import orgami.engine.preferences.GitPreferences;

/**
 * When versions are made and exchanged by themselves (plan/CONFIG.md §17, DEC-050).
 *
 * <p>Pure: it reads no clock, starts nothing and keeps nothing. Whoever runs what is due says so in
 * the next {@link State}. As long as that is done, nothing is asked for twice in a row: each
 * attempt, whatever its result, takes away the reason for it or makes it wait.
 *
 * <p>The focus of the window is no part of the state. It is a good moment to ask, since a machine
 * that slept has run no timer, but what is due then depends on the time that has passed only.
 *
 * <p>An instant that is later than now, which a clock that was put back leaves, never holds
 * anything back.
 */
public final class VersionRhythm {
  /** The waits after one, two, three failures of the network; the last one holds for all others. */
  private static final List<Duration> NETWORK_WAITS =
      Stream.of(1, 2, 5, 15).map(Duration::ofMinutes).toList();

  /** The wait after a send that another reason than the network has stopped. */
  private static final Duration SEND_WAIT = Duration.ofMinutes(15);

  /** At quit there is no time for a commit that has just failed. */
  private static final Duration QUIT_WAIT = Duration.ofMinutes(1);

  private static final Duration LONGEST_CHECK = Duration.ofMinutes(15);

  private VersionRhythm() {}

  /** What can be due, in the order in which it is done. */
  public enum Due {
    COMMIT,
    RECEIVE,
    SEND
  }

  /** How an attempt ended. */
  public enum Result {
    /** Done, or there was nothing to do. */
    OK,
    /** The remote could not be reached. */
    NO_NETWORK,
    /** Any other failure. */
    FAILED,
    /** Both sides changed the same note: nothing was touched. */
    CONFLICT
  }

  /**
   * A commit, a receive or a send that was tried.
   *
   * @param at when it ended
   */
  public record Attempt(Instant at, Result result) {
    public Attempt {
      Objects.requireNonNull(at);
      Objects.requireNonNull(result);
    }
  }

  /**
   * What is known at a moment.
   *
   * @param lastChange when a file of the workspace was last changed, by orgami or as seen on the
   *     disk; empty if none was since orgami has started
   * @param changesWait whether files of the workspace are not as in the last commit
   * @param lastCommit the last one that was tried here
   * @param toSend how many commits the remote does not have
   * @param lastReceive the last one since orgami has started; empty at the start, which is what
   *     makes the first one due
   * @param lastSend the last one since orgami has started
   * @param networkFailures how many exchanges in a row have not reached the remote
   * @param conflictWaits whether the user has a choice to make before the next exchange
   * @param quitting whether orgami is about to end
   */
  public record State(
      Optional<Instant> lastChange,
      boolean changesWait,
      Optional<Attempt> lastCommit,
      int toSend,
      Optional<Attempt> lastReceive,
      Optional<Attempt> lastSend,
      int networkFailures,
      boolean conflictWaits,
      boolean quitting) {
    /** What is known when orgami starts, before anything was looked at. */
    public static final State AT_START =
        new State(
            Optional.empty(),
            false,
            Optional.empty(),
            0,
            Optional.empty(),
            Optional.empty(),
            0,
            false,
            false);

    /**
     * @throws IllegalArgumentException if a count is negative
     */
    public State {
      Objects.requireNonNull(lastChange);
      Objects.requireNonNull(lastCommit);
      Objects.requireNonNull(lastReceive);
      Objects.requireNonNull(lastSend);
      if (toSend < 0 || networkFailures < 0) {
        throw new IllegalArgumentException("a negative count");
      }
    }
  }

  /**
   * Returns what is to be done now, in the order of {@link Due}. A send is due for commits that are
   * there already: after a commit, ask again.
   */
  public static Set<Due> due(State state, Instant now, GitPreferences preferences) {
    Set<Due> due = EnumSet.noneOf(Due.class);
    if (preferences.enabled()) {
      if (preferences.commit() == GitPreferences.Rhythm.AUTO
          && isCommitDue(state, now, idle(preferences))) {
        due.add(Due.COMMIT);
      }
      if (preferences.sync() == GitPreferences.Rhythm.AUTO
          && !state.conflictWaits()
          && isNetworkTried(state, now)) {
        boolean send = preferences.push() && isSendDue(state, now);
        if (send) {
          due.add(Due.SEND);
        }
        if (preferences.pull()
            && !state.quitting()
            && (isReceiveDue(state, now, preferences) || send && isReceiveFirst(state))) {
          due.add(Due.RECEIVE);
        }
      }
    }
    return Collections.unmodifiableSet(due);
  }

  /**
   * Returns how long nothing new will be due if the state stays as it is: zero if something is due
   * now, and fifteen minutes at most. Ask again then, and whenever the state changes.
   */
  public static Duration nextCheck(State state, Instant now, GitPreferences preferences) {
    if (!due(state, now, preferences).isEmpty()) {
      return Duration.ZERO;
    }
    // What is due changes at the end of a wait only.
    return Stream.of(
            state.lastChange().map(at -> untilPassed(at, idle(preferences), now)),
            state.lastCommit().map(last -> untilPassed(last.at(), idle(preferences), now)),
            state.lastCommit().map(last -> untilPassed(last.at(), QUIT_WAIT, now)),
            lastWithoutNetwork(state).map(at -> untilPassed(at, networkWait(state), now)),
            state.lastSend().map(last -> untilPassed(last.at(), SEND_WAIT, now)),
            state.lastReceive().map(last -> untilPassed(last.at(), period(preferences), now)))
        .flatMap(Optional::stream)
        .filter(wait -> wait.isPositive() && wait.compareTo(LONGEST_CHECK) < 0)
        .sorted()
        .filter(wait -> !due(state, now.plus(wait), preferences).isEmpty())
        .findFirst()
        .orElse(LONGEST_CHECK);
  }

  private static boolean isCommitDue(State state, Instant now, Duration idle) {
    if (!state.changesWait() || isCommitted(state, now)) {
      return false;
    }
    if (state.quitting()) {
      return state
          .lastCommit()
          .filter(last -> last.result() != Result.OK && !isPassed(last.at(), QUIT_WAIT, now))
          .isEmpty();
    }
    return state.lastChange().stream().allMatch(at -> isPassed(at, idle, now))
        && state.lastCommit().stream().allMatch(last -> isPassed(last.at(), idle, now));
  }

  /** Whether the last commit has all that is known to have changed, whatever else is said. */
  private static boolean isCommitted(State state, Instant now) {
    return state
        .lastCommit()
        .filter(last -> last.result() == Result.OK && !last.at().isAfter(now))
        .filter(last -> state.lastChange().stream().allMatch(last.at()::isAfter))
        .isPresent();
  }

  private static boolean isSendDue(State state, Instant now) {
    if (state.toSend() == 0) {
      return false;
    }
    if (state.lastSend().isEmpty()) {
      return true;
    }
    Attempt last = state.lastSend().get();
    return switch (last.result()) {
      // The wait for the network is over, or the choice is made.
      case NO_NETWORK, CONFLICT -> true;
      case OK, FAILED ->
          isPassed(last.at(), SEND_WAIT, now)
              || state
                  .lastCommit()
                  .filter(commit -> commit.result() == Result.OK && commit.at().isAfter(last.at()))
                  .isPresent();
    };
  }

  /** Whether the remote may have refused the last send for what it has and this machine has not. */
  private static boolean isReceiveFirst(State state) {
    return state
        .lastSend()
        .filter(last -> last.result() == Result.FAILED || last.result() == Result.CONFLICT)
        .filter(last ->
            state.lastReceive().stream().noneMatch(receive -> receive.at().isAfter(last.at())))
        .isPresent();
  }

  private static boolean isReceiveDue(State state, Instant now, GitPreferences preferences) {
    if (state.lastReceive().isEmpty()) {
      return true;
    }
    Attempt last = state.lastReceive().get();
    return switch (last.result()) {
      case NO_NETWORK, CONFLICT -> true;
      case OK, FAILED ->
          preferences.fetchMinutes() > 0 && isPassed(last.at(), period(preferences), now);
    };
  }

  private static boolean isNetworkTried(State state, Instant now) {
    return state.networkFailures() == 0
        || lastWithoutNetwork(state).stream().allMatch(at -> isPassed(at, networkWait(state), now));
  }

  private static Optional<Instant> lastWithoutNetwork(State state) {
    return Stream.of(state.lastReceive(), state.lastSend())
        .flatMap(Optional::stream)
        .filter(attempt -> attempt.result() == Result.NO_NETWORK)
        .map(Attempt::at)
        .max(Instant::compareTo);
  }

  private static Duration networkWait(State state) {
    int failures = Math.clamp(state.networkFailures(), 1, NETWORK_WAITS.size());
    return NETWORK_WAITS.get(failures - 1);
  }

  private static Duration idle(GitPreferences preferences) {
    return Duration.ofMinutes(preferences.commitIdleMinutes());
  }

  private static Duration period(GitPreferences preferences) {
    return Duration.ofMinutes(preferences.fetchMinutes());
  }

  private static boolean isPassed(Instant at, Duration wait, Instant now) {
    return at.isAfter(now) || !untilPassed(at, wait, now).isPositive();
  }

  private static Duration untilPassed(Instant at, Duration wait, Instant now) {
    return wait.minus(Duration.between(at, now));
  }
}
