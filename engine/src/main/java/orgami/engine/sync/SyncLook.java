package orgami.engine.sync;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Where a repository is, as this machine knows it: the remote is not asked.
 *
 * @param failure why nothing can be committed, if so; nothing else is known then
 * @param noExchange why nothing can be received or sent, if so: {@link SyncFailure#NO_REMOTE},
 *     {@link SyncFailure#NO_UPSTREAM} or {@link SyncFailure#FORCED_PUSH_CONFIGURED}
 * @param changed how many files of the workspace are not as in the last commit
 * @param toSend how many commits the remote does not have, as far as is known
 * @param toReceive how many commits were fetched and not merged
 * @param head the last commit; none before the first one
 * @param headTime when it was made, to the second; none if git does not say it
 * @param upstream the commit that the remote had last
 */
public record SyncLook(
    Optional<SyncFailure> failure,
    Optional<SyncFailure> noExchange,
    int changed,
    int toSend,
    int toReceive,
    Optional<String> head,
    Optional<Instant> headTime,
    Optional<String> upstream) {
  public SyncLook {
    Objects.requireNonNull(failure);
    Objects.requireNonNull(noExchange);
    Objects.requireNonNull(head);
    Objects.requireNonNull(headTime);
    Objects.requireNonNull(upstream);
  }

  /** Of a repository that nobody could look at. */
  public static SyncLook failed(SyncFailure failure) {
    return new SyncLook(
        Optional.of(failure),
        Optional.empty(),
        0,
        0,
        0,
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  /** Whether the two sides are still those that a choice was asked for. */
  public boolean isAt(NeedsChoice.Sides sides) {
    return head.equals(Optional.of(sides.head())) && upstream.equals(Optional.of(sides.upstream()));
  }
}
