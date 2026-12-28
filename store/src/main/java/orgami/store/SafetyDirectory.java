package orgami.store;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * The application directory as the backup vault and the journal share it (plan/ARCHITECTURE.md §9).
 * Both record here that they cannot write, and both refuse from then on: the workspace is read-only
 * until the directory is opened again, which starts with a recovery.
 *
 * <p>Like the vault and the journal, for one thread at a time.
 */
final class SafetyDirectory {
  private final FileOps ops;
  private final Path root;
  private final Set<Path> durable = new HashSet<>();
  private Optional<ReadOnly> readOnly = Optional.empty();

  /** Describes a directory that must exist. Nothing is read or written yet. */
  SafetyDirectory(FileOps ops, Path root) {
    this.ops = ops;
    this.root = root;
  }

  FileOps ops() {
    return ops;
  }

  Path resolve(String name) {
    return root.resolve(name);
  }

  /** Why nothing can be written in the workspace; empty while everything works. */
  Optional<ReadOnly> readOnly() {
    return readOnly;
  }

  /** Makes the workspace read-only. The first reason is kept. */
  ReadOnly refuse(ReadOnly.Part part, String reason) {
    if (readOnly.isEmpty()) {
      readOnly = Optional.of(new ReadOnly(part, reason));
    }
    return readOnly.get();
  }

  /**
   * Creates a directory if needed and makes its name durable. A directory found in place is flushed
   * too, once: the program that created it may have stopped before.
   */
  void ensure(Path directory) throws FileOpsException {
    boolean exists = exists(directory);
    if (!exists) {
      ops.createDirectory(directory);
    }
    if (!exists || !durable.contains(directory)) {
      ops.forceDirectory(directory.getParent());
      durable.add(directory);
    }
  }

  private boolean exists(Path directory) throws FileOpsException {
    try {
      if (ops.stat(ops.realPath(directory)).type() == FileStat.Type.DIRECTORY) {
        return true;
      }
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return false;
      }
      throw e;
    }
    throw new FileOpsException(
        FileOpsException.Kind.OTHER, "use", directory, "this is not a directory");
  }

  /** Fails if the system would not let this process write in the directory. */
  void requireWritable(Path directory) throws FileOpsException {
    if (!ops.isWritable(directory)) {
      throw new FileOpsException(
          FileOpsException.Kind.ACCESS_DENIED, "write in", directory, "it is write-protected");
    }
  }
}
