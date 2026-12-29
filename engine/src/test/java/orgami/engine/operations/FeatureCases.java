package orgami.engine.operations;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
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

  /**
   * Returns what the commands are that act on another file than the one they are called in, on two
   * files, or that create one. As for {@link #commands}, one feature has each.
   */
  default Map<String, FilesTranslation> fileCommands() {
    return Map.of();
  }

  /**
   * Returns the variables of Org ({@code :variables} of a case) that the translations read. A case
   * with another one cannot be replayed as it was recorded, and must be in {@link #notReplayed}.
   */
  default Set<String> variables() {
    return Set.of();
  }

  /**
   * Returns whether a case may be replayed with one of its files written otherwise. Not if the
   * operation writes at the end of that file, where {@link Variant#MIXED} adds an entry.
   */
  default boolean varies(OperationCase one, String file, Variant variant) {
    return true;
  }

  /**
   * Returns whether a case may be replayed with neighbours. Not if what is put there would take
   * part in the change: text {@code INSIDE} an entry that moves, or entries {@code AFTER} the place
   * at the end of the file where the operation writes.
   */
  default boolean surrounds(OperationCase one, HostileNeighbours neighbours) {
    return true;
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

  /** Makes the changes that a command of Emacs makes, called as in a step. */
  interface FilesTranslation {
    /**
     * Returns one change, or two of different files that go together: the one that adds first, then
     * the one that removes (DEC-029). If one of them is not made, neither is.
     */
    List<FileChange> of(Step step, CaseFiles files);
  }

  /** Makes an operation with any arguments, wrong ones included. */
  interface Sample {
    Operation of(Random random, OrgFile file, int entry);
  }

  /**
   * What orgami does instead.
   *
   * @param texts the texts by profile, then by file; what is absent is as Emacs left it, or as it
   *     was before the first step if the last one writes nothing
   * @param refusal the reason, if it refuses
   * @param question what it asks, if it writes nothing before the answer
   * @param written whether the operation of the case exists
   */
  record Deviation(
      Map<String, Map<String, String>> texts,
      Optional<Refusal> refusal,
      Optional<Outcome.Question> question,
      boolean written) {
    Deviation(Map<String, Map<String, String>> texts, Optional<Refusal> refusal, boolean written) {
      this(texts, refusal, Optional.empty(), written);
    }

    /** Returns whether the last step writes nothing. */
    boolean writesNothing() {
      return refusal.isPresent() || question.isPresent();
    }

    /** Only for {@link PendingCases}. */
    static Deviation later() {
      return new Deviation(Map.of(), Optional.empty(), false);
    }

    static Deviation writes(String profile, String text) {
      return writes(profile, Map.of(OperationCase.INPUT, text));
    }

    static Deviation writes(String profile, Map<String, String> files) {
      return new Deviation(Map.of(profile, files), Optional.empty(), true);
    }

    static Deviation refuses(Refusal reason) {
      return new Deviation(Map.of(), Optional.of(reason), true);
    }

    static Deviation asks(Outcome.Question question) {
      return new Deviation(Map.of(), Optional.empty(), Optional.of(question), true);
    }
  }
}
