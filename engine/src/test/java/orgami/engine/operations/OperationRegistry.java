package orgami.engine.operations;

import static java.util.Map.entry;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.settings.OrgFile;

/**
 * What the tests know of the operations. Whoever writes one adds it here, one line in each list,
 * and every test of this package then runs on it.
 */
final class OperationRegistry {
  private OperationRegistry() {}

  /** Makes the operation that does what a command of Emacs does, called as in a step. */
  interface Translation {
    /**
     * @param entry the place of the target in {@code allEntries}; -1 for the file
     */
    Operation of(Step step, OrgFile file, int entry);
  }

  /** Makes an operation with any arguments, for the property tests. */
  interface Sample {
    Operation of(Random random, OrgFile file, int entry);
  }

  /** The operations of plan/FIDELITY.md of which every case is replayed. */
  static final Set<String> IMPLEMENTED = Set.of();

  /** The commands of Emacs that the cases call. */
  static final Map<String, Translation> COMMANDS = Map.of();

  static final List<Sample> SAMPLES = List.of();

  /** Cases of an implemented operation that are not replayed, with the reason. */
  static final Map<String, String> NOT_REPLAYED = Map.of();

  /**
   * Cases in which Emacs writes, then fails, and which are not a deviation: the operation that
   * replays one has to settle what orgami does.
   */
  static final List<String> WRITTEN_BEFORE_FAILURE = List.of();

  /**
   * The cases in which orgami does not do what Emacs does (plan/FIDELITY.md, "Where orgami does not
   * follow Emacs"), with its own result instead of {@code expected.org}.
   */
  static final Map<String, Deviation> DEVIATIONS =
      Map.ofEntries(
          entry("schedule-remove-body", Deviation.later()),
          entry("deadline-remove-body", Deviation.later()),
          entry("schedule-change-text-between", Deviation.later()),
          entry("todo-hostile-logbook-in-block", Deviation.later()),
          entry("todo-hostile-logbook-unclosed", Deviation.later()),
          entry("note-drawer-like-line", Deviation.later()),
          entry("repeat-hour-without-time", Deviation.later()),
          entry("repeat-many-steps-refused", Deviation.later()));

  /**
   * What orgami does instead.
   *
   * @param texts the result by profile; a profile that is absent has that of Emacs
   * @param refusal the reason, if it refuses
   * @param written whether the operation of the case exists
   */
  record Deviation(Map<String, String> texts, Optional<Refusal> refusal, boolean written) {
    static Deviation later() {
      return new Deviation(Map.of(), Optional.empty(), false);
    }

    static Deviation writes(String profile, String text) {
      return new Deviation(Map.of(profile, text), Optional.empty(), true);
    }

    static Deviation refuses(Refusal reason) {
      return new Deviation(Map.of(), Optional.of(reason), true);
    }
  }
}
