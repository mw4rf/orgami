package orgami.store;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import orgami.store.ReplaceOutcome.NotReplaced;
import orgami.store.ReplaceOutcome.Replaced;
import orgami.store.ReplaceOutcome.Step;
import orgami.store.ReplaceOutcome.Unconfirmed;

/**
 * Replaces the whole content of an existing file so that, whatever fails and whenever the program
 * or the machine stops, the file holds either its old or its new content (plan/SAFETY.md S8, S9).
 *
 * <p>Two phases, so that the caller can check in between that the target is still the file it read
 * (S7): {@link #prepare} writes and flushes the new content beside the target, {@link
 * Prepared#commit} puts it in place. This class does not make that check, and by itself does not
 * protect a change made by another program.
 *
 * <p>A symbolic link is resolved: the link stays and the file it leads to is replaced. The new file
 * takes the permissions of the old one, and on Windows its owner and its access list; if that
 * fails, nothing is replaced. It is another file under the same name, so a hard link to the old one
 * keeps the old content, and extended attributes and, with POSIX permissions, ownership and access
 * control lists are not carried over. Nor is the creation time, unless the caller asks for it with
 * {@link Prepared#keepCreationTime}.
 *
 * <p>If the program stops, a temp file recognised by {@link TempFileName#matches} may stay beside
 * the target.
 */
final class AtomicReplace {
  /** The result of the first phase: {@link Prepared} or {@link NotReplaced}. */
  sealed interface Preparation permits Prepared, NotReplaced {}

  private final FileOps ops;

  AtomicReplace(FileOps ops) {
    this.ops = ops;
  }

  /**
   * Writes the new content beside the target and flushes it. The target is not touched. A target
   * that does not exist, is not a regular file or is write-protected is refused.
   */
  Preparation prepare(Path target, byte[] content) {
    Path file;
    FileStat stat;
    try {
      file = ops.realPath(target);
      stat = ops.stat(file);
    } catch (FileOpsException e) {
      return new NotReplaced(Step.CHECK_TARGET, e.getMessage(), Optional.empty());
    }
    if (stat.type() != FileStat.Type.FILE) {
      return new NotReplaced(Step.CHECK_TARGET, file + " is not a regular file", Optional.empty());
    }
    // The move needs no right on the file itself: without this check it would defeat a protection.
    if (!ops.isWritable(file)) {
      return new NotReplaced(Step.CHECK_TARGET, file + " is write-protected", Optional.empty());
    }

    byte[] intended = content.clone();
    Path temp = TempFileName.nextTo(file);
    try {
      if (ops.posix()) {
        ops.create(temp);
      } else {
        // Before the first byte: nobody may read in the temp file what the target keeps from them.
        ops.createLike(temp, file);
      }
      ops.append(temp, intended);
      ops.setPermissions(temp, stat.permissions());
      // Before the move, or a power loss could leave the target's name on an incomplete file.
      ops.force(temp);
    } catch (FileOpsException e) {
      return new NotReplaced(Step.WRITE_TEMP, e.getMessage(), deleteTemp(temp));
    }
    return new Prepared(file, temp, intended);
  }

  /**
   * Writes the content of a file to create beside its name and flushes it. Nothing is there yet:
   * the caller checks it, and again before {@link Prepared#commit}, which would replace it. The
   * file is private to its owner.
   *
   * @param file in a directory without symbolic link in its path
   */
  Preparation prepareNew(Path file, byte[] content) {
    byte[] intended = content.clone();
    Path temp = TempFileName.nextTo(file);
    try {
      ops.create(temp);
      ops.append(temp, intended);
      ops.force(temp);
    } catch (FileOpsException e) {
      return new NotReplaced(Step.WRITE_TEMP, e.getMessage(), deleteTemp(temp));
    }
    return new Prepared(file, temp, intended);
  }

  /** Deletes the temp file; returns it if it may still be there. */
  private Optional<Path> deleteTemp(Path temp) {
    try {
      ops.delete(temp);
      return Optional.empty();
    } catch (FileOpsException e) {
      return e.kind() == FileOpsException.Kind.NOT_FOUND ? Optional.empty() : Optional.of(temp);
    }
  }

  /**
   * New content that waits beside the target. Exactly one of {@link #commit} and {@link #discard}
   * must be called, once.
   */
  final class Prepared implements Preparation {
    private final Path file;
    private final Path temp;
    private final byte[] intended;
    private boolean used;

    private Prepared(Path file, Path temp, byte[] intended) {
      this.file = file;
      this.temp = temp;
      this.intended = intended;
    }

    /** The file that will be replaced: the target with its symbolic links resolved. */
    Path file() {
      return file;
    }

    /**
     * Gives the new file the creation time of the one it will replace, where that can be done. To
     * be called before the last check of the target, which nothing may separate from {@link
     * #commit}.
     */
    void keepCreationTime() {
      CreationTime.keep(ops, file, temp);
    }

    /** Puts the new content in place, flushes the directory and reads the file back. */
    ReplaceOutcome commit() {
      use();
      try {
        ops.move(temp, file);
      } catch (FileOpsException e) {
        Optional<ReplaceOutcome> outcome = afterFailedMove(e);
        if (outcome.isPresent()) {
          return outcome.get();
        }
      }

      Optional<String> notForced = Optional.empty();
      try {
        ops.forceDirectory(file.getParent());
      } catch (FileOpsException e) {
        notForced = Optional.of(e.getMessage());
      }
      try {
        if (!Arrays.equals(ops.read(file), intended)) {
          return new Unconfirmed(Step.READ_BACK, file + " does not hold the content written");
        }
      } catch (FileOpsException e) {
        return new Unconfirmed(Step.READ_BACK, e.getMessage());
      }
      return notForced
          .<ReplaceOutcome>map(reason -> new Unconfirmed(Step.FORCE_DIRECTORY, reason))
          .orElseGet(Replaced::new);
    }

    /**
     * A move may report a failure and yet have happened, on a network volume for example. The temp
     * file tells: still there, the target was not replaced; gone, the read-back decides, and the
     * result is empty.
     */
    private Optional<ReplaceOutcome> afterFailedMove(FileOpsException failure) {
      try {
        ops.stat(temp);
      } catch (FileOpsException e) {
        return e.kind() == FileOpsException.Kind.NOT_FOUND
            ? Optional.empty()
            : Optional.of(new Unconfirmed(Step.MOVE, failure.getMessage()));
      }
      Step step = failure.kind() == FileOpsException.Kind.IN_USE ? Step.MOVE_IN_USE : Step.MOVE;
      return Optional.of(new NotReplaced(step, failure.getMessage(), deleteTemp(temp)));
    }

    /** Gives up. Returns the temp file if it could not be deleted. */
    Optional<Path> discard() {
      use();
      return deleteTemp(temp);
    }

    private void use() {
      if (used) {
        throw new IllegalStateException("already committed or discarded");
      }
      used = true;
    }
  }
}
