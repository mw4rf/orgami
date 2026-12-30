package orgami.store;

import java.nio.file.Path;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Objects;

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

  /**
   * Tells whether two paths are of one directory, with names that some file system takes for the
   * same: they differ at most by the letter case, or by how an accent is written.
   */
  static boolean alike(Path one, Path other) {
    return Objects.equals(one.getParent(), other.getParent()) && folded(one).equals(folded(other));
  }

  /**
   * Tells whether two paths are written with the very same letters. {@link Path#equals} does not
   * tell that on Windows, where it ignores the letter case; it is for "the same place" only.
   */
  static boolean same(Path one, Path other) {
    return one.toString().equals(other.toString());
  }

  /** The upper case first: some letters have the same one and not the same lower case. */
  private static String folded(Path path) {
    String name = path.getFileName().toString().toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT);
    return Normalizer.normalize(name, Normalizer.Form.NFC);
  }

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
