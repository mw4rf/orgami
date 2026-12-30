package orgami.store;

import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Takes from another {@link FileOps} what Windows does not have: permissions other than
 * "read-only", the identity of a file, the flush of a directory. A file that another program holds
 * open cannot be replaced or deleted. Paths stay those of the system that runs the tests.
 */
final class WindowsLikeFileOps implements FileOps {
  private static final Set<PosixFilePermission> READ_ONLY =
      PosixFilePermissions.fromString("r--------");
  private static final Set<PosixFilePermission> WRITABLE =
      PosixFilePermissions.fromString("rw-------");

  private final FileOps delegate;

  /** The files that another program holds open; a test changes them. */
  final Set<Path> open = new HashSet<>();

  WindowsLikeFileOps(FileOps delegate) {
    this.delegate = delegate;
  }

  @Override
  public boolean posix() {
    return false;
  }

  @Override
  public byte[] read(Path file) throws FileOpsException {
    return delegate.read(file);
  }

  @Override
  public FileStat stat(Path path) throws FileOpsException {
    FileStat stat = delegate.stat(path);
    return new FileStat(
        stat.type(),
        stat.size(),
        stat.modified(),
        FileStat.NO_IDENTITY,
        stat.permissions().contains(PosixFilePermission.OWNER_WRITE) ? WRITABLE : READ_ONLY);
  }

  @Override
  public Path realPath(Path path) throws FileOpsException {
    return delegate.realPath(path);
  }

  @Override
  public String readLink(Path link) throws FileOpsException {
    return delegate.readLink(link);
  }

  @Override
  public boolean isWritable(Path path) {
    return delegate.isWritable(path);
  }

  @Override
  public List<Path> list(Path directory) throws FileOpsException {
    return delegate.list(directory);
  }

  @Override
  public void create(Path file) throws FileOpsException {
    delegate.create(file);
  }

  @Override
  public void createDirectory(Path directory) throws FileOpsException {
    delegate.createDirectory(directory);
  }

  @Override
  public void append(Path file, byte[] bytes) throws FileOpsException {
    delegate.append(file, bytes);
  }

  @Override
  public void setPermissions(Path file, Set<PosixFilePermission> permissions) {}

  @Override
  public void force(Path file) throws FileOpsException {
    delegate.force(file);
  }

  /** The names stay where a power loss can take them. */
  @Override
  public void forceDirectory(Path directory) throws FileOpsException {
    if (delegate.stat(delegate.realPath(directory)).type() != FileStat.Type.DIRECTORY) {
      throw new FileOpsException(
          FileOpsException.Kind.OTHER, "flush directory", directory, "not a directory");
    }
  }

  @Override
  public void move(Path source, Path target) throws FileOpsException {
    if (open.contains(source) || open.contains(target)) {
      throw new FileOpsException(
          FileOpsException.Kind.IN_USE, "move", source, "a file is open in another program");
    }
    delegate.move(source, target);
  }

  @Override
  public void delete(Path file) throws FileOpsException {
    if (open.contains(file)) {
      throw new FileOpsException(
          FileOpsException.Kind.OTHER, "delete", file, "the file is open in another program");
    }
    delegate.delete(file);
  }
}
