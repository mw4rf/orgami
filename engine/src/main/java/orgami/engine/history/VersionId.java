package orgami.engine.history;

import java.util.Objects;
import orgami.store.StoredBackup;

/**
 * Which version of a file: what {@link Timeline#text} finds its content by. Not kept across runs: a
 * backup may be gone by then. No {@code toString} shows a path.
 */
public sealed interface VersionId {
  /**
   * The file in a commit.
   *
   * @param id the whole identifier of the commit
   * @param path the path that the file had in it, as git has it, relative to the top
   */
  record Commit(String id, String path) implements VersionId {
    public Commit {
      Objects.requireNonNull(id);
      Objects.requireNonNull(path);
    }

    @Override
    public String toString() {
      return "Commit[" + id + "]";
    }
  }

  /** A content that was replaced by a write of orgami. */
  record Backup(StoredBackup stored) implements VersionId {
    public Backup {
      Objects.requireNonNull(stored);
    }

    @Override
    public String toString() {
      return "Backup[" + stored.time() + "]";
    }
  }

  /** The file as it was on the disk when the timeline looked at it. */
  record Now() implements VersionId {}
}
