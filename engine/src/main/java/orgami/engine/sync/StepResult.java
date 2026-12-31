package orgami.engine.sync;

import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

/** How a step of a synchronisation ended. */
public sealed interface StepResult {
  SyncStep step();

  /**
   * The step did something.
   *
   * @param count for {@code STATUS}, {@code ADD} and {@code COMMIT} the files of the workspace that
   *     are changed, added and committed; for {@code FETCH} the commits that were not here; for
   *     {@code REHEARSE} and {@code MERGE} all the files that the merge would change and has
   *     changed; for {@code PUSH} the references of the remote that moved. 0 for a commit that only
   *     marks a version
   */
  record Done(SyncStep step, int count) implements StepResult {
    public Done {
      Objects.requireNonNull(step);
    }
  }

  /** There was nothing to do. */
  record NothingToDo(SyncStep step) implements StepResult {
    public NothingToDo {
      Objects.requireNonNull(step);
    }
  }

  /**
   * The step failed, and no other one was tried.
   *
   * @param reason with what the user has to do
   * @param exitCode of git, if it ran and ended by itself
   * @param messages lines of git itself, in English; without output of hooks, credentials or file
   *     content; possibly none
   */
  record Failed(SyncStep step, SyncFailure reason, OptionalInt exitCode, List<String> messages)
      implements StepResult {
    public Failed {
      Objects.requireNonNull(step);
      Objects.requireNonNull(reason);
      Objects.requireNonNull(exitCode);
      messages = List.copyOf(messages);
    }
  }
}
