package orgami.store;

import java.nio.file.Path;

/**
 * The names of new files on Windows. It gives some of them to devices, and drops the dots and
 * blanks at the end of others, so that a file would get another name than the one that was asked
 * for, or none. Such a name is refused there, whoever asks for it. {@link PortableName} is the rule
 * for the names that orgami makes, on every system.
 */
final class FileNames {
  /** {@code MAX_PATH} without the final zero. Java writes longer ones, which Emacs cannot open. */
  static final int LONGEST_PATH = 259;

  private FileNames() {}

  /** Tells whether the system of these files can have a new one of this name. */
  static boolean fit(FileOps ops, Path file) {
    return ops.posix() || fitWindows(file.getFileName().toString());
  }

  /** Tells whether other programs of this system can open a new file at this absolute path. */
  static boolean reachable(FileOps ops, Path file) {
    return ops.posix() || file.toString().length() <= LONGEST_PATH;
  }

  /** Windows counts characters, not bytes: a name that is too long elsewhere may fit. */
  static boolean fitWindows(String name) {
    return !name.isEmpty()
        && PortableName.problem(name)
            .filter(problem -> problem.reason() != PortableName.Reason.TOO_LONG)
            .isEmpty();
  }
}
