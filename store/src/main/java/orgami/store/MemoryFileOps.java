package orgami.store;

import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.IntStream;

/**
 * {@link FileOps} in memory, for tests: time comes from the caller, and a power loss can be
 * simulated at any moment with {@link #afterPowerLoss}.
 *
 * <p>Two states are kept: what running programs see, and what has reached the drive for certain.
 * {@link #force} and {@link #forceDirectory} bring the second up to date with the first, each for
 * its own part only. The {@code put} methods, {@link #rewriteFile} and {@link #setModified} are not
 * part of {@link FileOps}: they set a scene or play another program, and take effect on the drive
 * at once.
 *
 * <p>A {@link #rename} between two directories is one change of both, as on a file system with a
 * journal: a power loss keeps all of it or nothing, and flushing one of the directories keeps it.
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
    Instant created;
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
      this.created = modified;
      this.permissions = permissions;
      this.durablePermissions = permissions;
    }

    /** Arrays are never modified once in a node: they can be shared. */
    Node copy() {
      Node copy = new Node(type, identity, modified, permissions);
      copy.created = created;
      copy.durablePermissions = durablePermissions;
      copy.content = content;
      copy.durableContent = durableContent;
      copy.linkTarget = linkTarget;
      return copy;
    }

    void makeDurable() {
      durableContent = content;
      durablePermissions = permissions;
    }
  }

  /**
   * A change to the names of one directory, or of two: some go, then some come. Where paths ignore
   * the letter case, one name may do both, and the new letters are those that stay.
   */
  private record NameChange(Set<Path> directories, Set<Path> gone, Map<Path, Node> come) {
    void applyTo(Map<Path, Node> state) {
      gone.forEach(state::remove);
      come.forEach((path, node) -> {
        state.remove(path);
        state.put(path, node);
      });
    }
  }

  /** The most states {@link #afterPowerLoss} returns; beyond, it fails rather than sample. */
  static final int MAX_POWER_LOSS_STATES = 10_000;

  private final InstantSource clock;
  private final TreeMap<Path, Node> names = new TreeMap<>();
  private final Map<Path, Node> durableNames = new TreeMap<>();
  private final List<NameChange> pendingNames = new ArrayList<>();
  private final Set<Path> volumes = new TreeSet<>();
  private boolean links = true;
  private long nextIdentity = 1;

  /** Creates a file system that holds only its root directory. */
  MemoryFileOps(InstantSource clock) {
    this.clock = clock;
    putRoot(Path.of("/").toAbsolutePath());
  }

  // Scene setting.

  /** Adds a root directory: on Windows, each drive has one. */
  synchronized void putRoot(Path root) {
    if (!names.containsKey(root)) {
      Node node = newNode(FileStat.Type.DIRECTORY, PosixFilePermissions.fromString("rwxr-xr-x"));
      names.put(root, node);
      durableNames.put(root, node);
    }
  }

  /** Creates a directory and its missing parents, below a root that is there. */
  synchronized void putDirectory(Path directory) {
    if (!names.containsKey(directory)) {
      if (directory.getParent() == null) {
        throw new IllegalArgumentException("below no root of this file system: " + directory);
      }
      putDirectory(directory.getParent());
      put(directory, newNode(FileStat.Type.DIRECTORY, PRIVATE_DIRECTORY));
    }
  }

  /** Has no hard link be made any more, as on FAT. */
  synchronized void refuseLinks() {
    links = false;
  }

  /** Has what is below a directory be another volume. */
  synchronized void putVolume(Path directory) {
    putDirectory(directory);
    volumes.add(directory);
  }

  /**
   * Puts a new file under this name, with its folders, replacing what is there. The path must hold
   * no link.
   */
  synchronized void putFile(Path file, byte[] content) {
    putDirectory(file.getParent());
    Node node = newNode(FileStat.Type.FILE, PosixFilePermissions.fromString("rw-r--r--"));
    node.content = content.clone();
    node.makeDurable();
    put(file, node);
  }

  /**
   * Rewrites a file in place, as a program that opens it for writing does: it stays the same file.
   */
  synchronized void rewriteFile(Path file, byte[] content) throws FileOpsException {
    Node node = findFile("rewrite", file, true);
    node.content = content.clone();
    node.modified = clock.instant();
    node.makeDurable();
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
    changeNames(path.getParent(), Set.of(), Map.of(path, node));
    flushNames(path.getParent());
  }

  // Power loss.

  /**
   * Returns every state the drive may be in if power is lost now. This object is not modified.
   *
   * <p>Each directory and each file has its own fate, whatever happened to the others. The changes
   * to the names of a directory since it was last forced survive up to some point in their order,
   * possibly none or all of them; a rename between two directories is lost or kept in both. The
   * bytes appended to a file since it was last forced are lost, cut in the middle, or kept; new
   * permissions survive with all of the bytes only.
   *
   * <p>The number of states is the product, over the directories, of one plus their pending
   * changes, times three at most for each file that kept a name and was not forced. Fates that come
   * to the same are counted once. Forcing keeps the product small; a scenario that exceeds {@link
   * #MAX_POWER_LOSS_STATES} is refused with an {@link IllegalStateException}. The first state is
   * the one where the least survives.
   */
  synchronized List<MemoryFileOps> afterPowerLoss() {
    List<MemoryFileOps> states = new ArrayList<>();
    for (Map<Path, Node> kept : survivingNames()) {
      List<Node> files = List.copyOf(new LinkedHashSet<>(kept.values()));
      for (List<Node> fates : product(files.stream().map(MemoryFileOps::fates).toList())) {
        Map<Node, Node> copies = new IdentityHashMap<>();
        for (int i = 0; i < files.size(); i++) {
          copies.put(files.get(i), fates.get(i));
        }
        MemoryFileOps state = new MemoryFileOps(clock);
        state.nextIdentity = nextIdentity;
        state.volumes.addAll(volumes);
        state.links = links;
        kept.forEach((path, node) -> state.names.put(path, copies.get(node)));
        state.durableNames.putAll(state.names);
        states.add(state);
        requireEnumerable(states.size());
      }
    }
    return states;
  }

  /** The names that may be left, without the entries of a directory that lost its own name. */
  private List<Map<Path, Node>> survivingNames() {
    Map<Path, List<NameChange>> pending = new TreeMap<>();
    for (NameChange change : pendingNames) {
      for (Path directory : change.directories()) {
        pending.computeIfAbsent(directory, key -> new ArrayList<>()).add(change);
      }
    }
    List<Path> directories = List.copyOf(pending.keySet());
    List<List<List<NameChange>>> prefixes = new ArrayList<>();
    for (List<NameChange> changes : pending.values()) {
      prefixes.add(
          IntStream.rangeClosed(0, changes.size()).mapToObj(n -> changes.subList(0, n)).toList());
    }
    // By the text of the paths: two states may differ by the letter case of a name only.
    Map<Map<String, Node>, Map<Path, Node>> result = new LinkedHashMap<>();
    for (List<List<NameChange>> choice : product(prefixes)) {
      // A change of two directories is kept if it is kept in both.
      Set<NameChange> lost = Collections.newSetFromMap(new IdentityHashMap<>());
      for (NameChange change : pendingNames) {
        for (int i = 0; i < choice.size(); i++) {
          if (change.directories().contains(directories.get(i))
              && choice.get(i).stream().noneMatch(kept -> kept == change)) {
            lost.add(change);
          }
        }
      }
      if (choice.stream().anyMatch(changes -> changes.stream().anyMatch(lost::contains))) {
        continue;
      }
      Map<Path, Node> state = new TreeMap<>(durableNames);
      pendingNames.stream()
          .filter(change -> !lost.contains(change))
          .forEach(change -> change.applyTo(state));
      Map<Path, Node> kept = new TreeMap<>();
      // In path order, so that a directory comes before its entries.
      state.forEach((path, node) -> {
        if (path.getParent() == null || kept.containsKey(path.getParent())) {
          kept.put(path, node);
        }
      });
      Map<String, Node> spelled = new HashMap<>();
      kept.forEach((path, node) -> spelled.put(path.toString(), node));
      result.putIfAbsent(spelled, kept);
    }
    return List.copyOf(result.values());
  }

  /** The different states a power loss may leave this file in, as nodes with nothing pending. */
  private static List<Node> fates(Node node) {
    int durable = node.durableContent.length;
    int half = durable + (node.content.length - durable) / 2;
    List<Node> fates = new ArrayList<>();
    fates.add(survivor(node, durable, node.durablePermissions));
    if (half > durable) {
      fates.add(survivor(node, half, node.durablePermissions));
    }
    if (node.content.length > durable || !node.permissions.equals(node.durablePermissions)) {
      fates.add(survivor(node, node.content.length, node.permissions));
    }
    return fates;
  }

  private static Node survivor(Node node, int length, Set<PosixFilePermission> permissions) {
    Node copy = new Node(node.type, node.identity, node.modified, permissions);
    copy.created = node.created;
    copy.content = Arrays.copyOf(node.content, length);
    copy.durableContent = copy.content;
    copy.linkTarget = node.linkTarget;
    return copy;
  }

  /** Every way to take one element of each list, the first elements first. */
  private static <T> List<List<T>> product(List<List<T>> choices) {
    List<List<T>> result = List.of(List.of());
    for (List<T> choice : choices) {
      requireEnumerable((long) result.size() * choice.size());
      List<List<T>> longer = new ArrayList<>();
      for (List<T> start : result) {
        for (T element : choice) {
          List<T> extended = new ArrayList<>(start);
          extended.add(element);
          longer.add(extended);
        }
      }
      result = longer;
    }
    return result;
  }

  private static void requireEnumerable(long states) {
    if (states > MAX_POWER_LOSS_STATES) {
      throw new IllegalStateException(
          "more than " + MAX_POWER_LOSS_STATES + " states after a power loss: force more often");
    }
  }

  /** Returns an independent copy, with the same changes still to be forced. */
  synchronized MemoryFileOps copy() {
    MemoryFileOps copy = new MemoryFileOps(clock);
    copy.nextIdentity = nextIdentity;
    copy.volumes.addAll(volumes);
    copy.links = links;
    Map<Node, Node> copies = new IdentityHashMap<>();
    copyNames(names, copy.names, copies);
    copyNames(durableNames, copy.durableNames, copies);
    for (NameChange change : pendingNames) {
      Map<Path, Node> changed = new TreeMap<>();
      copyNames(change.come(), changed, copies);
      copy.pendingNames.add(new NameChange(change.directories(), change.gone(), changed));
    }
    return copy;
  }

  private static void copyNames(Map<Path, Node> from, Map<Path, Node> to, Map<Node, Node> copies) {
    from.forEach((path, node) -> to.put(path, copies.computeIfAbsent(node, Node::copy)));
  }

  // FileOps.

  @Override
  public boolean posix() {
    return true;
  }

  @Override
  public synchronized byte[] read(Path file) throws FileOpsException {
    Node node = findFile("read", file, true);
    require("read", file, node, PosixFilePermission.OWNER_READ);
    return node.content.clone();
  }

  @Override
  public synchronized byte[] read(Path file, long position, int length) throws FileOpsException {
    byte[] content = read(file);
    int from = (int) Math.min(position, content.length);
    return Arrays.copyOfRange(content, from, Math.min(content.length, from + length));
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
  public synchronized Instant created(Path path) throws FileOpsException {
    return find("stat", path, false).created;
  }

  @Override
  public synchronized Path realPath(Path path) throws FileOpsException {
    Path resolved = resolve("resolve", path, true);
    find("resolve", resolved, false);
    return asWritten(resolved);
  }

  @Override
  public synchronized String readLink(Path link) throws FileOpsException {
    Node node = find("read link", link, false);
    if (node.type != FileStat.Type.SYMBOLIC_LINK) {
      throw other("read link", link, "not a symbolic link");
    }
    return node.linkTarget.toString();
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
  public synchronized void createSymbolicLink(Path link, String target) throws FileOpsException {
    Path held = link.getFileSystem().getPath(target);
    createNode(
        "create link",
        link,
        FileStat.Type.SYMBOLIC_LINK,
        PosixFilePermissions.fromString("rwxr-xr-x"));
    find("create link", link, false).linkTarget = held;
  }

  /** Not needed here: the permissions are set apart. */
  @Override
  public void createLike(Path file, Path model) throws FileOpsException {
    create(file);
  }

  @Override
  public boolean keepsAccess(Path directory) {
    return true;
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
    changeNames(directory, Set.of(), Map.of(resolved, newNode(type, permissions)));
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

  /**
   * On the drive at once: a power loss that keeps or loses this time alone is not told apart by
   * {@link #afterPowerLoss}, since nothing that is written depends on it.
   */
  @Override
  public synchronized void setCreated(Path file, Instant created) throws FileOpsException {
    find("set creation time of", file, false).created = created;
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
    node.makeDurable();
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
    if (!FileNames.same(from, to)) {
      changeNames(resolvedDirectory, Set.of(from), Map.of(to, node));
    }
  }

  @Override
  public synchronized void link(Path file, Path name) throws FileOpsException {
    Path from = resolve("link", file, false);
    Path to = resolve("link", name, false);
    Node node = find("link", from, false);
    if (node.type != FileStat.Type.FILE) {
      throw other("link", file, "not a regular file");
    }
    Path directory = writableDirectoryOf("link", to);
    if (!links || !volumeOf(from.getParent()).equals(volumeOf(directory))) {
      throw other("link", name, "no hard link can be made there");
    }
    if (names.containsKey(to)) {
      throw new FileOpsException(
          FileOpsException.Kind.ALREADY_EXISTS, "link", name, "the name is taken");
    }
    changeNames(directory, Set.of(), Map.of(to, node));
  }

  @Override
  public synchronized boolean sameFile(Path one, Path other) throws FileOpsException {
    Node node = find("compare", one, false);
    return node.type == FileStat.Type.FILE && node == find("compare", other, false);
  }

  @Override
  public synchronized void rename(Path source, Path target) throws FileOpsException {
    Path from = resolve("rename", source, false);
    Path to = resolve("rename", target, false);
    find("rename", from, false);
    Path fromDirectory = writableDirectoryOf("rename", from);
    Path toDirectory = writableDirectoryOf("rename", to);
    // Where paths ignore the letter case, what has the new name may be what gets it.
    boolean otherLetters = from.equals(to) && !FileNames.same(from, to);
    if (names.containsKey(to) && !otherLetters) {
      throw new FileOpsException(
          FileOpsException.Kind.ALREADY_EXISTS, "rename", target, "the name is taken");
    }
    if (to.startsWith(from) && !otherLetters) {
      throw other("rename", source, "the target is inside it");
    }
    if (!volumeOf(fromDirectory).equals(volumeOf(toDirectory)) || volumes.contains(from)) {
      throw new FileOpsException(
          FileOpsException.Kind.OTHER_VOLUME, "rename", source, "the target is on another volume");
    }
    Set<Path> gone = new TreeSet<>();
    Map<Path, Node> come = new TreeMap<>();
    for (Path path : List.copyOf(names.keySet())) {
      if (path.startsWith(from)) {
        // What was done below is in the journal of the file system before this.
        flushNames(path);
        gone.add(path);
        come.put(to.resolve(from.relativize(path).toString()).normalize(), names.get(path));
      }
    }
    NameChange nameChange =
        new NameChange(new TreeSet<>(List.of(fromDirectory, toDirectory)), gone, come);
    nameChange.applyTo(names);
    pendingNames.add(nameChange);
    names.get(fromDirectory).modified = clock.instant();
    names.get(toDirectory).modified = clock.instant();
  }

  private Path volumeOf(Path path) {
    return volumes.stream()
        .filter(path::startsWith)
        .max(Comparator.comparingInt(Path::getNameCount))
        .orElse(path.getRoot());
  }

  @Override
  public synchronized boolean sameVolume(Path one, Path other) throws FileOpsException {
    return volumeOf(realPath(one)).equals(volumeOf(realPath(other)));
  }

  @Override
  public synchronized void deleteDirectory(Path directory) throws FileOpsException {
    Path resolved = resolve("delete directory", directory, false);
    if (find("delete directory", resolved, false).type != FileStat.Type.DIRECTORY) {
      throw other("delete directory", directory, "not a directory");
    }
    if (names.keySet().stream().anyMatch(path -> resolved.equals(path.getParent()))) {
      throw other("delete directory", directory, "it is not empty");
    }
    changeNames(writableDirectoryOf("delete directory", resolved), Set.of(resolved), Map.of());
  }

  @Override
  public synchronized void delete(Path file) throws FileOpsException {
    Path resolved = resolve("delete", file, false);
    findNotDirectory("delete", resolved);
    changeNames(writableDirectoryOf("delete", resolved), Set.of(resolved), Map.of());
  }

  // Names.

  private Node newNode(FileStat.Type type, Set<PosixFilePermission> permissions) {
    return new Node(type, nextIdentity++, clock.instant(), permissions);
  }

  /** The path in the letters that its directories have, as the real path of a file is. */
  private Path asWritten(Path path) {
    Path written = path.getRoot();
    for (Path name : path) {
      written = names.floorKey(written.resolve(name));
    }
    return written;
  }

  private void changeNames(Path directory, Set<Path> gone, Map<Path, Node> come) {
    NameChange nameChange = new NameChange(Set.of(directory), gone, come);
    nameChange.applyTo(names);
    pendingNames.add(nameChange);
    names.get(directory).modified = clock.instant();
  }

  /** A change of two directories takes with it what was changed before in the other one. */
  private void flushNames(Path directory) {
    Set<Path> flushed = new TreeSet<>(Set.of(directory));
    List<NameChange> kept = new ArrayList<>();
    for (NameChange change : List.copyOf(pendingNames).reversed()) {
      if (change.directories().stream().anyMatch(flushed::contains)) {
        flushed.addAll(change.directories());
        kept.addFirst(change);
        pendingNames.remove(change);
      }
    }
    kept.forEach(change -> change.applyTo(durableNames));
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
