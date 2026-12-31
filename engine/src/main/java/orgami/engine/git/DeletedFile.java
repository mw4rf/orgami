package orgami.engine.git;

/**
 * A file that a commit deleted. It may be there again since.
 *
 * @param path relative to the top, with {@code /}
 * @param before the commit before, the last one that had the file
 */
public record DeletedFile(Commit commit, String path, String before) {
  /** Without the path. */
  @Override
  public String toString() {
    return "DeletedFile[" + commit + "]";
  }
}
