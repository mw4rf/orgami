package orgami.store;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps a second instance of the application from writing with the same application directory:
 * neither would know of the transactions of the other, and its recovery would conclude on them.
 *
 * <p>Layout: {@code instance-<number>.lock} in the application directory, holding the process
 * identifier and the start time of its owner. A lock is taken by creating a file of the next
 * number, which fails if the name is taken, and then looking at all the others again: of two
 * instances that start together, one at least sees the other and gives up. Both may, and the user
 * starts again. Nothing is ever removed or taken over before that second look, so that a stale lock
 * found by both is not a way in for both.
 *
 * <p>A lock is stale when its process no longer runs, or when another process has its identifier. A
 * lock that cannot be read whole is being written, and is stale after {@link #GRACE}.
 *
 * <p>Holds between programs of one machine only: two machines that share the directory do not see
 * each other's processes.
 */
final class InstanceLock {
  /**
   * A process.
   *
   * @param started when it started; empty if the system does not say
   */
  record Owner(long pid, Optional<Instant> started) {}

  /** What the system says of processes, replaceable in tests. */
  interface Processes {
    Owner self();

    /** The process that has this identifier now, if there is one. */
    Optional<Owner> find(long pid);

    Processes SYSTEM =
        new Processes() {
          @Override
          public Owner self() {
            return owner(ProcessHandle.current());
          }

          @Override
          public Optional<Owner> find(long pid) {
            return ProcessHandle.of(pid).filter(ProcessHandle::isAlive).map(this::owner);
          }

          private Owner owner(ProcessHandle process) {
            return new Owner(process.pid(), process.info().startInstant());
          }
        };
  }

  /** The result of {@link #acquire}. */
  sealed interface Acquired {
    record Taken(InstanceLock lock) implements Acquired {}

    /** Another instance has the directory. */
    record Held(OptionalLong pid) implements Acquired {}
  }

  static final Duration GRACE = Duration.ofSeconds(10);

  /** Two processes with one identifier cannot have started within that time. */
  private static final Duration SAME_START = Duration.ofSeconds(2);

  private static final Pattern NAME = Pattern.compile("instance-([0-9]{10})\\.lock");
  private static final Pattern CONTENT = Pattern.compile("([0-9]{1,18}) (-|-?[0-9]{1,18})\n");

  private final FileOps ops;
  private final Path root;
  private final InstantSource clock;
  private final Processes processes;
  private Path mine;

  private InstanceLock(FileOps ops, Path root, InstantSource clock, Processes processes) {
    this.ops = ops;
    this.root = root;
    this.clock = clock;
    this.processes = processes;
  }

  /** Takes the lock of an existing directory. After a failure, no lock is held. */
  static Acquired acquire(FileOps ops, Path root, InstantSource clock, Processes processes)
      throws FileOpsException {
    return new InstanceLock(ops, root, clock, processes).acquire();
  }

  private Acquired acquire() throws FileOpsException {
    List<Path> before = locks();
    for (Path lock : before) {
      Optional<Acquired.Held> holder = holder(lock);
      if (holder.isPresent()) {
        return holder.get();
      }
    }
    long number = before.isEmpty() ? 1 : number(before.getLast()) + 1;
    Path lock = root.resolve(String.format(Locale.ROOT, "instance-%010d.lock", number));
    try {
      ops.create(lock);
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.ALREADY_EXISTS) {
        return new Acquired.Held(OptionalLong.empty());
      }
      throw e;
    }
    try {
      Owner self = processes.self();
      String start = self.started().map(at -> Long.toString(at.toEpochMilli())).orElse("-");
      ops.append(lock, (self.pid() + " " + start + "\n").getBytes(StandardCharsets.UTF_8));
      // Nobody needs it after a power loss, which ends its owner; a torn one would only delay.
      ops.force(lock);
      for (Path other : locks()) {
        if (!other.equals(lock)) {
          Optional<Acquired.Held> holder = holder(other);
          if (holder.isPresent()) {
            ops.delete(lock);
            return holder.get();
          }
        }
      }
    } catch (FileOpsException e) {
      try {
        ops.delete(lock);
      } catch (FileOpsException again) {
        // It is stale once this process ends.
        e.addSuppressed(again);
      }
      throw e;
    }
    before.forEach(this::remove);
    mine = lock;
    return new Acquired.Taken(this);
  }

  /** Lets another instance write. To be called once nothing more will be written here. */
  void release() {
    if (mine != null) {
      remove(mine);
      mine = null;
    }
  }

  /** What stays is stale, and the next instance tries again. */
  private void remove(Path lock) {
    try {
      ops.delete(lock);
    } catch (FileOpsException e) {
      // See above.
    }
  }

  private List<Path> locks() throws FileOpsException {
    return ops.list(root).stream()
        .filter(path -> NAME.matcher(path.getFileName().toString()).matches())
        .toList();
  }

  private static long number(Path lock) {
    Matcher name = NAME.matcher(lock.getFileName().toString());
    if (!name.matches()) {
      throw new IllegalArgumentException("not a lock: " + lock);
    }
    return Long.parseLong(name.group(1));
  }

  /** Returns who holds a lock; nothing if it is stale or gone. */
  private Optional<Acquired.Held> holder(Path lock) throws FileOpsException {
    try {
      Matcher content = CONTENT.matcher(new String(ops.read(lock), StandardCharsets.UTF_8));
      if (!content.matches()) {
        Duration age = Duration.between(ops.stat(lock).modified(), clock.instant()).abs();
        return age.compareTo(GRACE) > 0
            ? Optional.empty()
            : Optional.of(new Acquired.Held(OptionalLong.empty()));
      }
      long pid = Long.parseLong(content.group(1));
      return processes
          .find(pid)
          .filter(running -> isSame(running, content.group(2)))
          .map(running -> new Acquired.Held(OptionalLong.of(pid)));
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return Optional.empty();
      }
      throw e;
    }
  }

  /** Without the two start times there is no telling: it is the owner. */
  private static boolean isSame(Owner running, String start) {
    if (start.equals("-") || running.started().isEmpty()) {
      return true;
    }
    Instant recorded = Instant.ofEpochMilli(Long.parseLong(start));
    Duration apart = Duration.between(recorded, running.started().get()).abs();
    return apart.compareTo(SAME_START) < 0;
  }
}
