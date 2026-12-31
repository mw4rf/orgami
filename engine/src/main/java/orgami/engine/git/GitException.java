package orgami.engine.git;

import java.util.Objects;

/**
 * Says why there is no answer of git. An exit code that tells of a failure is an answer, not such
 * an exception.
 */
public final class GitException extends Exception {
  private static final long serialVersionUID = 1L;

  /** Why there is no answer. */
  public enum Kind {
    /** The program is not there, or cannot be started. */
    GIT_NOT_FOUND,
    /** Git took longer than the caller allowed and was ended. */
    TIMEOUT,
    /** The thread was interrupted and git was ended. The thread is no longer interrupted. */
    INTERRUPTED,
    /** The answer is too long, or has another form than expected. */
    UNREADABLE_ANSWER
  }

  private final Kind kind;

  public GitException(Kind kind) {
    super(kind.name(), null, false, false);
    this.kind = Objects.requireNonNull(kind);
  }

  public Kind kind() {
    return kind;
  }
}
