package orgami.engine.sync;

import java.util.List;
import java.util.OptionalInt;
import orgami.engine.git.GitException;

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

  /** Git gave no answer. */
  GitFailure(GitException exception) {
    this(
        switch (exception.kind()) {
          case GIT_NOT_FOUND -> SyncFailure.GIT_NOT_FOUND;
          case TIMEOUT -> SyncFailure.TIMEOUT;
          case INTERRUPTED -> SyncFailure.INTERRUPTED;
          case UNREADABLE_ANSWER -> SyncFailure.UNREADABLE_ANSWER;
        });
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
