package orgami.store;

import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Passes calls on to another {@link FileOps}, records them, and makes chosen ones fail or stop the
 * program (plan/TESTING.md §6). For tests; over a {@link MemoryFileOps}, a stop can be followed by
 * {@link MemoryFileOps#afterPowerLoss}.
 */
final class FaultyFileOps implements FileOps {
  /** The calls of {@link FileOps}. */
  enum Kind {
    READ,
    STAT,
    REAL_PATH,
    READ_LINK,
    IS_WRITABLE,
    LIST,
    CREATE,
    CREATE_DIRECTORY,
    APPEND,
    SET_PERMISSIONS,
    SET_CREATED,
    FORCE,
    FORCE_DIRECTORY,
    MOVE,
    LINK,
    SAME_FILE,
    RENAME,
    SAME_VOLUME,
    DELETE,
    DELETE_DIRECTORY;

    /** Tells whether the call changes what programs see. Flushing does not. */
    boolean mutates() {
      return switch (this) {
        case CREATE,
            CREATE_DIRECTORY,
            APPEND,
            SET_PERMISSIONS,
            SET_CREATED,
            MOVE,
            LINK,
            RENAME,
            DELETE,
            DELETE_DIRECTORY ->
            true;
        case READ,
            STAT,
            REAL_PATH,
            READ_LINK,
            IS_WRITABLE,
            LIST,
            FORCE,
            FORCE_DIRECTORY,
            SAME_FILE,
            SAME_VOLUME ->
            false;
      };
    }
  }

  /**
   * One call.
   *
   * @param index its rank, from 0
   * @param paths what it is about: source then target for a move, a link or a rename, one path
   *     otherwise
   */
  record Call(int index, Kind kind, List<Path> paths) {
    Path path() {
      return paths.getFirst();
    }
  }

  /** What happens to one call. */
  enum Action {
    PASS,
    FAIL_WITHOUT_EFFECT,
    /** Half of the bytes of an {@code append} are written. For any other call: no effect. */
    FAIL_HALFWAY,
    FAIL_AFTER_EFFECT,
    /** Like a stop after the full effect of the call before. */
    STOP_BEFORE,
    /** Half of the bytes of an {@code append} are written. For any other call: no effect. */
    STOP_HALFWAY;

    boolean stops() {
      return this == STOP_BEFORE || this == STOP_HALFWAY;
    }

    private boolean halfway() {
      return this == FAIL_HALFWAY || this == STOP_HALFWAY;
    }
  }

  /**
   * Chooses what happens to a call. Runs just before the call: a test can play another program
   * there, or refuse the call by throwing.
   */
  interface Script {
    Action at(Call call);
  }

  /**
   * The program is dead: this call and every later one, clean-up included, have no effect. An
   * error, so that no handler of the code under test takes it for a failure.
   */
  static final class Stopped extends Error {
    private static final long serialVersionUID = 1L;
  }

  private interface Body<T> {
    T run() throws FileOpsException;
  }

  private interface Effect {
    void run() throws FileOpsException;
  }

  private final List<Call> calls = new ArrayList<>();
  private final FileOps delegate;
  private final Script script;
  private boolean stopped;

  FaultyFileOps(FileOps delegate, Script script) {
    this.delegate = delegate;
    this.script = script;
  }

  /** A script that applies the action to every call that matches. */
  static Script when(Predicate<Call> chosen, Action action) {
    return call -> chosen.test(call) ? action : Action.PASS;
  }

  /** The calls made so far, the failed ones and the one that stopped the program included. */
  List<Call> calls() {
    return List.copyOf(calls);
  }

  private <T> T step(Kind kind, List<Path> paths, Body<T> body, Effect half)
      throws FileOpsException {
    if (stopped) {
      throw new Stopped();
    }
    Call call = new Call(calls.size(), kind, paths);
    calls.add(call);
    Action action = script.at(call);
    if (action.halfway()) {
      half.run();
    }
    if (action.stops()) {
      stopped = true;
      throw new Stopped();
    }
    if (action == Action.FAIL_WITHOUT_EFFECT || action == Action.FAIL_HALFWAY) {
      throw injected(call);
    }
    T result = body.run();
    if (action == Action.FAIL_AFTER_EFFECT) {
      throw injected(call);
    }
    return result;
  }

  private <T> T get(Kind kind, Path path, Body<T> body) throws FileOpsException {
    return step(kind, List.of(path), body, () -> {});
  }

  private void run(Kind kind, Path path, Effect effect) throws FileOpsException {
    run(kind, List.of(path), effect, () -> {});
  }

  private void run(Kind kind, List<Path> paths, Effect effect, Effect half)
      throws FileOpsException {
    step(
        kind,
        paths,
        () -> {
          effect.run();
          return null;
        },
        half);
  }

  private static FileOpsException injected(Call call) {
    return new FileOpsException(
        FileOpsException.Kind.OTHER, call.kind().name(), call.path(), "injected failure");
  }

  /** Not a call of the file system: not recorded. */
  @Override
  public boolean posix() {
    return delegate.posix();
  }

  @Override
  public byte[] read(Path file) throws FileOpsException {
    return get(Kind.READ, file, () -> delegate.read(file));
  }

  @Override
  public byte[] read(Path file, long position, int length) throws FileOpsException {
    return get(Kind.READ, file, () -> delegate.read(file, position, length));
  }

  @Override
  public FileStat stat(Path path) throws FileOpsException {
    return get(Kind.STAT, path, () -> delegate.stat(path));
  }

  @Override
  public Instant created(Path path) throws FileOpsException {
    return get(Kind.STAT, path, () -> delegate.created(path));
  }

  @Override
  public Path realPath(Path path) throws FileOpsException {
    return get(Kind.REAL_PATH, path, () -> delegate.realPath(path));
  }

  @Override
  public String readLink(Path link) throws FileOpsException {
    return get(Kind.READ_LINK, link, () -> delegate.readLink(link));
  }

  @Override
  public boolean isWritable(Path path) {
    try {
      return get(Kind.IS_WRITABLE, path, () -> delegate.isWritable(path));
    } catch (FileOpsException e) {
      return false;
    }
  }

  @Override
  public List<Path> list(Path directory) throws FileOpsException {
    return get(Kind.LIST, directory, () -> delegate.list(directory));
  }

  @Override
  public void create(Path file) throws FileOpsException {
    run(Kind.CREATE, file, () -> delegate.create(file));
  }

  @Override
  public void createLike(Path file, Path model) throws FileOpsException {
    run(Kind.CREATE, file, () -> delegate.createLike(file, model));
  }

  /** Not recorded: no step of a write asks for it. */
  @Override
  public boolean keepsAccess(Path directory) throws FileOpsException {
    return delegate.keepsAccess(directory);
  }

  @Override
  public void createDirectory(Path directory) throws FileOpsException {
    run(Kind.CREATE_DIRECTORY, directory, () -> delegate.createDirectory(directory));
  }

  @Override
  public void createSymbolicLink(Path link, String target) throws FileOpsException {
    run(Kind.CREATE, link, () -> delegate.createSymbolicLink(link, target));
  }

  @Override
  public void append(Path file, byte[] bytes) throws FileOpsException {
    run(
        Kind.APPEND,
        List.of(file),
        () -> delegate.append(file, bytes),
        () -> delegate.append(file, Arrays.copyOf(bytes, bytes.length / 2)));
  }

  @Override
  public void setPermissions(Path file, Set<PosixFilePermission> permissions)
      throws FileOpsException {
    run(Kind.SET_PERMISSIONS, file, () -> delegate.setPermissions(file, permissions));
  }

  @Override
  public void setCreated(Path file, Instant created) throws FileOpsException {
    run(Kind.SET_CREATED, file, () -> delegate.setCreated(file, created));
  }

  @Override
  public void force(Path file) throws FileOpsException {
    run(Kind.FORCE, file, () -> delegate.force(file));
  }

  @Override
  public void forceDirectory(Path directory) throws FileOpsException {
    run(Kind.FORCE_DIRECTORY, directory, () -> delegate.forceDirectory(directory));
  }

  @Override
  public void move(Path source, Path target) throws FileOpsException {
    run(Kind.MOVE, List.of(source, target), () -> delegate.move(source, target), () -> {});
  }

  @Override
  public void link(Path file, Path name) throws FileOpsException {
    run(Kind.LINK, List.of(file, name), () -> delegate.link(file, name), () -> {});
  }

  @Override
  public boolean sameFile(Path one, Path other) throws FileOpsException {
    return step(Kind.SAME_FILE, List.of(one, other), () -> delegate.sameFile(one, other), () -> {});
  }

  @Override
  public void rename(Path source, Path target) throws FileOpsException {
    run(Kind.RENAME, List.of(source, target), () -> delegate.rename(source, target), () -> {});
  }

  @Override
  public boolean sameVolume(Path one, Path other) throws FileOpsException {
    return step(
        Kind.SAME_VOLUME, List.of(one, other), () -> delegate.sameVolume(one, other), () -> {});
  }

  @Override
  public void deleteDirectory(Path directory) throws FileOpsException {
    run(Kind.DELETE_DIRECTORY, directory, () -> delegate.deleteDirectory(directory));
  }

  @Override
  public void delete(Path file) throws FileOpsException {
    run(Kind.DELETE, file, () -> delegate.delete(file));
  }
}
