package orgami.app.session;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.sync.SyncFailure;

/**
 * Where the versions of a folder stand between two runs of git, as far as this machine knows.
 *
 * @param changed how many files wait for the next version
 * @param toSend how many commits the remote does not have
 * @param toReceive how many of its commits are not merged here
 * @param trouble what only the user can settle, if there is something: of {@link Kind#NOT_READY}
 *     always, of the others when the remote refuses what is sent
 * @param lastExchange when the remote answered last, since orgami has started
 * @param refused why nothing runs, for {@link Kind#REFUSED} only
 */
public record Standing(
    Kind kind,
    int changed,
    int toSend,
    int toReceive,
    Optional<SyncFailure> trouble,
    Optional<Instant> lastExchange,
    Optional<SyncRecord.Reason> refused) {
  /** The one thing to say, the first that holds. */
  public enum Kind {
    /** Nobody has looked: versions are made and exchanged by a command only, or not yet. */
    UNKNOWN,
    /** The preferences let nothing run. */
    REFUSED,
    /** Both sides changed the same note. */
    NEEDS_CHOICE,
    /** Git cannot do its work before the user has settled something. */
    NOT_READY,
    /** There is no remote: versions are made here and go nowhere. */
    HERE_ONLY,
    /** The remote was not reached the last time. */
    NO_NETWORK,
    TO_RECEIVE,
    TO_SEND,
    UP_TO_DATE
  }

  public static final Standing UNKNOWN = of(Kind.UNKNOWN);

  public Standing {
    Objects.requireNonNull(kind);
    Objects.requireNonNull(trouble);
    Objects.requireNonNull(lastExchange);
    Objects.requireNonNull(refused);
  }

  /** One with nothing else to say. */
  public static Standing of(Kind kind) {
    return new Standing(kind, 0, 0, 0, Optional.empty(), Optional.empty(), Optional.empty());
  }

  static Standing refused(SyncRecord.Reason reason) {
    return new Standing(
        Kind.REFUSED, 0, 0, 0, Optional.empty(), Optional.empty(), Optional.of(reason));
  }
}
