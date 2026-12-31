package orgami.engine.git;

import java.util.Optional;

/**
 * A commit that changed a file, and what it did to it.
 *
 * @param blob the identifier of the bytes that the commit has of the file, those after the change,
 *     as {@link Repository#blobId} says it; empty if the commit deleted the file, or has another
 *     repository in its place
 */
public record FileVersion(Commit commit, Change change, Optional<String> blob) {
  /** The path that the file had in this commit, or just before it if the commit deleted it. */
  public String path() {
    return change.path();
  }

  /** Whether the commit has the file: false if it deleted it. */
  public boolean exists() {
    return change.kind() != Change.Kind.DELETED;
  }
}
