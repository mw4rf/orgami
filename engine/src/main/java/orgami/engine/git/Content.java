package orgami.engine.git;

/** The bytes of a file in a commit. */
public sealed interface Content {
  /**
   * @param bytes as the repository has them; not copied, the caller's own
   */
  record Found(byte[] bytes) implements Content {
    @Override
    public String toString() {
      return "Found[" + bytes.length + "]";
    }
  }

  /**
   * More than {@link Repository#MAX_CONTENT} bytes.
   *
   * @param size in bytes
   */
  record TooLarge(long size) implements Content {}

  /** The commit has no file of this path, or there is no such commit. */
  record Absent() implements Content {}
}
