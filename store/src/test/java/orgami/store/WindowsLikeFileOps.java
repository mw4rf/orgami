package orgami.store;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Takes from another {@link FileOps} what Windows does not have: permissions other than
 * "read-only", the identity of a file, the flush of a directory. It gives each file an owner and an
 * access list, set by the code for the real ones. A file that another program holds open cannot be
 * replaced or deleted. Paths stay those of the system that runs the tests.
 */
final class WindowsLikeFileOps implements FileOps {
  private static final Set<PosixFilePermission> READ_ONLY =
      PosixFilePermissions.fromString("r--------");
  private static final Set<PosixFilePermission> WRITABLE =
      PosixFilePermissions.fromString("rw-------");

  private final FileOps delegate;

  /** The files that another program holds open; a test changes them. */
  final Set<Path> open = new HashSet<>();

  /** What every directory hands on to a new file: the user and others may read and write. */
  static final List<AclEntry> HANDED_ON =
      List.of(
          MemoryAccess.allow(MemoryAccess.USER, AclEntryPermission.values()),
          MemoryAccess.allow(
              MemoryAccess.TEAM, AclEntryPermission.READ_DATA, AclEntryPermission.WRITE_DATA));

  private final Map<Path, MemoryAccess> access = new HashMap<>();

  /** False for a volume like FAT. */
  boolean hasAccessLists = true;

  Function<Path, MemoryAccess.Habit> habitOf = _ -> MemoryAccess.Habit.OBEYS;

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

  /** The access to a file that is there. */
  MemoryAccess access(Path file) {
    return access.computeIfAbsent(file, path -> new MemoryAccess(HANDED_ON, habitOf.apply(path)));
  }

  private interface Rule {
    void apply(MemoryAccess made) throws IOException;
  }

  private void give(Path made, Rule rule) throws FileOpsException {
    access.remove(made);
    if (hasAccessLists) {
      try {
        rule.apply(access(made));
      } catch (IOException e) {
        throw new FileOpsException(FileOpsException.Kind.OTHER, "create", made, e.getMessage(), e);
      }
    }
  }

  @Override
  public void create(Path file) throws FileOpsException {
    delegate.create(file);
    give(file, RealFileOps::makePrivate);
  }

  @Override
  public void createDirectory(Path directory) throws FileOpsException {
    delegate.createDirectory(directory);
    give(directory, RealFileOps::makePrivateDirectory);
  }

  @Override
  public void createLike(Path file, Path model) throws FileOpsException {
    delegate.create(file);
    give(file, made -> RealFileOps.copyAccess(access(model), made));
  }

  @Override
  public boolean keepsAccess(Path directory) {
    return hasAccessLists;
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
    access.put(target, access(source));
    access.remove(source);
  }

  @Override
  public void link(Path file, Path name) throws FileOpsException {
    delegate.link(file, name);
    access.put(name, access(file));
  }

  @Override
  public boolean sameFile(Path one, Path other) throws FileOpsException {
    return delegate.sameFile(one, other);
  }

  @Override
  public void rename(Path source, Path target) throws FileOpsException {
    if (open.stream().anyMatch(path -> path.startsWith(source))) {
      throw new FileOpsException(
          FileOpsException.Kind.IN_USE, "rename", source, "a file is open in another program");
    }
    delegate.rename(source, target);
    access.put(target, access(source));
    access.remove(source);
  }

  @Override
  public boolean sameVolume(Path one, Path other) throws FileOpsException {
    return delegate.sameVolume(one, other);
  }

  @Override
  public void deleteDirectory(Path directory) throws FileOpsException {
    delegate.deleteDirectory(directory);
    access.remove(directory);
  }

  @Override
  public void delete(Path file) throws FileOpsException {
    if (open.contains(file)) {
      throw new FileOpsException(
          FileOpsException.Kind.OTHER, "delete", file, "the file is open in another program");
    }
    delegate.delete(file);
    access.remove(file);
  }
}
