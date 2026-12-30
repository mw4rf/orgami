package orgami.store;

import java.nio.file.Path;

/**
 * A call of {@link FileOps} that failed. The message holds the operation, the path and the reason,
 * never file content.
 */
final class FileOpsException extends Exception {
  private static final long serialVersionUID = 1L;

  /** The failures that callers tell apart. */
  enum Kind {
    NOT_FOUND,
    ALREADY_EXISTS,
    ACCESS_DENIED,
    /** Another program probably holds the file open, which on Windows forbids to replace it. */
    IN_USE,
    /** The two places of a rename are on two volumes: a file has to be copied. */
    OTHER_VOLUME,
    OTHER
  }

  private final Kind kind;

  FileOpsException(Kind kind, String operation, Path path, String reason, Throwable cause) {
    super(operation + " " + path + ": " + reason, cause);
    this.kind = kind;
  }

  FileOpsException(Kind kind, String operation, Path path, String reason) {
    this(kind, operation, path, reason, null);
  }

  Kind kind() {
    return kind;
  }
}
