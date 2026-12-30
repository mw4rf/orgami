package orgami.store;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.store.Assessment.Holder;
import orgami.store.Assessment.Locked;

/**
 * Finds the lock file that Emacs puts beside a file while a buffer holds unsaved changes to it. The
 * rules are those of {@code current_lock_owner} in Emacs's {@code filelock.c}, established by the
 * oracle (oracle/README.md, "Beside an edited file").
 *
 * <p>Only reads. In doubt, a lock is reported. Two differences with Emacs follow from that: a lock
 * whose content Emacs does not understand is reported, although Emacs does without; and the time of
 * the last start of the machine is not compared, so that a lock left by a crash is still reported
 * if its process number was given again.
 *
 * <p>A lock that Emacs puts elsewhere, by its option {@code lock-file-name-transforms}, is not
 * found.
 */
final class LockFiles {
  /** What must be known of the machine this program runs on. */
  interface Machine {
    /** Its name, as {@code gethostname} gives it; empty if it cannot be known. */
    Optional<String> hostName();

    /** Tells whether another process than this one has this number. */
    boolean runs(long process);
  }

  /** The limit of Emacs. */
  private static final int LONGEST_CONTENT = 8 * 1024;

  /** How often to look again when the lock changes between two calls. */
  private static final int ATTEMPTS = 3;

  /**
   * {@code USER@HOST.PID:BOOT}. The user ends at the last at sign, the host at the last dot. The
   * start time is optional. A Linux client of a Windows share may turn the colon into U+F022.
   */
  private static final Pattern CONTENT =
      Pattern.compile("(.*)@([^@]*)\\.(-?[0-9]+)(?:[:\\uF022]-?[0-9]+)?", Pattern.DOTALL);

  /** With this and its name, the lock of a file is beside it. */
  private static final String PREFIX = ".#";

  private final FileOps ops;
  private final Machine machine;

  LockFiles(FileOps ops, Machine machine) {
    this.ops = ops;
    this.machine = machine;
  }

  /**
   * Tells whether a file has the name of a lock. On Windows, and on a volume without links, a lock
   * is a regular file, which has the ending of an Org file and is none.
   */
  static boolean isLock(Path file) {
    return file.getFileName().toString().startsWith(PREFIX);
  }

  /**
   * Returns the lock of a file, unless there is none or the Emacs that made it is gone.
   *
   * @param file with its symbolic links resolved, as Emacs does to name the lock
   */
  Optional<Locked> find(Path file) {
    Path lock = file.resolveSibling(PREFIX + file.getFileName());
    Optional<Instant> since = Optional.empty();
    for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
      FileStat stat;
      try {
        stat = ops.stat(lock);
      } catch (FileOpsException e) {
        if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
          return Optional.empty();
        }
        continue;
      }
      since = Optional.of(stat.modified());
      Optional<String> content;
      try {
        content = content(lock, stat);
      } catch (FileOpsException e) {
        continue; // Removed or replaced since, or not readable.
      }
      // Emacs never makes an empty one: it takes it for a defect of the file system.
      if (content.filter(String::isEmpty).isPresent()) {
        return Optional.empty();
      }
      Optional<Holder> holder = content.flatMap(LockFiles::parse);
      return holder.filter(this::isGone).isPresent()
          ? Optional.empty()
          : Optional.of(new Locked(lock, holder, since));
    }
    // It cannot be read, or its name is too long for it to exist: the directory tells.
    return isListed(lock)
        ? Optional.of(new Locked(lock, Optional.empty(), since))
        : Optional.empty();
  }

  /** Returns what the lock says of its holder; empty if it cannot be what Emacs writes. */
  private Optional<String> content(Path lock, FileStat stat) throws FileOpsException {
    return switch (stat.type()) {
      case SYMBOLIC_LINK -> Optional.of(ops.readLink(lock));
      // Where the file system has no links.
      case FILE ->
          stat.size() > LONGEST_CONTENT
              ? Optional.empty()
              : Optional.of(new String(ops.read(lock), StandardCharsets.UTF_8));
      case DIRECTORY, OTHER -> Optional.empty();
    };
  }

  /** Reads the content of a lock; empty if it does not have the form that Emacs gives it. */
  static Optional<Holder> parse(String content) {
    Matcher matcher = CONTENT.matcher(content);
    if (!matcher.matches()) {
      return Optional.empty();
    }
    long process;
    try {
      process = Long.parseLong(matcher.group(3));
    } catch (NumberFormatException e) {
      process = -1; // Too large for any process.
    }
    return Optional.of(new Holder(matcher.group(1), matcher.group(2), process));
  }

  /** The process is looked up first: the name of the machine may take time to obtain. */
  private boolean isGone(Holder holder) {
    return !machine.runs(holder.process())
        && machine
            .hostName()
            .map(LockFiles::asEmacsWritesIt)
            .filter(holder.host()::equals)
            .isPresent();
  }

  private static String asEmacsWritesIt(String hostName) {
    return hostName.replace(' ', '-').replace('\t', '-').replace('@', '-');
  }

  private boolean isListed(Path lock) {
    try {
      return ops.list(lock.getParent()).contains(lock);
    } catch (FileOpsException e) {
      return true;
    }
  }
}
