package orgami.app.write;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import orgami.app.write.Outcome.Blocked;
import orgami.app.write.Outcome.Finished;
import orgami.app.write.Outcome.GivenUp;
import orgami.app.write.Outcome.Rehearsed;
import orgami.store.LogValue;
import orgami.store.Preview;
import orgami.store.Refusal;
import orgami.store.RefusalCodes;
import orgami.store.WriteResult;

/**
 * A change that was not made, or not for certain, in codes: neither the file nor any text.
 *
 * @param operation name of the operation; {@code ?} if there was none yet
 */
public record Incident(Instant time, LogValue operation, LogValue code) {
  /** What the coordinator answers besides a refusal. */
  private enum Kind {
    CHANGED_ON_DISK,
    REPLACED_NOT_CONFIRMED,
    RECOVERY_PENDING,
    NOT_TRIED,
    REHEARSAL_REFUSED
  }

  /** Describes an outcome; empty if all went as the user wanted. */
  static Optional<Incident> of(Instant time, Outcome outcome) {
    return switch (outcome) {
      case Finished finished ->
          code(finished.result())
              .map(code -> new Incident(time, LogValue.key(finished.operation()), code));
      case Rehearsed rehearsed ->
          rehearsed.preview() instanceof Preview.Refused(List<Refusal> reasons)
              ? Optional.of(
                  new Incident(
                      time,
                      LogValue.key(rehearsed.operation()),
                      LogValue.words(LogValue.code(Kind.REHEARSAL_REFUSED), codes(reasons))))
              : Optional.empty();
      case Blocked blocked ->
          Optional.of(
              new Incident(
                  time,
                  LogValue.key(""),
                  LogValue.words(
                      LogValue.code(Kind.NOT_TRIED), LogValue.code(blocked.obstacle()))));
      case GivenUp _ -> Optional.empty();
    };
  }

  private static Optional<LogValue> code(WriteResult result) {
    return switch (result) {
      case WriteResult.Written _, WriteResult.NoChange _ -> Optional.empty();
      case WriteResult.Refused(List<Refusal> reasons) -> Optional.of(codes(reasons));
      case WriteResult.ChangedOnDisk _ -> Optional.of(LogValue.code(Kind.CHANGED_ON_DISK));
      case WriteResult.ReplacedNotConfirmed open ->
          Optional.of(
              LogValue.words(
                  LogValue.code(Kind.REPLACED_NOT_CONFIRMED),
                  LogValue.code(open.step()),
                  LogValue.code(open.holds())));
      case WriteResult.RecoveryPending _ -> Optional.of(LogValue.code(Kind.RECOVERY_PENDING));
    };
  }

  private static LogValue codes(List<Refusal> reasons) {
    return LogValue.list(reasons.stream().map(RefusalCodes::of).toList());
  }
}
