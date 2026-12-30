package orgami.store;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the window asks of the files of a workspace that a {@link WorkspaceSnapshot} does not tell.
 * It goes through here because even such a look can keep Windows from replacing a file: it waits
 * for a write of the same moment, and a write waits for it. Not on the thread of the window.
 */
public final class FileLook {
  private FileLook() {}

  /** When a file was changed last, links followed; empty if it is not there or does not tell. */
  public static Optional<Instant> modified(Path file) {
    return modified(OrderedFileOps.system(), file);
  }

  static Optional<Instant> modified(FileOps ops, Path file) {
    try {
      return Optional.of(ops.stat(ops.realPath(file)).modified());
    } catch (FileOpsException e) {
      return Optional.empty();
    }
  }

  /**
   * When a file was first made, links followed; when it was changed last, where the system does not
   * tell. Empty if it is not there. A program that replaces a file to save it makes another one. So
   * does orgami, but it hands this time on where the system lets it.
   */
  public static Optional<Instant> created(Path file) {
    return created(OrderedFileOps.system(), file);
  }

  static Optional<Instant> created(FileOps ops, Path file) {
    try {
      return Optional.of(ops.created(ops.realPath(file)));
    } catch (FileOpsException e) {
      return Optional.empty();
    }
  }

  /**
   * The folders that are directly in a folder. Links are not among them, nor is what cannot be
   * looked at. None if the folder itself cannot be.
   */
  public static List<Path> foldersIn(Path folder) {
    return foldersIn(OrderedFileOps.system(), folder);
  }

  static List<Path> foldersIn(FileOps ops, Path folder) {
    List<Path> found = new ArrayList<>();
    try {
      for (Path path : ops.list(folder)) {
        if (isFolder(ops, path)) {
          found.add(path);
        }
      }
    } catch (FileOpsException e) {
      // The workspace says what is wrong with it.
    }
    return found;
  }

  /**
   * The other names of places in the workspace, and the path that a scan gives each place: those of
   * the symbolic links that are in the workspace, and the real path of a root, or of what is
   * outside and in the workspace by a link only. A link that is excluded is none of them.
   */
  public static Map<Path, Path> otherNames(WorkspaceSettings settings) {
    return new WorkspaceScanner(OrderedFileOps.system(), settings).scan().names();
  }

  /**
   * The folder that a path leads to now, by its real path; empty if that is no folder. No link is
   * in the path returned, so that nothing else is behind it.
   */
  public static Optional<Path> folder(Path path) {
    FileOps ops = OrderedFileOps.system();
    try {
      return Optional.of(ops.realPath(path)).filter(real -> isFolder(ops, real));
    } catch (FileOpsException e) {
      return Optional.empty();
    }
  }

  /** Whether something has a name, be it a link that leads nowhere. */
  public static boolean isThere(Path path) {
    try {
      OrderedFileOps.system().stat(path);
      return true;
    } catch (FileOpsException e) {
      return false;
    }
  }

  private static boolean isFolder(FileOps ops, Path path) {
    try {
      return ops.stat(path).type() == FileStat.Type.DIRECTORY;
    } catch (FileOpsException e) {
      return false;
    }
  }
}
