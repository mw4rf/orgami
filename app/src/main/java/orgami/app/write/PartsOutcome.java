package orgami.app.write;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** What became of the {@link Part}s of one command. */
public sealed interface PartsOutcome {
  /**
   * All of them were made, and are one step to undo. The listener of the {@link Writer} was told of
   * each write.
   */
  record Made(List<Outcome.Finished> writes) implements PartsOutcome {}

  /** The preferences want no write: this is what each part would do. */
  record Rehearsed(List<Outcome.Rehearsed> previews) implements PartsOutcome {}

  /**
   * Nothing was written.
   *
   * @param causes at least one
   * @param overridable whether the advice of the policy is all that is in the way
   */
  record NotMade(List<Outcome> causes, boolean overridable) implements PartsOutcome {}

  /**
   * Something was written, and not everything.
   *
   * @param writes what was
   * @param made how many entries they were for
   * @param entries how many there were; none is counted by an undo
   * @param left the files of the parts that were not made
   * @param undoable whether what was written is a step to undo, and no file was created
   * @param stopped what ended it; never {@link PairOutcome.Made}
   */
  record PartlyMade(
      List<Outcome.Finished> writes,
      int made,
      int entries,
      List<Path> left,
      boolean undoable,
      PairOutcome stopped)
      implements PartsOutcome {
    /** Returns the write that ended it. */
    public Outcome cause() {
      return switch (stopped) {
        case PairOutcome.NotMade(Outcome cause, _) -> cause;
        case PairOutcome.HalfMade(_, Outcome.Finished first, Optional<Outcome.Finished> second) ->
            second.orElse(first);
        case PairOutcome.Made _ -> throw new IllegalStateException("nothing ended it");
      };
    }

    /** Returns the files that were written and have nothing left to do. */
    public List<Path> done() {
      return writes.stream()
          .map(Outcome.Finished::file)
          .distinct()
          .filter(file -> !left.contains(file))
          .toList();
    }
  }
}
