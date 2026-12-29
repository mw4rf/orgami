package orgami.store;

import java.util.List;

/**
 * Says why a file was not written in codes, for the log and for a report of the user. What a reason
 * tells besides, such as a path or who holds the file, is left out.
 */
public final class RefusalCodes {
  private RefusalCodes() {}

  /** Describes one reason. */
  public static LogValue of(Refusal reason) {
    return switch (reason) {
      case Refusal.Plain plain -> LogValue.code(plain);
      case Refusal.ReadOnlyFile(ReadOnlyReason why) -> LogValue.words(kind(reason), kind(why));
      case Refusal.WouldBeReadOnly(ReadOnlyReason why) -> LogValue.words(kind(reason), kind(why));
      case Refusal.EntryNotResolved(var failure) ->
          LogValue.words(kind(reason), LogValue.code(failure));
      case Refusal.ByOperation(String key) -> LogValue.key(key);
      case Refusal.ByPolicy(List<WritePolicy.Reason> why) ->
          LogValue.words(kind(reason), keys(why));
      case Refusal.PlanDoesNotFit(var defect) ->
          LogValue.words(
              kind(reason),
              LogValue.code(defect.kind()),
              LogValue.number(defect.edit()),
              LogValue.number(defect.offset()));
      case Refusal.ByGate(GateFailure failure) ->
          LogValue.words(
              LogValue.code(failure.check()),
              LogValue.code(failure.reason()),
              LogValue.number(failure.offset()));
      case Refusal.WorkspaceReadOnly(Refusal.Part part, _) ->
          LogValue.words(kind(reason), LogValue.code(part));
      case Refusal.OtherInstance _ -> kind(reason);
      case Refusal.WriteFailed(Refusal.Step step, _, _) ->
          LogValue.words(kind(reason), LogValue.code(step));
      case Refusal.Defect(String exception) -> LogValue.key(exception);
    };
  }

  /**
   * The keys of what a policy says; not the details, which may name the person who holds a file.
   */
  static LogValue keys(List<WritePolicy.Reason> reasons) {
    return LogValue.list(reasons.stream().map(reason -> LogValue.key(reason.key())).toList());
  }

  /** Records of a sealed interface: their simple names tell them apart. */
  private static LogValue kind(Object reason) {
    return LogValue.key(reason.getClass().getSimpleName());
  }
}
