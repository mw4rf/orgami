package orgami.engine.sync;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import orgami.store.GitIndexLock;

/**
 * What a synchronisation did. Whatever it says, the files on disk are what counts: the caller lets
 * the store look again after every run.
 *
 * @param steps in order, without those that the request leaves out; the last one is the failure, if
 *     there is one
 * @param changedFiles the files of the workspace that the pull changed, created or removed, named
 *     as the workspace names them; also set when the pull failed, a conflict for example
 * @param otherChangedFiles how many files outside the workspace the pull changed
 * @param conflictedFiles every file in conflict, in the workspace or not
 * @param leftAlone how many changed files of the repository were not committed because they do not
 *     belong to the workspace
 * @param lock what became of the {@code index.lock} that git left when orgami ended it; empty if
 *     there was none, or if it was no business of orgami (DEC-042)
 * @param inPart whether the pull or the push was not wanted, so that the two sides may differ
 */
public record SyncResult(
    List<StepResult> steps,
    List<Path> changedFiles,
    int otherChangedFiles,
    List<Path> conflictedFiles,
    int leftAlone,
    Optional<GitIndexLock.Removal> lock,
    boolean inPart) {
  /** The result of a synchronisation that has every step. */
  public SyncResult(
      List<StepResult> steps,
      List<Path> changedFiles,
      int otherChangedFiles,
      List<Path> conflictedFiles,
      int leftAlone,
      Optional<GitIndexLock.Removal> lock) {
    this(steps, changedFiles, otherChangedFiles, conflictedFiles, leftAlone, lock, false);
  }

  public SyncResult {
    steps = List.copyOf(steps);
    changedFiles = List.copyOf(changedFiles);
    conflictedFiles = List.copyOf(conflictedFiles);
  }

  /** The sequence as a whole. */
  public enum Outcome {
    /** Both sides already were the same, as far as the steps that were wanted can tell. */
    NOTHING_TO_DO,
    /** Something was pulled, committed or pushed, and each step that was wanted is done. */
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
