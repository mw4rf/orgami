package orgami.engine.git;

/** A commit that changed a file, and what it did to it. */
public record FileVersion(Commit commit, Change change) {
  /** The path that the file had in this commit, or just before it if the commit deleted it. */
  public String path() {
    return change.path();
  }

  /** Whether the commit has the file: false if it deleted it. */
  public boolean exists() {
    return change.kind() != Change.Kind.DELETED;
  }
}
