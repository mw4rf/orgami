package orgami.engine.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.engine.sync.VersionRhythm.Due.COMMIT;
import static orgami.engine.sync.VersionRhythm.Due.RECEIVE;
import static orgami.engine.sync.VersionRhythm.Due.SEND;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.engine.preferences.GitPreferences;
import orgami.engine.preferences.GitPreferences.Rhythm;
import orgami.engine.sync.VersionRhythm.Attempt;
import orgami.engine.sync.VersionRhythm.Due;
import orgami.engine.sync.VersionRhythm.Result;
import orgami.engine.sync.VersionRhythm.State;

/** Times are minutes after {@link #START}, and seconds where they count. */
class VersionRhythmTest {
  private static final Instant START = Instant.parse("2026-03-04T08:00:00Z");
  private static final GitPreferences AUTO = preferences(Rhythm.AUTO, Rhythm.AUTO, 15);

  private static GitPreferences preferences(Rhythm commit, Rhythm sync, int fetchMinutes) {
    return preferences(true, commit, sync, fetchMinutes, true, true);
  }

  private static GitPreferences preferences(
      boolean enabled, Rhythm commit, Rhythm sync, int fetchMinutes, boolean pull, boolean push) {
    GitPreferences defaults = GitPreferences.DEFAULTS;
    return new GitPreferences(
        enabled,
        defaults.repository(),
        defaults.executable(),
        defaults.environment(),
        commit,
        5,
        sync,
        fetchMinutes,
        defaults.quitSeconds(),
        pull,
        push,
        defaults.commitMessage());
  }

  private static Instant at(double minutes) {
    return START.plusSeconds(Math.round(minutes * 60));
  }

  private static Set<Due> due(Known known, double minutes) {
    return due(known, minutes, AUTO);
  }

  private static Set<Due> due(Known known, double minutes, GitPreferences preferences) {
    return VersionRhythm.due(known.state(), at(minutes), preferences);
  }

  private static Duration next(Known known, double minutes) {
    return VersionRhythm.nextCheck(known.state(), at(minutes), AUTO);
  }

  /** A state that is made step by step; at first the remote was just asked and all is quiet. */
  private static final class Known {
    private Optional<Instant> change = Optional.empty();
    private boolean waits;
    private Optional<Attempt> commit = Optional.empty();
    private int toSend;
    private Optional<Attempt> receive = Optional.of(new Attempt(START, Result.OK));
    private Optional<Attempt> send = Optional.empty();
    private int failures;
    private boolean conflict;
    private boolean quitting;

    State state() {
      return new State(change, waits, commit, toSend, receive, send, failures, conflict, quitting);
    }

    Known changed(double minutes) {
      change = Optional.of(at(minutes));
      waits = true;
      return this;
    }

    Known committed(double minutes, Result result) {
      commit = Optional.of(new Attempt(at(minutes), result));
      if (result == Result.OK) {
        waits = false;
        toSend++;
      }
      return this;
    }

    Known received(double minutes, Result result) {
      receive = Optional.of(new Attempt(at(minutes), result));
      return exchanged(result);
    }

    Known sent(double minutes, Result result) {
      send = Optional.of(new Attempt(at(minutes), result));
      if (result == Result.OK) {
        toSend = 0;
      }
      return exchanged(result);
    }

    private Known exchanged(Result result) {
      failures = result == Result.NO_NETWORK ? failures + 1 : 0;
      conflict = result == Result.CONFLICT;
      return this;
    }

    Known choiceMade() {
      conflict = false;
      return this;
    }

    Known toSend(int commits) {
      toSend = commits;
      return this;
    }

    Known quitting() {
      quitting = true;
      return this;
    }
  }

  // Commits.

  @ParameterizedTest
  @CsvSource({"3, false", "5, false", "7.9, false", "8, true", "60, true"})
  void aCommitWaitsForTheQuietTime(double now, boolean expected) {
    assertEquals(expected, due(new Known().changed(3), now).contains(COMMIT));
  }

  @Test
  void eachChangeStartsTheQuietTimeAgain() {
    Known known = new Known().changed(1);
    assertEquals(Set.of(), due(known.changed(5), 6));
    assertEquals(Set.of(COMMIT), due(known, 10));
  }

  @Test
  void whatWasLeftByTheLastRunIsCommittedAtOnce() {
    Known known = new Known();
    known.waits = true;
    assertEquals(Set.of(COMMIT), due(known, 0));
  }

  @Test
  void withoutAChangeThereIsNoCommit() {
    Known known = new Known().changed(1);
    known.waits = false;
    assertEquals(Set.of(), due(known, 10));
    assertEquals(Set.of(), due(known.quitting(), 10));
  }

  @Test
  void quittingDoesNotWaitForTheQuietTime() {
    assertEquals(Set.of(COMMIT), due(new Known().changed(3).quitting(), 3));
  }

  @Test
  void theSameStateIsNeverCommittedTwice() {
    Known known = new Known().changed(1).committed(6, Result.OK).sent(6, Result.OK);
    assertEquals(Set.of(), due(known, 11));
    // Nor when what is known of the files is not up to date.
    known.waits = true;
    for (double now = 6; now < 14; now += 0.5) {
      assertEquals(Set.of(), due(known, now));
    }
    assertEquals(Set.of(), due(known.quitting(), 14));
  }

