package orgami.store;

import java.nio.file.Path;
import java.util.List;

/**
 * Which files make a workspace (plan/CONFIG.md §1).
 *
 * <p>Patterns are globs of {@link java.nio.file.FileSystem#getPathMatcher}, matched against the
 * path relative to a root; {@code **}{@code /} also stands for no directory at all. A file belongs
 * to the workspace if it matches {@code include} or {@code archives}, and neither it nor a
 * directory above it matches {@code exclude}.
 *
 * @param roots absolute directories, scanned recursively
 * @param include files to load
 * @param exclude files and directories to leave out, whatever the other patterns say
 * @param archives files to load read-only (DEC-029)
 * @param maxFileSize in bytes; larger files are read-only
 */
public record WorkspaceSettings(
    List<Path> roots,
    List<String> include,
    List<String> exclude,
    List<String> archives,
    long maxFileSize) {

  /**
   * @throws IllegalArgumentException if a root is not absolute, a pattern is not a glob, or the
   *     size is negative
   */
  public WorkspaceSettings {
    roots = roots.stream().map(Path::normalize).distinct().toList();
    include = List.copyOf(include);
    exclude = List.copyOf(exclude);
    archives = List.copyOf(archives);
    if (maxFileSize < 0) {
      throw new IllegalArgumentException("negative size limit");
    }
    for (Path root : roots) {
      if (!root.isAbsolute()) {
        throw new IllegalArgumentException("not an absolute path: " + root);
      }
    }
    List.of(include, exclude, archives).forEach(PathPatterns::new);
  }
}
