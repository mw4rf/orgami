package orgami.engine.git;

import java.util.Optional;

/**
 * What became of one file between two states of the repository.
 *
 * @param path relative to the top, with {@code /}; of a deleted file, the path it had
 * @param formerPath the path before a rename; empty for every other kind
 */
public record Change(Kind kind, String path, Optional<String> formerPath) {
  /** What became of the file. */
  public enum Kind {
    ADDED,
    /** Another content, or another type. */
    MODIFIED,
    DELETED,
    /** Another path, and perhaps another content too. */
    RENAMED
  }

  public Change {
    if (formerPath.isPresent() != (kind == Kind.RENAMED)) {
      throw new IllegalArgumentException("a rename, and only a rename, has a former path");
    }
  }

  static Change of(Kind kind, String path) {
    return new Change(kind, path, Optional.empty());
  }

  /** Without the paths. */
  @Override
  public String toString() {
    return "Change[" + kind + "]";
  }
}