  @Test
  void aCommitThatFailedIsTriedAgainAfterTheQuietTime() {
    Known known = new Known().changed(1).committed(6, Result.FAILED);
    assertEquals(Set.of(), due(known, 10.9));
    assertEquals(Set.of(COMMIT), due(known, 11));
    assertEquals(Set.of(), due(known.quitting(), 6.5));
    assertEquals(Set.of(COMMIT), due(known, 7));
  }

  // Sends.

  @Test
  void aSendFollowsACommit() {
    Known known = new Known().changed(1).committed(6, Result.OK);
    assertEquals(Set.of(SEND), due(known, 6));
    assertEquals(Set.of(), due(known.sent(6, Result.OK), 6));
    assertEquals(Set.of(SEND), due(known.changed(7).committed(12, Result.OK), 12));
  }

  @Test
  void quittingSendsAndReceivesNothing() {
    Known known = new Known().changed(1).committed(20, Result.OK).quitting();
    assertEquals(Set.of(SEND), due(known, 20));
    known.receive = Optional.empty();
    assertEquals(Set.of(SEND), due(known, 20));
  }

  @Test
  void aSendThatWasRefusedWaitsForTheNextCommitAndReceivesFirst() {
    GitPreferences startOnly = preferences(Rhythm.AUTO, Rhythm.AUTO, 0);
    Known known = new Known().toSend(1).sent(1, Result.FAILED);
    assertEquals(Set.of(), due(known, 15.9, startOnly));
    assertEquals(Set.of(RECEIVE, SEND), due(known, 16, startOnly));
    assertEquals(
        List.of(RECEIVE, SEND), List.copyOf(due(known, 16, startOnly)), "in the order of the work");
    assertEquals(
        Set.of(SEND), due(known, 16, preferences(true, Rhythm.AUTO, Rhythm.AUTO, 0, false, true)));
    known.committed(4, Result.OK);
    assertEquals(Set.of(RECEIVE, SEND), due(known, 4, startOnly));
    assertEquals(Set.of(SEND), due(known.received(4, Result.OK), 4, startOnly));
  }

  // Receives.

  @Test
  void theStartReceives() {
    assertEquals(Set.of(RECEIVE), VersionRhythm.due(State.AT_START, START, AUTO));
    assertEquals(
        Set.of(RECEIVE),
        VersionRhythm.due(State.AT_START, START, preferences(Rhythm.AUTO, Rhythm.AUTO, 0)));
  }

  /** That holds at a focus as well, which is only a moment to ask. */
  @ParameterizedTest
  @EnumSource(names = {"OK", "FAILED"})
  void aReceiveIsDueAfterItsPeriod(Result last) {
    Known known = new Known().received(2, last);
    assertEquals(Set.of(), due(known, 16.9));
    assertEquals(Set.of(RECEIVE), due(known, 17));
    assertEquals(Set.of(RECEIVE), due(known, 600));
    assertEquals(Set.of(), due(known, 600, preferences(Rhythm.AUTO, Rhythm.AUTO, 0)));
  }

  // What stops exchanges.

  @Test
  void aConflictHoldsTheExchangesAndNotTheCommits() {
    Known known = new Known().toSend(1).received(1, Result.CONFLICT).changed(2);
    assertEquals(Set.of(COMMIT), due(known, 600));
    assertEquals(Set.of(), due(known.committed(600, Result.OK), 600));
    assertEquals(Set.of(), due(known.quitting(), 600));
    known.quitting = false;
    assertEquals(Set.of(RECEIVE, SEND), due(known.choiceMade(), 600));
  }

  @Test
  void theWaitGrowsWithEachFailureOfTheNetworkAndEndsWithASuccess() {
    Known known = new Known().toSend(1);
    double now = 1;
    for (int wait : new int[] {1, 2, 5, 15, 15, 15}) {
      known.received(now, Result.NO_NETWORK);
      assertEquals(Set.of(), due(known, now));
      assertEquals(Set.of(), due(known, now + wait - 0.1), "wait " + wait);
      assertEquals(Duration.ofMinutes(wait), next(known, now));
      now += wait;
      assertEquals(Set.of(RECEIVE, SEND), due(known, now), "wait " + wait);
    }
    // A commit does not make the network come back.
    known.sent(now, Result.NO_NETWORK).changed(now - 9).committed(now, Result.OK);
    assertEquals(Set.of(), due(known, now + 1));
    known.received(now, Result.OK);
    assertEquals(Set.of(SEND), due(known, now));
    assertEquals(Set.of(), due(known.sent(now, Result.OK), now));
  }

  @Test
  void aStartWithoutNetworkIsTriedAgainWhateverThePeriod() {
    GitPreferences startOnly = preferences(Rhythm.AUTO, Rhythm.AUTO, 0);
    Known known = new Known().received(0, Result.NO_NETWORK);
    assertEquals(Set.of(), due(known, 0.9, startOnly));
    assertEquals(Set.of(RECEIVE), due(known, 1, startOnly));
  }

