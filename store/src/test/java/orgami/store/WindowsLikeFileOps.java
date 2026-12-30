package orgami.store;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Takes from another {@link FileOps} what Windows does not have: permissions other than
 * "read-only", the identity of a file, the flush of a directory. It gives each file an owner and an
 * access list, set by the code for the real ones. A file that is open cannot be replaced, renamed
 * or deleted: another program has it open, or a thread of this one is in a call that looks at it.
 * May be used by several threads if the other {@link FileOps} may. Paths stay those of the system
 * that runs the tests.
 */
final class WindowsLikeFileOps implements FileOps {
  private static final Set<PosixFilePermission> READ_ONLY =
      PosixFilePermissions.fromString("r--------");
  private static final Set<PosixFilePermission> WRITABLE =
      PosixFilePermissions.fromString("rw-------");

  private final FileOps delegate;

  /** The files that another program holds open; a test changes them. */
  final Set<Path> open = ConcurrentHashMap.newKeySet();

  /** The files that calls of this program hold open now, once for each call. */
  private final List<Path> looks = new ArrayList<>();

  /** Runs while a file is open to be read or looked at. */
  volatile Consumer<Path> whileOpen = _ -> {};

  /** How often something was not done because a file was open. */
  final AtomicInteger refusals = new AtomicInteger();

  /** What every directory hands on to a new file: the user and others may read and write. */
  static final List<AclEntry> HANDED_ON =
      List.of(
          MemoryAccess.allow(MemoryAccess.USER, AclEntryPermission.values()),
          MemoryAccess.allow(
              MemoryAccess.TEAM, AclEntryPermission.READ_DATA, AclEntryPermission.WRITE_DATA));

  private final Map<Path, MemoryAccess> access = new ConcurrentHashMap<>();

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

  private interface Look<T> {
    T run() throws FileOpsException;
  }

  /** The delegate is asked without any lock: several threads look at a time. */
  private <T> T look(Path path, Look<T> look) throws FileOpsException {
    Path real;
    try {
      real = delegate.realPath(path);
    } catch (FileOpsException e) {
      real = path;
    }
    synchronized (looks) {
      looks.add(real);
    }
    try {
      whileOpen.accept(real);
      return look.run();
    } finally {
      synchronized (looks) {
        looks.remove(real);
      }
    }
  }

  private boolean isOpen(Path path) {
    return Stream.concat(open.stream(), looks.stream()).anyMatch(held -> held.startsWith(path));
  }

  private interface Change {
    void run() throws FileOpsException;
  }

  /** Nothing is opened between the check and the change. */
  private void change(String operation, List<Path> paths, FileOpsException.Kind kind, Change change)
      throws FileOpsException {
    synchronized (looks) {
      if (paths.stream().anyMatch(this::isOpen)) {
        refusals.incrementAndGet();
        throw new FileOpsException(kind, operation, paths.getFirst(), "a file is open");
      }
      change.run();
    }
  }

  @Override
  public byte[] read(Path file) throws FileOpsException {
    return look(file, () -> delegate.read(file));
  }

  @Override
  public byte[] read(Path file, long position, int length) throws FileOpsException {
    return look(file, () -> delegate.read(file, position, length));
  }

  @Override
  public FileStat stat(Path path) throws FileOpsException {
    FileStat stat = look(path, () -> delegate.stat(path));
    return new FileStat(
        stat.type(),
        stat.size(),
        stat.modified(),
        FileStat.NO_IDENTITY,
        stat.permissions().contains(PosixFilePermission.OWNER_WRITE) ? WRITABLE : READ_ONLY);
  }

  @Override
  public Instant created(Path path) throws FileOpsException {
    return look(path, () -> delegate.created(path));
  }

  @Override
  public Path realPath(Path path) throws FileOpsException {
    return look(path, () -> delegate.realPath(path));
  }

  @Override
  public String readLink(Path link) throws FileOpsException {
    return delegate.readLink(link);
  }

  @Override
  public boolean isWritable(Path path) {
    try {
      return look(path, () -> delegate.isWritable(path));
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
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
  public void createSymbolicLink(Path link, String target) throws FileOpsException {
    delegate.createSymbolicLink(link, target);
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
  public void setCreated(Path file, Instant created) throws FileOpsException {
    delegate.setCreated(file, created);
  }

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
    change(
        "move",
        List.of(source, target),
        FileOpsException.Kind.IN_USE,
        () -> delegate.move(source, target));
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
    change(
        "rename",
        List.of(source),
        FileOpsException.Kind.IN_USE,
        () -> delegate.rename(source, target));
    // Removed first: the two are one key where paths ignore the letter case.
    MemoryAccess own = access(source);
    access.remove(source);
    access.put(target, own);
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
    change("delete", List.of(file), FileOpsException.Kind.OTHER, () -> delegate.delete(file));
    access.remove(file);
  }
}
