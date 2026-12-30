package orgami.store;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Call;
import orgami.store.FaultyFileOps.Kind;

/**
 * The crash matrix of plan/TESTING.md §6. Runs a scenario once per way it can go wrong, and checks
 * an invariant on every state of the drive that results.
 *
 * <p>Enumerated: the run without fault; a stop of the program before each call, and in the middle
 * of each append; a failure of each call without effect, after its effect, and in the middle of an
 * append; and, after each failure, everything again on the calls the program still makes, its
 * clean-up included, up to the given number of failures in one run. For each of these runs, the
 * machine goes on, or loses power and leaves any state of {@link MemoryFileOps#afterPowerLoss}.
 *
 * <p>A scenario must make the same calls each time it meets the same faults.
 *
 * @param <R> what the scenario returns
 */
final class CrashMatrix<R> {
  /** The drive a run starts from: a new one each time. */
  interface Scene {
    MemoryFileOps create() throws FileOpsException;
  }

  /** What the program under test does, on a fresh scene each time. */
  interface Scenario<R> {
    R run(FileOps ops) throws FileOpsException;
  }

  /** What must be true of one state. May modify the drive: it gets one of its own. */
  interface Invariant<R> {
    void check(Run<R> run, MemoryFileOps drive, boolean powerLost) throws FileOpsException;
  }

  /**
   * One run of the scenario.
   *
   * @param faults what was injected, by index of call
   * @param calls every call made, the last one being the stop if there is no result
   * @param result what the scenario returned; empty if the program was stopped
   */
  record Run<R>(Map<Integer, Action> faults, List<Call> calls, Optional<R> result) {
    /** Tells whether this call had its effect, whatever it reported. */
    boolean tookEffect(Kind kind) {
      return calls.stream()
          .filter(call -> call.kind() == kind)
          .map(call -> faults.getOrDefault(call.index(), Action.PASS))
          .anyMatch(action -> action == Action.PASS || action == Action.FAIL_AFTER_EFFECT);
    }

    private String describe() {
      StringBuilder text = new StringBuilder(faults.isEmpty() ? "no fault" : "");
      faults.forEach((index, action) ->
          text.append(action)
              .append(" at call ")
              .append(index)
              .append(' ')
              .append(calls.get(index).kind())
              .append(' ')
              .append(calls.get(index).path())
              .append("; "));
      return text.toString();
    }
  }

  /**
   * How much was enumerated.
   *
   * @param runs all runs, the one without fault included
   * @param stopped the runs where the program was stopped
   * @param states the states checked, power losses included
   */
  record Counts(int runs, int stopped, int states) {}

  private final Scene scene;
  private final Scenario<R> scenario;
  private final Invariant<R> invariant;
  private final int maxFailures;
  private final boolean everyStop;
  private int runs;
  private int stopped;
  private int states;

  private CrashMatrix(
      Scene scene,
      Scenario<R> scenario,
      Invariant<R> invariant,
      int maxFailures,
      boolean everyStop) {
    this.scene = scene;
    this.scenario = scenario;
    this.invariant = invariant;
    this.maxFailures = maxFailures;
    this.everyStop = everyStop;
  }

  /** Enumerates everything; the first state that breaks the invariant ends it with its story. */
  static <R> Counts check(
      Scene scene, Scenario<R> scenario, Invariant<R> invariant, int maxFailures)
      throws FileOpsException {
    return check(new CrashMatrix<>(scene, scenario, invariant, maxFailures, true));
  }

  /**
   * The same for a long scenario, without the stops after a call that only asked: each leaves what
   * the stop before that call has left, on the drive and in what is still to be forced, and all
   * else is lost with the program.
   */
  static <R> Counts checkEachStateOnce(
      Scene scene, Scenario<R> scenario, Invariant<R> invariant, int maxFailures)
      throws FileOpsException {
    return check(new CrashMatrix<>(scene, scenario, invariant, maxFailures, false));
  }

  private static Counts check(CrashMatrix<?> matrix) throws FileOpsException {
    matrix.explore(new TreeMap<>(), 0);
    return new Counts(matrix.runs, matrix.stopped, matrix.states);
  }

  private void explore(Map<Integer, Action> faults, int from) throws FileOpsException {
    Run<R> run = run(faults);
    if (run.result().isEmpty()) {
      return;
    }
    for (Call call : run.calls().subList(from, run.calls().size())) {
      for (Action action : actionsFor(call.kind())) {
        if (action == Action.STOP_BEFORE
            && !everyStop
            && call.index() > from
            && !leavesATrace(run.calls().get(call.index() - 1).kind())) {
          continue;
        }
        if (action.stops() || faults.size() < maxFailures) {
          Map<Integer, Action> more = new TreeMap<>(faults);
          more.put(call.index(), action);
          explore(more, call.index() + 1);
        }
      }
    }
  }

  private static boolean leavesATrace(Kind kind) {
    return kind.mutates() || kind == Kind.FORCE || kind == Kind.FORCE_DIRECTORY;
  }

  private static List<Action> actionsFor(Kind kind) {
    List<Action> actions = new ArrayList<>(List.of(Action.STOP_BEFORE, Action.FAIL_WITHOUT_EFFECT));
    if (leavesATrace(kind)) {
      actions.add(Action.FAIL_AFTER_EFFECT);
    }
    if (kind == Kind.APPEND) {
      actions.add(Action.STOP_HALFWAY);
      actions.add(Action.FAIL_HALFWAY);
    }
    return actions;
  }

  private Run<R> run(Map<Integer, Action> faults) throws FileOpsException {
    MemoryFileOps drive = scene.create();
    FaultyFileOps ops =
        new FaultyFileOps(drive, call -> faults.getOrDefault(call.index(), Action.PASS));
    Optional<R> result;
    try {
      result = Optional.of(scenario.run(ops));
    } catch (FaultyFileOps.Stopped e) {
      result = Optional.empty();
      stopped++;
    }
    runs++;
    Run<R> run = new Run<>(Collections.unmodifiableMap(faults), ops.calls(), result);
    List<MemoryFileOps> survivors = drive.afterPowerLoss();
    check(run, drive, false);
    for (MemoryFileOps survivor : survivors) {
      check(run, survivor, true);
    }
    return run;
  }

  private void check(Run<R> run, MemoryFileOps drive, boolean powerLost) throws FileOpsException {
    states++;
    try {
      invariant.check(run, drive, powerLost);
    } catch (AssertionError | RuntimeException e) {
      String story = run.describe() + (powerLost ? ", then power loss" : "");
      throw new AssertionError(story + ": " + e.getMessage(), e);
    }
  }
}
