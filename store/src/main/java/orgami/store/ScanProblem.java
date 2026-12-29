package orgami.store;

import java.nio.file.Path;

/**
 * A place of the workspace that could not be scanned.
 *
 * @param path a directory or a link
 * @param reason what failed; holds paths, never content
 */
public record ScanProblem(Path path, Kind kind, String reason) {
  /** What the problem means for the files at this place. */
  public enum Kind {
    /** A configured root does not exist: it holds no file. */
    MISSING_ROOT,
    /** Nobody knows what is there now: the files known before are kept. */
    UNREADABLE,
    /** The link leads to a directory that contains a root. It is not followed. */
    LINK_TO_PARENT
  }
}
