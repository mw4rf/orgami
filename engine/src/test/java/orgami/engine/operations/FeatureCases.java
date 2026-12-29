package orgami.engine.operations;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.settings.OrgFile;

/**
 * What the tests know of one operation of plan/FIDELITY.md. Whoever writes the operation writes one
 * of these and adds it to {@link OperationRegistry}; every test of this package then runs on it,
 * and every oracle case of the operation is replayed.
 */
interface FeatureCases {
  /** Returns the number of the operation, such as {@code F01}. */
  String feature();

  /**
   * Returns what the commands of Emacs are here. A command is translated by one feature only; the
   * cases of the others use that translation too.
   */
  default Map<String, Translation> commands() {
    return Map.of();
  }

  /** Returns ways to make the operation, for the property tests. */
  default List<Sample> samples() {
    return List.of();
  }

  /**
   * Returns the cases in which orgami does not do what Emacs does (plan/FIDELITY.md, "Where orgami
   * does not follow Emacs"), with its own result instead of {@code expected.org}.
   */
  default Map<String, Deviation> deviations() {
    return Map.of();
  }

  /** Returns the cases that are not replayed, with the reason. */
  default Map<String, String> notReplayed() {
    return Map.of();
  }

  /**
   * Returns the cases in which Emacs writes, then fails, and orgami refuses with the text that
   * Emacs left: those that are not a deviation.
   */
  default List<String> writtenBeforeFailure() {
    return List.of();
  }

  /** Makes the operation that does what a command of Emacs does, called as in a step. */
  interface Translation {
    /**
     * @param entry the place of the target in {@code allEntries}; -1 for the file
     */
    Operation of(Step step, OrgFile file, int entry);
  }

  /** Makes an operation with any arguments, wrong ones included. */
  interface Sample {
    Operation of(Random random, OrgFile file, int entry);
  }

  /**
   * What orgami does instead.
   *
   * @param texts the result by profile; a profile that is absent has that of Emacs
   * @param refusal the reason, if it refuses
   * @param written whether the operation of the case exists
   */
  record Deviation(Map<String, String> texts, Optional<Refusal> refusal, boolean written) {
    /** Only for {@link PendingCases}. */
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
