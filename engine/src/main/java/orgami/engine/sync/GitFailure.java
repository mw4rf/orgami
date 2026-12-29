package orgami.engine.sync;

import java.util.List;
import java.util.OptionalInt;

/** Ends a step. It does not leave the package: see {@link StepResult.Failed}. */
final class GitFailure extends Exception {
  private static final long serialVersionUID = 1L;

  private final SyncFailure reason;
  private final transient OptionalInt exitCode;
  private final transient List<String> messages;

  GitFailure(SyncFailure reason, OptionalInt exitCode, List<String> messages) {
    super(reason.name(), null, false, false);
    this.reason = reason;
    this.exitCode = exitCode;
    this.messages = List.copyOf(messages);
  }

  GitFailure(SyncFailure reason) {
    this(reason, OptionalInt.empty(), List.of());
  }

  SyncFailure reason() {
    return reason;
  }

  OptionalInt exitCode() {
    return exitCode;
  }

  List<String> messages() {
    return messages;
  }
}
