package orgami.store;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Tells whether a file is still what was read, just before it is replaced (SAFETY S7).
 *
 * <p>Nothing on a POSIX system makes this check and the replacement one step. A change made after
 * the check and before the move is overwritten; {@link AtomicReplace.Prepared#commit} must
 * therefore follow at once. A program that began to rewrite the file in place before it was read,
 * and goes on after the move, writes into a file that has no name any more: no check sees it.
 */
final class Recheck {
  enum Result {
    /** The only result after which the file may be replaced. */
    UNCHANGED,
    CHANGED,
    /** No file has the name. Emacs leaves this state for a moment when it makes a backup. */
    GONE,
    /** The file system gave no answer. */
    UNKNOWN
  }

  private Recheck() {}

  /**
   * Compares the file with a snapshot: the links that lead to it, what the file system says of it,
   * and its content, which alone shows a change that kept size and time. A file touched, or
   * rewritten with the same bytes, counts as changed.
   *
   * @param base what the new content was computed from
   * @param replaced the file about to be replaced, {@link AtomicReplace.Prepared#file}
   */
  static Result of(FileOps ops, FileSnapshot base, Path replaced) {
    try {
      if (!looksTheSame(ops, base, replaced)) {
        return Result.CHANGED;
      }
      Optional<Fingerprint> present = Optional.of(Fingerprint.of(ops.read(replaced)));
      // Last, so that a change made while the content was read and compared is seen.
      return present.equals(base.content().fingerprint()) && looksTheSame(ops, base, replaced)
          ? Result.UNCHANGED
          : Result.CHANGED;
    } catch (FileOpsException e) {
      return without(e);
    }
  }

  /**
   * The same for a folder, with all that is in it.
   *
   * @param sources its files whose content was read
   * @param tree what was in it then
   */
  static Result ofFolder(FileOps ops, List<FileSnapshot> sources, FolderTree tree, Path folder) {
    try {
      if (!FolderTree.of(ops, folder).looksLike(tree)) {
        return Result.CHANGED;
      }
    } catch (FileOpsException e) {
      return without(e);
    }
    for (FileSnapshot source : sources) {
      Result found = of(ops, source, source.realPath().orElseThrow());
      if (found != Result.UNCHANGED) {
        return found;
      }
    }
    return Result.UNCHANGED;
  }

  private static Result without(FileOpsException e) {
    return e.kind() == FileOpsException.Kind.NOT_FOUND ? Result.GONE : Result.UNKNOWN;
  }

  private static boolean looksTheSame(FileOps ops, FileSnapshot base, Path replaced)
      throws FileOpsException {
    Path real = ops.realPath(base.path());
    return real.equals(replaced)
        && base.realPath().equals(Optional.of(real))
        && base.stat().equals(Optional.of(ops.stat(real)));
  }
}