  // The keys.

  @Test
  void withManualNothingIsEverDue() {
    Random random = new Random(20260304);
    GitPreferences manual = preferences(Rhythm.MANUAL, Rhythm.MANUAL, 5);
    GitPreferences off = preferences(false, Rhythm.AUTO, Rhythm.AUTO, 5, true, true);
    for (int i = 0; i < 5000; i++) {
      State state = any(random);
      Instant now = at(random.nextInt(60));
      assertEquals(Set.of(), VersionRhythm.due(state, now, manual));
      assertEquals(Set.of(), VersionRhythm.due(state, now, off));
      assertEquals(Duration.ofMinutes(15), VersionRhythm.nextCheck(state, now, manual));
    }
  }

  @Test
  void eachKeyLeavesOutItsPart() {
    Known known = new Known().changed(1).toSend(1);
    assertEquals(Set.of(COMMIT, RECEIVE, SEND), due(known, 20));
    assertEquals(
        Set.of(RECEIVE, SEND), due(known, 20, preferences(Rhythm.MANUAL, Rhythm.AUTO, 15)));
    assertEquals(Set.of(COMMIT), due(known, 20, preferences(Rhythm.AUTO, Rhythm.MANUAL, 15)));
    assertEquals(
        Set.of(COMMIT, SEND),
        due(known, 20, preferences(true, Rhythm.AUTO, Rhythm.AUTO, 15, false, true)));
    assertEquals(
        Set.of(COMMIT, RECEIVE),
        due(known, 20, preferences(true, Rhythm.AUTO, Rhythm.AUTO, 15, true, false)));
  }

  // The clock.

  @Test
  void aClockThatWasPutBackHoldsNothing() {
    Known known = new Known().received(60, Result.NO_NETWORK).committed(60, Result.OK).changed(2);
    assertEquals(Set.of(COMMIT, RECEIVE, SEND), due(known, 7));
  }

  @Test
  void aNegativeCountIsRefused() {
    assertThrows(IllegalArgumentException.class, () -> new Known().toSend(-1).state());
  }

  @Test
  void theNextCheckIsWhenSomethingBecomesDue() {
    assertEquals(Duration.ofMinutes(4), next(new Known().changed(3), 4));
    assertEquals(Duration.ZERO, next(new Known().changed(3), 8));
    assertEquals(Duration.ofMinutes(15), next(new Known(), 0));
    assertEquals(Duration.ofMinutes(3), next(new Known(), 12));

    Random random = new Random(42);
    int waits = 0;
    for (int i = 0; i < 3000; i++) {
      State state = any(random);
      Instant now = at(random.nextInt(60));
      Duration next = VersionRhythm.nextCheck(state, now, AUTO);
      assertFalse(next.isNegative());
      for (int second = 0; second < next.toSeconds(); second += 5) {
        assertEquals(Set.of(), VersionRhythm.due(state, now.plusSeconds(second), AUTO));
      }
      if (next.compareTo(Duration.ofMinutes(15)) < 0) {
        assertFalse(VersionRhythm.due(state, now.plus(next), AUTO).isEmpty());
        waits += next.isZero() ? 0 : 1;
      }
    }
    assertTrue(waits > 100, "waits: " + waits);
  }

  private static State any(Random random) {
    return new State(
        maybe(random).map(Attempt::at),
        random.nextBoolean(),
        maybe(random),
        random.nextInt(3),
        maybe(random),
        maybe(random),
        random.nextInt(6),
        random.nextInt(4) == 0,
        random.nextInt(4) == 0);
  }

  private static Optional<Attempt> maybe(Random random) {
    Result[] results = Result.values();
    return random.nextInt(4) == 0
        ? Optional.empty()
        : Optional.of(new Attempt(at(random.nextInt(60)), results[random.nextInt(4)]));
  }

  /** Runs what is due every ten seconds of a day, as a session does. */
  @Test
  void aDayHasOneCommitForEachPauseAndOneSendForEachCommit() {
    Known known = new Known();
    known.receive = Optional.empty();
    List<Double> commits = new ArrayList<>();
    int sends = 0;
    int receives = 0;
    // Three changes in a row, one alone, and one while there is no network.
    List<Double> changes = List.of(10.0, 12.0, 14.5, 100.0, 300.0);
    for (int step = 0; step < 24 * 60 * 6; step++) {
      double now = step / 6.0;
      changes.stream().filter(change -> Math.abs(change - now) < 0.01).forEach(known::changed);
      Result network = now >= 290 && now < 400 ? Result.NO_NETWORK : Result.OK;
      for (Due due : due(known, now)) {
        switch (due) {
          case COMMIT -> {
            known.committed(now, Result.OK);
            commits.add(now);
          }
          case RECEIVE -> {
            known.received(now, network);
            receives++;
          }
          case SEND -> {
            known.sent(now, network);
            sends += network == Result.OK ? 1 : 0;
          }
        }
      }
    }
    assertEquals(List.of(19.5, 105.0, 305.0), commits);
    assertEquals(3, sends);
    assertTrue(receives > 90 && receives < 115, "receives: " + receives);
  }
}
