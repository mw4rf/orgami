package orgami.store;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import orgami.store.FileStat.Type;

/**
 * Takes a folder to another volume, where no rename leads.
 *
 * <p>The whole is copied beside its new place under a name that only this transaction has, each
 * file flushed and compared with its original. One rename then makes the copy the folder in its new
 * place. The original gets such a name too, by another rename, and is removed under it. So at any
 * moment the folder is whole in one of the two places, or in both; never in none, and in neither is
 * a half of it. {@link #conclude} ends or takes back what a stop has left.
 */
final class FolderCopy {
  /** What became of a copy that was stopped. */
  enum Conclusion {
    /** The folder is where it was. */
    NOT_MADE,
    /** The folder is in its new place only. */
    MADE,
    /** It is in both, and they are not the same: nothing was removed. */
    IN_BOTH_PLACES,
    /** It is in neither: another program has taken it away. */
    GONE
  }

  /** No file of the user is ever read whole here: it may be a film. */
  private static final int CHUNK = 1 << 20;

  private final FileOps ops;
  private final Path from;
  private final Path to;

  /** The copy until it is whole. */
  private final Path copy;

  /** The original once the copy is in its place. */
  private final Path leftover;

  FolderCopy(FileOps ops, Path from, Path to, UUID transaction) {
    this.ops = ops;
    this.from = from;
    this.to = to;
    this.copy = TempFileName.nextTo(to, transaction);
    this.leftover = TempFileName.nextTo(from, transaction);
  }

  /** Makes the copy, under its passing name. */
  void prepare(FolderTree tree) throws FileOpsException {
    ops.createDirectory(copy);
    for (var entry : tree.entries().entrySet()) {
      Path original = from.resolve(entry.getKey());
      Path made = copy.resolve(entry.getKey());
      switch (entry.getValue().type()) {
        case DIRECTORY -> ops.createDirectory(made);
        case SYMBOLIC_LINK -> ops.createSymbolicLink(made, ops.readLink(original));
        case FILE -> copyFile(original, entry.getValue(), made);
        case OTHER -> throw other("copy", original, "neither a file nor a folder nor a link");
      }
    }
    // A directory that nobody may write in gets nothing any more.
    for (Path path : tree.inwardsFirst()) {
      FileStat stat = tree.entries().get(path);
      if (stat.type() == Type.DIRECTORY) {
        ops.setPermissions(copy.resolve(path), stat.permissions());
        ops.forceDirectory(copy.resolve(path));
      }
    }
    ops.setPermissions(copy, ops.stat(from).permissions());
    ops.forceDirectory(copy);
  }

  private void copyFile(Path original, FileStat stat, Path made) throws FileOpsException {
    if (ops.posix()) {
      ops.create(made);
    } else {
      ops.createLike(made, original);
    }
    for (long at = 0; at < stat.size(); at += CHUNK) {
      ops.append(made, ops.read(original, at, CHUNK));
    }
    ops.setPermissions(made, stat.permissions());
    ops.force(made);
    if (!isSameFile(original, made)) {
      throw other("compare", made, "it does not hold what was copied");
    }
  }

  private boolean isSameFile(Path one, Path other) throws FileOpsException {
    long size = ops.stat(one).size();
    if (ops.stat(other).size() != size) {
      return false;
    }
    for (long at = 0; at < size; at += CHUNK) {
      if (!Arrays.equals(ops.read(one, at, CHUNK), ops.read(other, at, CHUNK))) {
        return false;
      }
    }
    return true;
  }

  /** Has the copy be the folder in its new place. */
  void place() throws FileOpsException {
    ops.rename(copy, to);
  }

  /** Takes the copy out of its place, where nobody has seen it yet. */
  void takeOut() throws FileOpsException {
    ops.rename(to, copy);
  }

  boolean isPrepared() throws FileOpsException {
    return isThere(copy);
  }

  /** Takes the original out of its place. What is in it is still there. */
  void setAside() throws FileOpsException {
    ops.forceDirectory(to.getParent());
    ops.rename(from, leftover);
  }

  boolean isSetAside() throws FileOpsException {
    return isThere(leftover);
  }

  /** Removes the original, once all that is in it is in the new place too. */
  void removeOriginal() throws FileOpsException {
    // A power loss must not bring it back to its place without what was removed from it.
    ops.forceDirectory(from.getParent());
    FolderTree tree = FolderTree.of(ops, leftover);
    if (!isIn(leftover, tree, to)) {
      throw other("compare", from, "it is no longer what was copied");
    }
    remove(leftover, tree);
    ops.forceDirectory(from.getParent());
  }

  /** Removes the copy that is not in its place, if there is one. */
  void discard() throws FileOpsException {
    if (isThere(copy)) {
      remove(copy, FolderTree.of(ops, copy));
      ops.forceDirectory(to.getParent());
    }
  }

  /** Finds out what a stop has left, and goes on to the end or back to the start. */
  Conclusion conclude() throws FileOpsException {
    boolean here = isThere(from);
    boolean there = isThere(to);
    if (isSetAside()) {
      if (there && isIn(leftover, FolderTree.of(ops, leftover), to)) {
        removeOriginal();
        return Conclusion.MADE;
      }
      if (here) {
        throw other("rename", leftover, "its former place is taken");
      }
      // Something was written in it at the last moment, or the copy was taken away.
      ops.rename(leftover, from);
      ops.forceDirectory(from.getParent());
      return there ? Conclusion.IN_BOTH_PLACES : Conclusion.NOT_MADE;
    }
    if (isPrepared()) {
      if (!here) {
        // It may be all that is left of it.
        throw other("find", from, "it is gone, and an unfinished copy is at " + copy);
      }
      discard();
      return Conclusion.NOT_MADE;
    }
    if (here && there) {
      if (!isIn(from, FolderTree.of(ops, from), to)) {
        return Conclusion.IN_BOTH_PLACES;
      }
      setAside();
      removeOriginal();
      return Conclusion.MADE;
    }
    return here ? Conclusion.NOT_MADE : there ? Conclusion.MADE : Conclusion.GONE;
  }

  /** Tells whether each thing in a folder is in another one too, with the same content. */
  private boolean isIn(Path folder, FolderTree tree, Path other) throws FileOpsException {
    if (ops.stat(other).type() != Type.DIRECTORY) {
      return false;
    }
    for (var entry : tree.entries().entrySet()) {
      Path one = folder.resolve(entry.getKey());
      Path same = other.resolve(entry.getKey());
      Type type = entry.getValue().type();
      if (!isThere(same) || ops.stat(same).type() != type) {
        return false;
      }
      boolean equal =
          switch (type) {
            case DIRECTORY -> true;
            case FILE -> isSameFile(one, same);
            case SYMBOLIC_LINK -> ops.readLink(one).equals(ops.readLink(same));
            case OTHER -> false;
          };
      if (!equal) {
        return false;
      }
    }
    return true;
  }

  /** What was put there since the look stays, and so does the folder. */
  private void remove(Path folder, FolderTree tree) throws FileOpsException {
    for (Path path : tree.inwardsFirst()) {
      if (tree.entries().get(path).type() == Type.DIRECTORY) {
        ops.deleteDirectory(folder.resolve(path));
      } else {
        ops.delete(folder.resolve(path));
      }
    }
    ops.deleteDirectory(folder);
  }

  private boolean isThere(Path path) throws FileOpsException {
    try {
      ops.stat(path);
      return true;
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return false;
      }
      throw e;
    }
  }

  private static FileOpsException other(String operation, Path path, String reason) {
    return new FileOpsException(FileOpsException.Kind.OTHER, operation, path, reason);
  }
}
