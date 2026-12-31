package orgami.engine.sync;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import orgami.store.GitIndexLock;

/**
 * What a synchronisation, or a part of one, did. Whatever it says, the files on disk are what
 * counts: the caller lets the store look again after every run.
 *
 * @param steps in order, without those that the request leaves out; the last one is the failure, if
 *     there is one
 * @param changedFiles the files of the workspace that the merge changed, created or removed, named
 *     as the workspace names them; also set when the merge was cut short
 * @param otherChangedFiles how many files outside the workspace the merge changed
 * @param conflictedFiles the files that the failure is about, in the workspace or not: those that
 *     git has left in conflict, that need a choice, or whose choice is missing or refused
 * @param blockingFiles the files that stand in the way of the merge, in the workspace or not, as
 *     far as they are known
 * @param leftAlone how many changed files of the repository were not committed because they do not
 *     belong to the workspace
 * @param lock what became of the {@code index.lock} that git left when orgami ended it; empty if
 *     there was none, or if it was no business of orgami (DEC-042)
 * @param inPart whether not every step was wanted, so that the two sides may differ
 * @param needsChoice the versions of the files in conflict; there if the failure is {@link
 *     SyncFailure#NEEDS_CHOICE}
 * @param arrival between which commits the run has moved the files; empty if it received nothing,
 *     or if there was no commit here before
 */
public record SyncResult(
    List<StepResult> steps,
    List<Path> changedFiles,
    int otherChangedFiles,
    List<Path> conflictedFiles,
    List<Path> blockingFiles,
    int leftAlone,
    Optional<GitIndexLock.Removal> lock,
    boolean inPart,
    Optional<NeedsChoice> needsChoice,
    Optional<Arrival> arrival) {
  /**
   * What a run brought from the remote: what differs between the two commits is what the other
   * machines have changed, and nothing that this one has. Identifiers, and nothing of the files.
   *
   * @param before the commit that was checked out before the others came in; what this machine has
   *     committed itself is in it
   * @param after the one that was checked out then: the last one received, or the merge of both
   */
  public record Arrival(String before, String after) {}

  /** The result of a run that has moved no file to a commit of the remote. */
  public SyncResult(
      List<StepResult> steps,
      List<Path> changedFiles,
      int otherChangedFiles,
      List<Path> conflictedFiles,
      List<Path> blockingFiles,
      int leftAlone,
      Optional<GitIndexLock.Removal> lock,
      boolean inPart,
      Optional<NeedsChoice> needsChoice) {
    this(
        steps,
        changedFiles,
        otherChangedFiles,
        conflictedFiles,
        blockingFiles,
        leftAlone,
        lock,
        inPart,
        needsChoice,
        Optional.empty());
  }

  /** The result of a synchronisation that has every step and that no file has stopped. */
  public SyncResult(
      List<StepResult> steps,
      List<Path> changedFiles,
      int otherChangedFiles,
      List<Path> conflictedFiles,
      int leftAlone,
      Optional<GitIndexLock.Removal> lock) {
    this(
        steps,
        changedFiles,
        otherChangedFiles,
        conflictedFiles,
        List.of(),
        leftAlone,
        lock,
        false,
        Optional.empty());
  }

  public SyncResult {
    steps = List.copyOf(steps);
    changedFiles = List.copyOf(changedFiles);
    conflictedFiles = List.copyOf(conflictedFiles);
    blockingFiles = List.copyOf(blockingFiles);
  }

  /** The sequence as a whole. */
  public enum Outcome {
    /** Both sides already were the same, as far as the steps that were wanted can tell. */
    NOTHING_TO_DO,
    /** Something was merged, committed or pushed, and each step that was wanted is done. */
    SYNCHRONISED,
    /** A step failed; the ones before it did their work. */
    FAILED
  }

  public Outcome outcome() {
    if (failure().isPresent()) {
      return Outcome.FAILED;
    }
    boolean changed =
        steps.stream()
            .anyMatch(step -> step instanceof StepResult.Done && step.step() != SyncStep.STATUS);
    return changed ? Outcome.SYNCHRONISED : Outcome.NOTHING_TO_DO;
  }

  /** The step that failed. */
  public Optional<StepResult.Failed> failure() {
    return steps.stream()
        .filter(StepResult.Failed.class::isInstance)
        .map(StepResult.Failed.class::cast)
        .findFirst();
  }
}
