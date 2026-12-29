package orgami.app.write;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import orgami.store.Preview;
import orgami.store.Refusal;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/** What became of a {@link Change}. It is delivered after the state of the session that has it. */
public sealed interface Outcome {
  /** Returns whether the changes that were asked for with this one may go on. */
  boolean goesOn();

  /** Returns whether the change was refused, and so nothing was written, for certain. */
  default boolean isRefusal() {
    return switch (this) {
      case Finished finished ->
          switch (finished.result()) {
            case WriteResult.Refused _,
                WriteResult.ChangedOnDisk _,
                WriteResult.RecoveryPending _ ->
                true;
            case WriteResult.Written _,
                WriteResult.NoChange _,
                WriteResult.ReplacedNotConfirmed _ ->
                false;
          };
      case Rehearsed _ -> !goesOn();
      case Blocked _ -> true;
      case GivenUp _ -> false;
    };
  }

  /**
   * The coordinator has answered.
   *
   * @param operation its name, {@code undo} for an undo or a redo
   * @param file the file it was for
   * @param overriding the same request, to be written against the advice of the policy; empty if
   *     something else is in the way
   */
  record Finished(
      String operation, Path file, WriteResult result, Optional<WriteRequest> overriding)
      implements Outcome {
    static Finished of(String operation, Path file, WriteResult result, WriteRequest request) {
      boolean byPolicy =
          result instanceof WriteResult.Refused(List<Refusal> reasons)
              && reasons.stream().allMatch(Refusal.ByPolicy.class::isInstance);
      return new Finished(
          operation,
          file,
          result,
          byPolicy ? Optional.of(request.overridingPolicy()) : Optional.empty());
    }

    @Override
    public boolean goesOn() {
      return result instanceof WriteResult.Written || result instanceof WriteResult.NoChange;
    }
  }

  /** The preferences want no write: this is what the change would do. */
  record Rehearsed(String operation, Path file, Preview preview) implements Outcome {
    @Override
    public boolean goesOn() {
      return !(preview instanceof Preview.Refused);
    }
  }

  /** The change was not even tried. */
  record Blocked(Path file, Obstacle obstacle) implements Outcome {
    @Override
    public boolean goesOn() {
      return false;
    }
  }

  /**
   * The user gave the change up when asked something.
   *
   * @param goesOn whether that was for this entry only
   */
  record GivenUp(boolean goesOn) implements Outcome {}

  /** What keeps the application from writing at all. */
  enum Obstacle {
    /** The preferences have an error: without them there is no telling how to write. */
    INVALID_PREFERENCES,
    /** An undo in a dry run. */
    DRY_RUN,
    /** The folder was closed, or another one was opened since. */
    CLOSED,
    /** Git works on the files. */
    SYNCHRONISING
  }
}
