package orgami.store;

import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Passes calls on, records them, and makes chosen ones fail or stop the program. */
class StepFileOps implements FileOps {
  /** What happens to one call. */
  enum Action {
    PASS,
    FAIL_WITHOUT_EFFECT,
    /** For {@code append}: half of the bytes are written. For any other call: no effect. */
    FAIL_HALFWAY,
    FAIL_AFTER_EFFECT,
    STOP_BEFORE,
    /** For {@code append}: half of the bytes are written. For any other call: no effect. */
    STOP_HALFWAY;

    boolean stops() {
      return this == STOP_BEFORE || this == STOP_HALFWAY;
    }
  }

  /** Chooses what happens to a call, from its index and its name. */
  interface Script {
    Action at(int index, String call);
  }

  /** The program is dead: no later call, clean-up included, has any effect. */
  static final class Stopped extends Error {
    private static final long serialVersionUID = 1L;
  }

  private interface Call<T> {
    T run() throws FileOpsException;
  }

  final List<String> calls = new ArrayList<>();
  private final FileOps delegate;
  private final Script script;
  private boolean stopped;

  StepFileOps(FileOps delegate, Script script) {
    this.delegate = delegate;
    this.script = script;
  }

  /** Called after each call that had its effect; lets a test play another program. */
  void after(String call) {}

  private <T> T step(String name, Path path, Call<T> call, Call<?> half) throws FileOpsException {
    if (stopped) {
      throw new Stopped();
    }
    Action action = script.at(calls.size(), name);
    calls.add(name);
    if (action == Action.FAIL_HALFWAY || action == Action.STOP_HALFWAY) {
      half.run();
    }
    if (action.stops()) {
      stopped = true;
      throw new Stopped();
    }
    if (action == Action.FAIL_WITHOUT_EFFECT || action == Action.FAIL_HALFWAY) {
      throw injected(name, path);
    }
    T result = call.run();
    after(name);
    if (action == Action.FAIL_AFTER_EFFECT) {
      throw injected(name, path);
    }
    return result;
  }

  private <T> T step(String name, Path path, Call<T> call) throws FileOpsException {
    return step(name, path, call, () -> null);
  }

  private static FileOpsException injected(String name, Path path) {
    return new FileOpsException(FileOpsException.Kind.OTHER, name, path, "injected failure");
  }

  @Override
  public byte[] read(Path file) throws FileOpsException {
    return step("read", file, () -> delegate.read(file));
  }

  @Override
  public FileStat stat(Path path) throws FileOpsException {
    return step("stat", path, () -> delegate.stat(path));
  }

  @Override
  public Path realPath(Path path) throws FileOpsException {
    return step("realPath", path, () -> delegate.realPath(path));
  }

  @Override
  public boolean isWritable(Path path) {
    try {
      return step("isWritable", path, () -> delegate.isWritable(path));
    } catch (FileOpsException e) {
      return false;
    }
  }

  @Override
  public List<Path> list(Path directory) throws FileOpsException {
    return step("list", directory, () -> delegate.list(directory));
  }

  @Override
  public void create(Path file) throws FileOpsException {
    step(
        "create",
        file,
        () -> {
          delegate.create(file);
          return null;
        });
  }

  @Override
  public void createDirectory(Path directory) throws FileOpsException {
    step(
        "createDirectory",
        directory,
        () -> {
          delegate.createDirectory(directory);
          return null;
        });
  }

  @Override
  public void append(Path file, byte[] bytes) throws FileOpsException {
    step(
        "append",
        file,
        () -> {
          delegate.append(file, bytes);
          return null;
        },
        () -> {
          delegate.append(file, Arrays.copyOf(bytes, bytes.length / 2));
          return null;
        });
  }

  @Override
  public void setPermissions(Path file, Set<PosixFilePermission> permissions)
      throws FileOpsException {
    step(
        "setPermissions",
        file,
        () -> {
          delegate.setPermissions(file, permissions);
          return null;
        });
  }

  @Override
  public void force(Path file) throws FileOpsException {
    step(
        "force",
        file,
        () -> {
          delegate.force(file);
          return null;
        });
  }

  @Override
  public void forceDirectory(Path directory) throws FileOpsException {
    step(
        "forceDirectory",
        directory,
        () -> {
          delegate.forceDirectory(directory);
          return null;
        });
  }

  @Override
  public void move(Path source, Path target) throws FileOpsException {
    step(
        "move",
        source,
        () -> {
          delegate.move(source, target);
          return null;
        });
  }

  @Override
  public void delete(Path file) throws FileOpsException {
    step(
        "delete",
        file,
        () -> {
          delegate.delete(file);
          return null;
        });
  }
}
