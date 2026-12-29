package orgami.store;

import java.util.Optional;
import java.util.UUID;
import orgami.store.WriteResult.Written;

/**
 * How two changes that go together ended (DEC-029): the first adds a text to a file, the second
 * removes it from another. Whatever happens, the text is in one of them at least.
 */
public sealed interface PairResult {
  /** Both files were written. */
  record Done(Written first, Written second) implements PairResult {}

  /**
   * Neither file was written.
   *
   * @param cause which change was the obstacle
   * @param result how it ended, or would have
   */
  record NothingDone(Member cause, WriteResult result) implements PairResult {}

  /**
   * The first file was written, or may have been, and the second was not or may not have been: the
   * text may be in both. Reported at each start until {@link WriteCoordinator#settle} is called
   * with the identifier of the pair.
   *
   * @param second empty if it was not tried because the first is not certain to last
   */
  record HalfDone(UUID pair, WriteResult first, Optional<WriteResult> second)
      implements PairResult {}

  /** One of the two changes. */
  enum Member {
    FIRST,
    SECOND
  }
}
