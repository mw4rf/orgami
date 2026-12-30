package orgami.engine.links;

import java.nio.file.Path;
import java.util.Objects;

/**
 * A file or a folder gets another path, with all that is in it.
 *
 * @param from absolute, in the form of the paths of the index
 * @param to the same
 */
public record FileMove(Path from, Path to) {
  public FileMove {
    Objects.requireNonNull(from);
    Objects.requireNonNull(to);
  }

  /** Returns where a path is after the move. */
  public Path follow(Path path) {
    return path.equals(from)
        ? to
        : path.startsWith(from) ? to.resolve(from.relativize(path)) : path;
  }

  /** Returns whether a path is another one after the move. */
  public boolean moves(Path path) {
    return path.startsWith(from);
  }

  /** Describes nothing: names of files never reach a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "FileMove[]";
  }
}
