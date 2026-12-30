package orgami.app.session;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import orgami.app.work.Background;
import orgami.engine.notes.Notes;
import orgami.store.PathPatterns;

/**
 * What the sidebar shows of the disk and the workspace does not know. Immutable. It is looked up in
 * the background, and only read.
 *
 * @param noteFolders the folders that exist among those of the notes, at any depth
 */
public record FilesOnDisk(Set<Path> noteFolders) {
  public static final FilesOnDisk NOTHING = new FilesOnDisk(Set.of());

  public FilesOnDisk {
    noteFolders = Set.copyOf(noteFolders);
  }

  /** Looks at the disk. Not on the JavaFX Application Thread. */
  public static FilesOnDisk look(SessionState state) {
    Background.requireBackground();
    return new FilesOnDisk(noteFolders(state));
  }

  /**
   * Links in a folder of notes are not followed: what is behind them is known by its notes only.
   * What cannot be looked into is a problem of the workspace, which says so.
   */
  private static Set<Path> noteFolders(SessionState state) {
    WorkspaceContent content = state.content();
    PathPatterns excluded = new PathPatterns(state.preferences().workspace().exclude());
    Set<Path> found = new TreeSet<>();
    Deque<Path> open = new ArrayDeque<>();
    Notes.folders(content.roots(), state.preferences().notes()).stream()
        .filter(Files::isDirectory)
        .forEach(open::add);
    while (!open.isEmpty()) {
      Path folder = open.remove();
      Optional<Path> root = content.root(folder);
      if (root.isEmpty() || isExcluded(root.get(), folder, excluded) || !found.add(folder)) {
        continue;
      }
      try (Stream<Path> inside = Files.list(folder)) {
        inside
            .filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
            .forEach(open::add);
      } catch (IOException | UncheckedIOException e) {
        // The rest is shown.
      }
    }
    return found;
  }

  /** As the scan of the workspace does: what is in an excluded folder is excluded with it. */
  private static boolean isExcluded(Path root, Path folder, PathPatterns excluded) {
    Path relative = root.relativize(folder);
    for (int length = 1; length <= relative.getNameCount() && !folder.equals(root); length++) {
      if (excluded.match(relative.subpath(0, length))) {
        return true;
      }
    }
    return false;
  }

  /** Describes the size only (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "FilesOnDisk[noteFolders=" + noteFolders.size() + "]";
  }
}
