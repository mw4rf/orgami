package orgami.store;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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

  private static boolean isFolder(FileOps ops, Path path) {
    try {
      return ops.stat(path).type() == FileStat.Type.DIRECTORY;
    } catch (FileOpsException e) {
      return false;
    }
  }
}
