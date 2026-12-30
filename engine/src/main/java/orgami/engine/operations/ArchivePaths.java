package orgami.engine.operations;

import java.nio.file.Path;
import java.util.Optional;

/**
 * The file that an archive location names, for whoever gives that file another path. The rules are
 * those of the archive commands (oracle {@code archive-location-*}).
 */
public final class ArchivePaths {
  private static final String SEPARATOR = "::";

  private ArchivePaths() {}

  /**
   * Returns the file that a location names; nothing if it is made of the name of the file archived
   * from, if it is that file, or if the location cannot be read.
   *
   * @param source the file that has the location
   */
  public static Optional<Path> file(String location, Path source, Path home) {
    return written(location).flatMap(path -> ArchiveLocation.path(path, source, home));
  }

  /** Returns the path that a location has, as it is meant; nothing where {@link #file} has none. */
  public static Optional<String> written(String location) {
    int at = location.indexOf(SEPARATOR);
    if (at < 0) {
      return Optional.empty();
    }
    String path = location.substring(0, at);
    // What depends on the name of the source is a rule, and names no file.
    Optional<String> one = ArchiveLocation.formatted(path, "1");
    return one.filter(text -> !text.isBlank())
        .filter(_ -> one.equals(ArchiveLocation.formatted(path, "2")));
  }

  /** Returns the location with another file, and the same heading. */
  public static String with(String location, String path) {
    return path.replace("%", "%%") + location.substring(location.indexOf(SEPARATOR));
  }
}
