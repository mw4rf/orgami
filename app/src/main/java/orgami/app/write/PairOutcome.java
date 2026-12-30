package orgami.app.write;

import java.util.Optional;
import java.util.UUID;
import orgami.engine.write.OperationRequests.Pair;

/**
 * What became of two changes of two files that go together, when the listener of the {@link Writer}
 * was not told everything.
 */
public sealed interface PairOutcome {
  /** Both were made, or rehearsed: the listener was told of each. */
  record Made() implements PairOutcome {}

  /**
   * Nothing was written, or both and the second one is not certain: the listener was then told of
   * the first.
   *
   * @param cause what became of the one that was in the way, or that is not certain
   * @param overriding both, to be written against the advice of the policy; empty if something else
   *     is in the way
   */
  record NotMade(Outcome cause, Optional<Pair> overriding) implements PairOutcome {}

  /**
   * Only the first was written, or not even that is certain.
   *
   * @param pair what it is called among the cases that wait for the word of the user
   * @param second empty if it was not tried, as the first is not certain to last
   */
  record HalfMade(UUID pair, Outcome.Finished first, Optional<Outcome.Finished> second)
      implements PairOutcome {}
}
