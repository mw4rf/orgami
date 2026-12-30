package orgami.store;

import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * What can be done with an Org file as a whole, or with a folder, without touching a byte of any
 * content (DEC-043). A {@link FileCommand} has the {@link WriteCoordinator} do it.
 *
 * <p>Paths are absolute, as in {@link FileSnapshot#path}. What the user was shown of the files is
 * part of the operation: one that has changed on the disk since is refused. So is an archive, a
 * file that is read-only, and a name that is taken, whatever the letter case.
 *
 * <p>The store does not know the text that is typed in an editor and not saved yet: whoever has one
 * saves it first, or does not ask.
 */
public sealed interface FileOperation {
  /** The name of the operation, for the journal and the log. */
  String name();

  /** The file or the folder that it is about. */
  Path subject();

  /**
   * A file gets another name or another folder of the workspace, which must exist.
   *
   * @param seen what the file held when it was shown
   * @param overridesPolicy as in {@link WriteRequest}
   */
  record MoveFile(Path file, Path to, Fingerprint seen, boolean overridesPolicy)
      implements FileOperation {
    public MoveFile {
      Objects.requireNonNull(file);
      Objects.requireNonNull(to);
      Objects.requireNonNull(seen);
    }

    @Override
    public String name() {
      return Objects.equals(file.getParent(), to.getParent()) ? "rename-file" : "move-file";
    }

    @Override
    public Path subject() {
      return file;
    }
  }

  /**
   * A folder below a root of the workspace gets another name or another place in it, with all that
   * is in it, also to another volume. The archives in it stay beside their files and go with them.
   *
   * @param seen what the files of the workspace in it held when they were shown, archives included;
   *     it is refused if there are others now
   */
  record MoveFolder(Path folder, Path to, Map<Path, Fingerprint> seen, boolean overridesPolicy)
      implements FileOperation {
    public MoveFolder {
      Objects.requireNonNull(folder);
      Objects.requireNonNull(to);
      seen = Map.copyOf(seen);
    }

    @Override
    public String name() {
      return Objects.equals(folder.getParent(), to.getParent()) ? "rename-folder" : "move-folder";
    }

    @Override
    public Path subject() {
      return folder;
    }

    /** Without the names of the files. */
    @Override
    public String toString() {
      return "MoveFolder[" + folder + ", " + to + ", files=" + seen.size() + "]";
    }
  }

  /** A new folder in a folder that exists. Its undo removes it if there is nothing in it. */
  record CreateFolder(Path folder) implements FileOperation {
    public CreateFolder {
      Objects.requireNonNull(folder);
    }

    @Override
    public String name() {
      return "create-folder";
    }

    @Override
    public Path subject() {
      return folder;
    }
  }

  /**
   * A file goes to the trash of the application, with the path that it had.
   *
   * @param seen as in {@link MoveFile}
   */
  record TrashFile(Path file, Fingerprint seen, boolean overridesPolicy) implements FileOperation {
    public TrashFile {
      Objects.requireNonNull(file);
      Objects.requireNonNull(seen);
    }

    @Override
    public String name() {
      return "trash-file";
    }

    @Override
    public Path subject() {
      return file;
    }
  }

  /**
   * A folder below a root of the workspace goes to the trash of the application, whole, with the
   * path that it had: the files of the workspace, all others, and links as they are, whatever they
   * lead to. It is refused if one of the files of the workspace could not go there alone, archives
   * included, and if there is a history of git in it.
   *
   * @param seen as in {@link MoveFolder}
   */
  record TrashFolder(Path folder, Map<Path, Fingerprint> seen, boolean overridesPolicy)
      implements FileOperation {
    public TrashFolder {
      Objects.requireNonNull(folder);
      seen = Map.copyOf(seen);
    }

    @Override
    public String name() {
      return "trash-folder";
    }

    @Override
    public Path subject() {
      return folder;
    }

    /** Without the names of the files. */
    @Override
    public String toString() {
      return "TrashFolder[" + folder + ", files=" + seen.size() + "]";
    }
  }

  /** What is in the trash goes back to the path that it had, whole, if that is free. */
  record RestoreFile(TrashedFile trashed) implements FileOperation {
    public RestoreFile {
      Objects.requireNonNull(trashed);
    }

    @Override
    public String name() {
      return trashed.isFolder() ? "restore-folder" : "restore-file";
    }

    @Override
    public Path subject() {
      return trashed.file();
    }
  }

  /**
   * Moves a file as it is shown.
   *
   * @return nothing if it could not be read, and so cannot be moved either
   */
  static Optional<FileOperation> move(FileSnapshot file, Path to) {
    return file.content().fingerprint().map(seen -> new MoveFile(file.path(), to, seen, false));
  }

  /** Puts a file in the trash as it is shown; nothing as for {@link #move}. */
  static Optional<FileOperation> trash(FileSnapshot file) {
    return file.content().fingerprint().map(seen -> new TrashFile(file.path(), seen, false));
  }

  /** Moves a folder with the files that are shown in it. */
  static FileOperation moveFolder(WorkspaceSnapshot shown, Path folder, Path to) {
    return new MoveFolder(folder, to, seen(shown.files(), folder), false);
  }

  /** Puts a folder in the trash with the files that are shown in it. */
  static FileOperation trashFolder(WorkspaceSnapshot shown, Path folder) {
    return new TrashFolder(folder, seen(shown.files(), folder), false);
  }

  /** What the files in a folder held, out of all that are shown. */
  static Map<Path, Fingerprint> seen(Map<Path, FileSnapshot> shown, Path folder) {
    Map<Path, Fingerprint> seen = new TreeMap<>();
    shown.forEach((path, file) -> {
      if (path.startsWith(folder)) {
        file.content().fingerprint().ifPresent(content -> seen.put(path, content));
      }
    });
    return seen;
  }

  /**
   * The same operation, although the {@link WritePolicy} refuses it: the user has insisted. A
   * restoration and a new folder ask no policy.
   */
  default FileOperation overridingPolicy() {
    return switch (this) {
      case MoveFile(Path file, Path to, Fingerprint seen, _) -> new MoveFile(file, to, seen, true);
      case MoveFolder(Path folder, Path to, var seen, _) -> new MoveFolder(folder, to, seen, true);
      case TrashFile(Path file, Fingerprint seen, _) -> new TrashFile(file, seen, true);
      case TrashFolder(Path folder, var seen, _) -> new TrashFolder(folder, seen, true);
      case CreateFolder same -> same;
      case RestoreFile same -> same;
    };
  }
}
