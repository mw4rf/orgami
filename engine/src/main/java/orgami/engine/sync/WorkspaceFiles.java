package orgami.engine.sync;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import orgami.store.PathPatterns;
import orgami.store.WorkspaceSettings;

/**
 * Which paths of a repository are files of the workspace, by name: the ones that match {@code
 * include} or {@code archives} under a root, unless they or a directory above them match {@code
 * exclude}. Links to the roots are resolved, since git names files by their real place. A file that
 * the workspace reaches only through a link further down is not recognised, and is left alone.
 */
public final class WorkspaceFiles {
  private final Path repository;
  private final Path realRepository;
  private final PathPatterns include;
  private final PathPatterns exclude;
  private final PathPatterns archives;

  /** The roots by their real path. */
  private final Map<Path, Path> roots = new LinkedHashMap<>();

  /**
   * @param repository the top of the working tree, as names that are not of the workspace begin
   * @param realRepository the same, links resolved
   */
  public WorkspaceFiles(Path repository, Path realRepository, WorkspaceSettings settings) {
    this.repository = repository;
    this.realRepository = realRepository;
    include = new PathPatterns(settings.include());
    exclude = new PathPatterns(settings.exclude());
    archives = new PathPatterns(settings.archives());
    for (Path root : settings.roots()) {
      try {
        Path real = root.toRealPath();
        if (real.startsWith(realRepository) || realRepository.startsWith(real)) {
          roots.putIfAbsent(real, root);
        }
      } catch (IOException e) {
        // A root that is not there has no file.
      }
    }
  }

  /** Whether the repository can hold no file of the workspace at all. */
  public boolean isEmpty() {
    return roots.isEmpty();
  }

  /**
   * The name that the workspace gives to a path of git, if it is one of its files. A file that
   * another system has put there, under a name that this one cannot give, is none.
   */
  public Optional<Path> inWorkspace(String gitPath) {
    Path file;
    try {
      file = realRepository.resolve(gitPath);
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
    for (Map.Entry<Path, Path> root : roots.entrySet()) {
      if (file.startsWith(root.getKey()) && !file.equals(root.getKey())) {
        Path relative = root.getKey().relativize(file);
        if (takes(relative)) {
          return Optional.of(root.getValue().resolve(relative));
        }
      }
    }
    return Optional.empty();
  }

  /**
   * A name for any path of git: the one of the workspace, or else one under the repository. If this
   * system cannot give it, the nearest folder that it can name.
   */
  Path name(String gitPath) {
    return inWorkspace(gitPath).orElseGet(() -> inRepository(gitPath));
  }

  private Path inRepository(String gitPath) {
    for (String name = gitPath; !name.isEmpty(); ) {
      try {
        return repository.resolve(name);
      } catch (InvalidPathException e) {
        name = name.substring(0, Math.max(0, name.lastIndexOf('/')));
      }
    }
    return repository;
  }

  private boolean takes(Path relative) {
    for (int length = 1; length <= relative.getNameCount(); length++) {
      // The transient file or folder of a write (plan/SAFETY.md §6), whatever the patterns say.
      String part = relative.getName(length - 1).toString();
      if (exclude.match(relative.subpath(0, length))
          || part.startsWith(".orgami-") && part.endsWith(".tmp")) {
        return false;
      }
    }
    // The lock of Emacs, which is a regular file on Windows, whatever the patterns say.
    String name = relative.getFileName().toString();
    return !name.startsWith(".#") && (include.match(relative) || archives.match(relative));
  }
}
