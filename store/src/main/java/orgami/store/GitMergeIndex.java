package orgami.store;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * An index that orgami has git make in the directory of git, beside that of the repository, for a
 * merge (DEC-050, point 8). Git never looks at it by itself: the two names are orgami's own. One is
 * for making a merged tree. The other has the tree that the working files are becoming, from before
 * the merge moves them until they are all in place: one that is still there at a later time tells
 * that a merge was cut short.
 *
 * <p>Only git writes them. Only they and their locks are deleted here.
 */
public final class GitMergeIndex {
  private static final String MAKING = "orgami-merge-index";
  private static final String TARGET = "orgami-merge-target";

  private final FileOps ops;
  private final Path file;

  private GitMergeIndex(FileOps ops, Path gitDirectory, String name) {
    this.ops = Objects.requireNonNull(ops);
    this.file = gitDirectory.resolve(name);
    if (!file.isAbsolute()) {
      throw new IllegalArgumentException("not an absolute path");
    }
  }

  /**
   * That for making a merged tree.
   *
   * @param gitDirectory as git names it, absolute
   */
  public static GitMergeIndex forMaking(Path gitDirectory) {
    return new GitMergeIndex(new RealFileOps(), gitDirectory, MAKING);
  }

  /**
   * That for the tree that the working files are becoming.
   *
   * @param gitDirectory as git names it, absolute
   */
  public static GitMergeIndex forTarget(Path gitDirectory) {
    return new GitMergeIndex(new RealFileOps(), gitDirectory, TARGET);
  }

  public Path file() {
    return file;
  }

  public boolean exists() {
    return Files.exists(file);
  }

  /**
   * Deletes it, and the lock that a git ended by force leaves beside it. To be called while no git
   * works on it.
   *
   * @return whether none of the two is there any more
   */
  public boolean remove() {
    boolean lock = remove(file.resolveSibling(file.getFileName() + ".lock"));
    return remove(file) && lock;
  }

  private boolean remove(Path one) {
    try {
      if (ops.stat(one).type() != FileStat.Type.FILE) {
        return false;
      }
      ops.delete(one);
      return true;
    } catch (FileOpsException e) {
      return e.kind() == FileOpsException.Kind.NOT_FOUND;
    }
  }
}
