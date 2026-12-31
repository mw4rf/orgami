package orgami.app.session;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;

/**
 * A synchronisation, or a part of one, and what became of it. It is kept in memory only.
 *
 * @param time when it was asked for, or began by itself
 * @param durations of the steps that began
 */
public record SyncRecord(Instant time, Map<SyncStep, Duration> durations, End end, Kind kind) {
  /** Why it ran. */
  public enum Kind {
    /** The user has asked for it. */
    ASKED,
    /** The same, in a repository without a remote: only a version was made. */
    ASKED_WITHOUT_REMOTE,
    /** The user has marked a version: only a commit was made. The sheet of the name tells. */
    MARKED,
    /** It was due. */
    BY_ITSELF
  }

  /** One that the user has asked for. */
  public SyncRecord(Instant time, Map<SyncStep, Duration> durations, End end) {
    this(time, durations, end, Kind.ASKED);
  }

  public SyncRecord {
    Objects.requireNonNull(kind);
    Objects.requireNonNull(time);
    Objects.requireNonNull(end);
    durations = Map.copyOf(durations);
  }

  /** How it ended. */
  public sealed interface End {}

  /** Git was asked. */
  public record Ran(SyncResult result) implements End {}

  /** Git was never started. */
  public record NotStarted(Reason reason) implements End {}

  /** Why git was not started. */
  public enum Reason {
    /** The preferences want nothing to be written: a synchronisation would commit and push. */
    DRY_RUN,
    /** The preferences have an error, so what they say of git may not be what the user wants. */
    INVALID_PREFERENCES,
    /** {@code git.repository} is no absolute path. */
    RELATIVE_PATH,
    /** The log of the application says more. */
    DEFECT
  }

  /** Whether the two sides are the same now, as far as is known. */
  public boolean isGood() {
    return end instanceof Ran(SyncResult result) && result.outcome() != SyncResult.Outcome.FAILED;
  }

  /** Describes the kind only: the messages of git name files. */
  @Override
  public String toString() {
    return "SyncRecord[good=" + isGood() + "]";
  }
}
