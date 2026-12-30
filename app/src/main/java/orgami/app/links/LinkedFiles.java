package orgami.app.links;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import orgami.app.work.Background;
import orgami.engine.links.AttachmentFolder;
import orgami.engine.links.AttachmentFolder.Holder;

/**
 * Finds the files that links name, in the folders of the workspace and nowhere else: of a path that
 * leads out of them nothing is read, not even whether it exists.
 *
 * @param roots the folders of the workspace
 * @param home what {@code ~} stands for
 * @param directory the preference {@code attach.directory}
 */
public record LinkedFiles(List<Path> roots, Path home, String directory) {
  /** What is at a path. */
  public sealed interface Place {
    /**
     * There is something, a file or a folder.
     *
     * @param named its path as the link gives it
     * @param real its path without symbolic links
     */
    record Found(Path named, Path real) implements Place {}

    /** Nothing. */
    record Missing() implements Place {}

    /** It is not in the workspace. */
    record Outside() implements Place {}
  }

  public LinkedFiles {
    roots = List.copyOf(roots);
  }

  /** Finds the file of a {@code file:} link. In the background. */
  public Place file(Path from, String path) {
    return at(AttachmentFolder.expand(from.toAbsolutePath().normalize().getParent(), path, home));
  }

  /** Finds the file of an {@code attachment:} link. In the background. */
  public Place attachment(Path from, Holder holder, String path) {
    // A folder outside of the workspace is taken as there, so that it is said and not replaced.
    return at(
        new AttachmentFolder(directory, home, it -> !isInside(it) || Files.isDirectory(it))
            .file(from, holder, path));
  }

  private Place at(Optional<Path> path) {
    Background.requireBackground();
    if (path.isEmpty()) {
      return new Place.Missing();
    }
    if (!isInside(path.get())) {
      return new Place.Outside();
    }
    try {
      Path real = path.get().toRealPath();
      // Outside, if a symbolic link leads there.
      return isReallyInside(roots, real) ? new Place.Found(path.get(), real) : new Place.Outside();
    } catch (IOException e) {
      return new Place.Missing();
    }
  }

  /**
   * Whether a file is in one of the folders.
   *
   * @param real its path without symbolic links
   */
  static boolean isReallyInside(List<Path> roots, Path real) throws IOException {
    for (Path root : roots) {
      if (Files.isDirectory(root) && real.startsWith(root.toRealPath())) {
        return true;
      }
    }
    return false;
  }

  private boolean isInside(Path path) {
    return roots.stream().map(root -> root.toAbsolutePath().normalize()).anyMatch(path::startsWith);
  }
}
