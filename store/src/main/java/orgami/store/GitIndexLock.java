package orgami.store;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * The file {@code index.lock} of one git directory: git makes it before it changes the index, and
 * leaves it if it is ended by force. Every later git then refuses to work.
 *
 * <p>This is the only file of a git directory that orgami ever deletes, and only the one that a git
 * of its own has left (DEC-042, plan/SAFETY.md §6). Whose it is, only the caller knows, who has to
 * see that there is none before that git starts, and to {@link #look} at it as soon as git is
 * ended. Here it is deleted only if it still is the file that was looked at then. Between that
 * comparison and the deletion, another git could take the place of the file: the time is as short
 * as can be, and accepted.
 */
public final class GitIndexLock {
  /** What became of a lock that was to be deleted. */
  public enum Removal {
    REMOVED,
    /** It was left: it is not the file that was seen, so another git may work now. */
    CHANGED,
    /** It was left: nothing is deleted in a dry run. */
    DRY_RUN,
    /**
     * It was left: a process of the git that was ended still lives. Only the caller can know, and
     * does not ask for the removal then.
     */
    PROCESS_ALIVE,
    /** It was left: it could not be looked at, or it is no regular file. */
    UNREADABLE,
    /** The file system refused to delete it, or to look at it again. */
    REFUSED
  }

  /** The file as it was at one moment. */
  public static final class Seen {
    /** Empty if it is there and nothing more can be told. */
    private final Optional<FileStat> stat;

    private Seen(Optional<FileStat> stat) {
      this.stat = stat;
    }
  }

  private static final Log LOG = Log.of(GitIndexLock.class);

  private final FileOps ops;
  private final Path file;
  private final boolean dryRun;

  /**
   * @param gitDirectory as git names it, absolute
   * @param dryRun whether to delete nothing
   */
  public GitIndexLock(Path gitDirectory, boolean dryRun) {
    this(new RealFileOps(), gitDirectory, dryRun);
  }

  GitIndexLock(FileOps ops, Path gitDirectory, boolean dryRun) {
    this.ops = Objects.requireNonNull(ops);
    this.file = gitDirectory.resolve("index.lock");
    this.dryRun = dryRun;
  }

  /** Returns the lock as it is now; empty only if there surely is none. */
  public Optional<Seen> look() {
    try {
      return Optional.of(new Seen(Optional.of(ops.stat(file))));
    } catch (FileOpsException e) {
      return e.kind() == FileOpsException.Kind.NOT_FOUND
          ? Optional.empty()
          : Optional.of(new Seen(Optional.empty()));
    }
  }

  /**
   * Deletes the lock if it is as it was seen.
   *
   * @return empty if it is not there any more
   */
  public Optional<Removal> remove(Seen seen) {
    Optional<Removal> removal = attempt(seen);
    removal.ifPresent(end -> LOG.info("index.lock of git: {0}", LogValue.code(end)));
    return removal;
  }

  private Optional<Removal> attempt(Seen seen) {
    if (dryRun) {
      return Optional.of(Removal.DRY_RUN);
    }
    if (seen.stat.filter(stat -> stat.type() == FileStat.Type.FILE).isEmpty()) {
      return Optional.of(Removal.UNREADABLE);
    }
    try {
      // Its size and its time, and its identity where the system tells one.
      if (!ops.stat(file).equals(seen.stat.get())) {
        return Optional.of(Removal.CHANGED);
      }
      ops.delete(file);
      return Optional.of(Removal.REMOVED);
    } catch (FileOpsException e) {
      return e.kind() == FileOpsException.Kind.NOT_FOUND
          ? Optional.empty()
          : Optional.of(Removal.REFUSED);
    }
  }
}
