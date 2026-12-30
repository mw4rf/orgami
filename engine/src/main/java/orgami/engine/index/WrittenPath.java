package orgami.engine.index;

import java.nio.file.Path;

/**
 * A path as Org files hold it. Emacs writes slashes on every system, and Windows reads them as well
 * as its own separator, so that a path is written with slashes and read in either form.
 */
public final class WrittenPath {
  private WrittenPath() {}

  public static String of(Path path) {
    return withSlashes(path.toString(), path.getFileSystem().getSeparator());
  }

  /** The name of a file as a user wrote it, for the system of a path. */
  public static String read(String name, Path system) {
    return withSlashes(name, system.getFileSystem().getSeparator());
  }

  /** Elsewhere than on Windows, a backslash is a character of a name like any other. */
  static String withSlashes(String path, String separator) {
    return separator.equals("/") ? path : path.replace(separator, "/");
  }
}
