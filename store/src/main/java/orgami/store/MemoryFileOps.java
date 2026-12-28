package orgami.store;

import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * {@link FileOps} in memory, for tests: time comes from the caller, and a power loss can be
 * simulated at any moment with {@link #afterPowerLoss}.
 *
 * <p>Two states are kept: what running programs see, and what has reached the drive for certain.
 * {@link #force} and {@link #forceDirectory} bring the second up to date with the first, each for
 * its own part only. The {@code put} methods and {@link #setModified} are not part of {@link
 * FileOps}: they set a scene or play another program, and take effect on the drive at once.
 *
 * <p>Permissions are those of the owner; the right to traverse a directory is not checked.
 */
final class MemoryFileOps implements FileOps {
  private static final Set<PosixFilePermission> PRIVATE_FILE =
      PosixFilePermissions.fromString("rw-------");
  private static final Set<PosixFilePermission> PRIVATE_DIRECTORY =
      PosixFilePermissions.fromString("rwx------");
  private static final int MAX_LINKS = 32;

  private static final class Node {
    final FileStat.Type type;
    final long identity;
    Instant modified;
    Set<PosixFilePermission> permissions;
    Set<PosixFilePermission> durablePermissions;
    byte[] content = {};
    byte[] durableContent = {};
    Path linkTarget;

    Node(
        FileStat.Type type, long identity, Instant modified, Set<PosixFilePermission> permissions) {
      this.type = type;
      this.identity = identity;
      this.modified = modified;
      this.permissions = permissions;
      this.durablePermissions = permissions;
    }

    void makeDurable() {
      durableContent = content;
      durablePermissions = permissions;
    }
  }

  /** A change to the names of one directory; a null node removes the name. */
  private record NameChange(Path directory, Map<Path, Node> names) {
    void applyTo(Map<Path, Node> state) {
      names.forEach((path, node) -> {
        if (node == null) {
          state.remove(path);
        } else {
          state.put(path, node);
        }
      });
    }
  }

  /** What a power loss leaves of the bytes and permissions that were never forced. */
  private enum Survival {
    NOTHING,
    HALF,
    EVERYTHING
  }

  private final InstantSource clock;
  private final Map<Path, Node> names = new TreeMap<>();
  private final Map<Path, Node> durableNames = new TreeMap<>();
  private final List<NameChange> pendingNames = new ArrayList<>();
  private long nextIdentity = 1;

  /** Creates a file system that holds only its root directory. */
  MemoryFileOps(InstantSource clock) {
    this.clock = clock;
    Path root = Path.of("/");
    Node node = newNode(FileStat.Type.DIRECTORY, PosixFilePermissions.fromString("rwxr-xr-x"));
    names.put(root, node);
    durableNames.put(root, node);
  }

  // Scene setting.

  /** Creates a directory and its missing parents. */
  synchronized void putDirectory(Path directory) {
    if (!names.containsKey(directory)) {
      putDirectory(directory.getParent());
      put(directory, newNode(FileStat.Type.DIRECTORY, PRIVATE_DIRECTORY));
    }
  }

  /** Puts a new file under this name, replacing what is there. The path must hold no link. */
  synchronized void putFile(Path file, byte[] content) {
    Node node = newNode(FileStat.Type.FILE, PosixFilePermissions.fromString("rw-r--r--"));
    node.content = content.clone();
    node.makeDurable();
    put(file, node);
  }

  /** Puts a symbolic link under this name; its target need not exist. */
  synchronized void putLink(Path link, Path target) {
    Node node = newNode(FileStat.Type.SYMBOLIC_LINK, PosixFilePermissions.fromString("rwxr-xr-x"));
    node.linkTarget = target;
    put(link, node);
  }

  /** Sets the modification time of a file without touching anything else. */
  synchronized void setModified(Path file, Instant modified) throws FileOpsException {
    find("set time of", file, true).modified = modified;
  }

  private void put(Path path, Node node) {
    changeNames(path.getParent(), singleton(path, node));
    flushNames(path.getParent());
  }

  // Power loss.

  /**
   * Returns every state the drive may be in if power is lost now. The names changed since they were
   * last forced survive up to some point in their order, possibly none or all of them; the bytes
   * appended since a file was last forced are lost, cut in the middle, or kept, whatever happened
   * to the names. This object is not modified.
   */
  synchronized List<MemoryFileOps> afterPowerLoss() {
    List<MemoryFileOps> states = new ArrayList<>();
    for (int kept = 0; kept <= pendingNames.size(); kept++) {
      for (Survival survival : Survival.values()) {
        states.add(survivor(kept, survival));
      }
    }
    return states;
  }

  private MemoryFileOps survivor(int keptNameChanges, Survival survival) {
    Map<Path, Node> kept = new TreeMap<>(durableNames);
    pendingNames.subList(0, keptNameChanges).forEach(change -> change.applyTo(kept));

    MemoryFileOps result = new MemoryFileOps(clock);
    result.nextIdentity = nextIdentity;
    Map<Node, Node> copies = new IdentityHashMap<>();
    // In path order, so that a directory comes before its entries: what it held is lost with it.
    kept.forEach((path, node) -> {
      if (path.getParent() == null || result.names.containsKey(path.getParent())) {
        Node copy = copies.computeIfAbsent(node, original -> survivor(original, survival));
        result.names.put(path, copy);
        result.durableNames.put(path, copy);
      }
    });
    return result;
  }

  private static Node survivor(Node node, Survival survival) {
    Node copy =
        new Node(
            node.type,
            node.identity,
            node.modified,
            survival == Survival.EVERYTHING ? node.permissions : node.durablePermissions);
    int durable = node.durableContent.length;
    int length =
        switch (survival) {
          case NOTHING -> durable;
          case HALF -> durable + (node.content.length - durable) / 2;
          case EVERYTHING -> node.content.length;
        };
    copy.content = Arrays.copyOf(node.content, length);
    copy.durableContent = copy.content;
    copy.linkTarget = node.linkTarget;
    return copy;
  }

  // FileOps.

  @Override
  public synchronized byte[] read(Path file) throws FileOpsException {
    Node node = findFile("read", file, true);
    require("read", file, node, PosixFilePermission.OWNER_READ);
    return node.content.clone();
  }

  @Override
  public synchronized FileStat stat(Path path) throws FileOpsException {
    Node node = find("stat", path, false);
    return new FileStat(
        node.type,
        node.content.length,
        node.modified,
        Long.toString(node.identity),
        node.permissions);
  }

  @Override
  public synchronized Path realPath(Path path) throws FileOpsException {
    Path resolved = resolve("resolve", path, true);
    find("resolve", resolved, false);
    return resolved;
  }

  @Override
  public synchronized boolean isWritable(Path path) {
    try {
      return find("stat", path, true).permissions.contains(PosixFilePermission.OWNER_WRITE);
    } catch (FileOpsException e) {
      return false;
    }
  }

  @Override
  public synchronized List<Path> list(Path directory) throws FileOpsException {
    Path resolved = resolve("list", directory, true);
    Node node = findDirectory("list", resolved);
    require("list", directory, node, PosixFilePermission.OWNER_READ);
    return names.keySet().stream()
        .filter(path -> resolved.equals(path.getParent()))
        .map(path -> directory.resolve(path.getFileName()))
        .toList();
  }

  @Override
  public synchronized void create(Path file) throws FileOpsException {
    createNode("create", file, FileStat.Type.FILE, PRIVATE_FILE);
  }

  @Override
  public synchronized void createDirectory(Path directory) throws FileOpsException {
    createNode("create directory", directory, FileStat.Type.DIRECTORY, PRIVATE_DIRECTORY);
  }

  private void createNode(
      String operation, Path path, FileStat.Type type, Set<PosixFilePermission> permissions)
      throws FileOpsException {
    Path resolved = resolve(operation, path, false);
    Path directory = writableDirectoryOf(operation, resolved);
    if (names.containsKey(resolved)) {
      throw new FileOpsException(
          FileOpsException.Kind.ALREADY_EXISTS, operation, path, "the name is taken");
    }
    changeNames(directory, singleton(resolved, newNode(type, permissions)));
  }

  @Override
  public synchronized void append(Path file, byte[] bytes) throws FileOpsException {
    Node node = findFile("append to", file, false);
    require("append to", file, node, PosixFilePermission.OWNER_WRITE);
    byte[] content = Arrays.copyOf(node.content, node.content.length + bytes.length);
    System.arraycopy(bytes, 0, content, node.content.length, bytes.length);
    node.content = content;
    node.modified = clock.instant();
  }

  @Override
  public synchronized void setPermissions(Path file, Set<PosixFilePermission> permissions)
      throws FileOpsException {
    find("set permissions of", file, true).permissions = Set.copyOf(permissions);
  }

  @Override
  public synchronized void force(Path file) throws FileOpsException {
    Node node = findFile("flush", file, true);
    require("flush", file, node, PosixFilePermission.OWNER_READ);
    node.makeDurable();
  }

  @Override
  public synchronized void forceDirectory(Path directory) throws FileOpsException {
    Path resolved = resolve("flush directory", directory, true);
    Node node = findDirectory("flush directory", resolved);
    require("flush directory", directory, node, PosixFilePermission.OWNER_READ);
    flushNames(resolved);
  }

  @Override
  public synchronized void move(Path source, Path target) throws FileOpsException {
    Path directory = source.toAbsolutePath().getParent();
    if (directory == null || !directory.equals(target.toAbsolutePath().getParent())) {
      throw other("move", source, "the target is in another directory");
    }
    Path from = resolve("move", source, false);
    Path to = resolve("move", target, false);
    Node node = findNotDirectory("move", from);
    Path resolvedDirectory = writableDirectoryOf("move", from);
    if (names.containsKey(to)) {
      findNotDirectory("move", to);
    }
    if (!from.equals(to)) {
      Map<Path, Node> change = singleton(from, null);
      change.put(to, node);
      changeNames(resolvedDirectory, change);
    }
  }

  @Override
  public synchronized void delete(Path file) throws FileOpsException {
    Path resolved = resolve("delete", file, false);
    findNotDirectory("delete", resolved);
    changeNames(writableDirectoryOf("delete", resolved), singleton(resolved, null));
  }

  // Names.

  private Node newNode(FileStat.Type type, Set<PosixFilePermission> permissions) {
    return new Node(type, nextIdentity++, clock.instant(), permissions);
  }

  private static Map<Path, Node> singleton(Path path, Node node) {
    Map<Path, Node> change = new TreeMap<>();
    change.put(path, node);
    return change;
  }

  private void changeNames(Path directory, Map<Path, Node> change) {
    NameChange nameChange = new NameChange(directory, change);
    nameChange.applyTo(names);
    pendingNames.add(nameChange);
    names.get(directory).modified = clock.instant();
  }

  private void flushNames(Path directory) {
    pendingNames.removeIf(change -> {
      boolean inside = change.directory().equals(directory);
      if (inside) {
        change.applyTo(durableNames);
      }
      return inside;
    });
  }

  /**
   * Resolves the symbolic links of a path, the last element included if {@code followLast}. The
   * last element need not exist.
   */
  private Path resolve(String operation, Path path, boolean followLast) throws FileOpsException {
    Path rest = path.toAbsolutePath();
    Path current = rest.getRoot();
    int links = 0;
    int index = 0;
    while (index < rest.getNameCount()) {
      String name = rest.getName(index).toString();
      index++;
      if (name.equals(".")) {
        continue;
      }
      if (name.equals("..")) {
        current = current.getParent() == null ? current : current.getParent();
        continue;
      }
      Path next = current.resolve(name);
      boolean last = index == rest.getNameCount();
      Node node = names.get(next);
      if (node == null && !last) {
        throw new FileOpsException(
            FileOpsException.Kind.NOT_FOUND, operation, path, "no such file");
      }
      if (node != null && !last && node.type == FileStat.Type.FILE) {
        throw other(operation, path, "a file stands where a directory is needed");
      }
      if (node == null || node.type != FileStat.Type.SYMBOLIC_LINK || (last && !followLast)) {
        current = next;
        continue;
      }
      if (++links > MAX_LINKS) {
        throw other(operation, path, "too many symbolic links");
      }
      Path target = current.resolve(node.linkTarget);
      rest = last ? target : target.resolve(rest.subpath(index, rest.getNameCount()));
      current = rest.getRoot();
      index = 0;
    }
    return current;
  }

  private Node find(String operation, Path path, boolean followLast) throws FileOpsException {
    Node node = names.get(resolve(operation, path, followLast));
    if (node == null) {
      throw new FileOpsException(FileOpsException.Kind.NOT_FOUND, operation, path, "no such file");
    }
    return node;
  }

  private Node findFile(String operation, Path path, boolean followLast) throws FileOpsException {
    Node node = find(operation, path, followLast);
    if (node.type != FileStat.Type.FILE) {
      throw other(operation, path, "not a regular file");
    }
    return node;
  }

  private Node findDirectory(String operation, Path path) throws FileOpsException {
    Node node = find(operation, path, true);
    if (node.type != FileStat.Type.DIRECTORY) {
      throw other(operation, path, "not a directory");
    }
    return node;
  }

  private Node findNotDirectory(String operation, Path path) throws FileOpsException {
    Node node = find(operation, path, false);
    if (node.type == FileStat.Type.DIRECTORY) {
      throw other(operation, path, "this is a directory");
    }
    return node;
  }

  private Path writableDirectoryOf(String operation, Path path) throws FileOpsException {
    Path directory = path.getParent();
    if (directory == null) {
      throw other(operation, path, "this is the root directory");
    }
    Node node = findDirectory(operation, directory);
    require(operation, path, node, PosixFilePermission.OWNER_WRITE);
    return directory;
  }

  private static void require(
      String operation, Path path, Node node, PosixFilePermission permission)
      throws FileOpsException {
    if (!node.permissions.contains(permission)) {
      throw new FileOpsException(
          FileOpsException.Kind.ACCESS_DENIED, operation, path, "access denied");
    }
  }

  private static FileOpsException other(String operation, Path path, String reason) {
    return new FileOpsException(FileOpsException.Kind.OTHER, operation, path, reason);
  }
}
