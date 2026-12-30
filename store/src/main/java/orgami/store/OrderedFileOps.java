package orgami.store;

import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Keeps this program from being the one that holds a file open when it replaces it. Windows refuses
 * to replace, rename or remove what anything holds open, and for it a mere look at the size of a
 * file is an opening too. A write is never tried again (plan/SAFETY.md §10), so it must not meet a
 * scan of the workspace, or the reading of the file that was just written.
 *
 * <p>Each such call waits for the calls of this program that have begun to look at the file, and
 * those that come later wait for it. If the system refuses it then, another program has the file
 * open, and the failure is reported at once.
 *
 * <p>A file is told by its real path, which {@link #read} and {@link #list} therefore expect. The
 * other looks are short and may go through a link: they are ordered with the replacement of any
 * file.
 */
final class OrderedFileOps implements FileOps {
  private static final FileOps SYSTEM = of(new RealFileOps());

  private final FileOps delegate;
  private final FileTurns turns;

  OrderedFileOps(FileOps delegate, FileTurns turns) {
    this.delegate = delegate;
    this.turns = turns;
  }

  /** The files of the machine, for everything in this program that looks at those of the user. */
  static FileOps system() {
    return SYSTEM;
  }

  /** With POSIX, whoever has a file open keeps it as it was: nothing needs an order. */
  static FileOps of(FileOps delegate) {
    return delegate.posix() ? delegate : new OrderedFileOps(delegate, new FileTurns());
  }

  private interface Call<T> {
    T run() throws FileOpsException;
  }

  private interface Change {
    void run() throws FileOpsException;
  }

  private <T> T look(Optional<Path> file, Call<T> call) throws FileOpsException {
    try (Turn _ = turns.look(file)) {
      return call.run();
    }
  }

  private <T> T lookAnywhere(Call<T> call) throws FileOpsException {
    return look(Optional.empty(), call);
  }

  private void change(Change change, Path... files) throws FileOpsException {
    try (Turn _ = turns.alone(files)) {
      change.run();
    }
  }

  @Override
  public Turn alone(Path file) {
    return turns.alone(file);
  }

  @Override
  public boolean posix() {
    return delegate.posix();
  }

  @Override
  public byte[] read(Path file) throws FileOpsException {
    return look(Optional.of(file), () -> delegate.read(file));
  }

  @Override
  public byte[] read(Path file, long position, int length) throws FileOpsException {
    return look(Optional.of(file), () -> delegate.read(file, position, length));
  }

  @Override
  public FileStat stat(Path path) throws FileOpsException {
    return lookAnywhere(() -> delegate.stat(path));
  }

  @Override
  public Instant created(Path path) throws FileOpsException {
    return lookAnywhere(() -> delegate.created(path));
  }

  @Override
  public Path realPath(Path path) throws FileOpsException {
    return lookAnywhere(() -> delegate.realPath(path));
  }

  @Override
  public String readLink(Path link) throws FileOpsException {
    return lookAnywhere(() -> delegate.readLink(link));
  }

  @Override
  public boolean isWritable(Path path) {
    try (Turn _ = turns.look(Optional.empty())) {
      return delegate.isWritable(path);
    }
  }

  @Override
  public List<Path> list(Path directory) throws FileOpsException {
    return look(Optional.of(directory), () -> delegate.list(directory));
  }

  @Override
  public boolean keepsAccess(Path directory) throws FileOpsException {
    return lookAnywhere(() -> delegate.keepsAccess(directory));
  }

  @Override
  public boolean sameFile(Path one, Path other) throws FileOpsException {
    return lookAnywhere(() -> delegate.sameFile(one, other));
  }

  @Override
  public boolean sameVolume(Path one, Path other) throws FileOpsException {
    return lookAnywhere(() -> delegate.sameVolume(one, other));
  }

  @Override
  public void createLike(Path file, Path model) throws FileOpsException {
    // It opens the model, to read who may use it.
    lookAnywhere(() -> {
      delegate.createLike(file, model);
      return file;
    });
  }

  @Override
  public void move(Path source, Path target) throws FileOpsException {
    change(() -> delegate.move(source, target), source, target);
  }

  @Override
  public void rename(Path source, Path target) throws FileOpsException {
    change(() -> delegate.rename(source, target), source, target);
  }

  @Override
  public void delete(Path file) throws FileOpsException {
    change(() -> delegate.delete(file), file);
  }

  @Override
  public void deleteDirectory(Path directory) throws FileOpsException {
    change(() -> delegate.deleteDirectory(directory), directory);
  }

  // What follows neither replaces a file nor opens one that another thread replaces: it is done to
  // temp files and to those of the application, by the thread that they belong to.

  @Override
  public void link(Path file, Path name) throws FileOpsException {
    delegate.link(file, name);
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
  public void createSymbolicLink(Path link, String target) throws FileOpsException {
    delegate.createSymbolicLink(link, target);
  }

  @Override
  public void append(Path file, byte[] bytes) throws FileOpsException {
    delegate.append(file, bytes);
  }

  @Override
  public void setPermissions(Path file, Set<PosixFilePermission> permissions)
      throws FileOpsException {
    delegate.setPermissions(file, permissions);
  }

  @Override
  public void setCreated(Path file, Instant created) throws FileOpsException {
    delegate.setCreated(file, created);
  }

  @Override
  public void force(Path file) throws FileOpsException {
    delegate.force(file);
  }

  @Override
  public void forceDirectory(Path directory) throws FileOpsException {
    delegate.forceDirectory(directory);
  }
}
