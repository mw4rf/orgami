package orgami.store;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The turns of the threads of this program on files: whoever replaces a file waits until every look
 * at it has ended, and the looks that come then wait for the replacement.
 *
 * <p>Nothing is waited for but the end of a turn that was granted, and a thread that has one is
 * never made to wait for another: no two threads can wait for each other.
 */
final class FileTurns {
  /** What a thread has until it closes it, or waits for. */
  private final class Held implements FileOps.Turn {
    private final Thread thread = Thread.currentThread();

    /** What is looked at, or nothing if it may be any file; what is replaced. */
    private final List<Path> files;

    private final boolean alone;
    private boolean granted;

    Held(List<Path> files, boolean alone) {
      this.files = files;
      this.alone = alone;
    }

    /** Tells whether this look may hold open what the other turn replaces. */
    private boolean isIn(Held replacement) {
      return files.isEmpty()
          || files.stream().anyMatch(file -> replacement.files.stream().anyMatch(file::startsWith));
    }

    private boolean excludes(Held other) {
      if (alone && other.alone) {
        return isIn(other) || other.isIn(this);
      }
      return alone ? other.isIn(this) : other.alone && isIn(other);
    }

    @Override
    public void close() {
      synchronized (turns) {
        turns.remove(this);
        turns.notifyAll();
      }
    }
  }

  private static final FileOps.Turn NOTHING = () -> {};

  /** In the order of their arrival; also the lock. */
  private final List<Held> turns = new ArrayList<>();

  /**
   * Waits to look at something, together with others who look.
   *
   * @param file what is looked at, by its real path; nothing if the name may lead to any file
   */
  FileOps.Turn look(Optional<Path> file) {
    return take(new Held(file.stream().toList(), false));
  }

  /**
   * Waits to replace, rename or remove files, or folders with all that is in them.
   *
   * @param files their real paths, 1 or more
   */
  FileOps.Turn alone(Path... files) {
    return take(new Held(List.of(files), true));
  }

  private FileOps.Turn take(Held wanted) {
    synchronized (turns) {
      // Else two threads could each wait for what the other one has.
      if (turns.stream().anyMatch(held -> held.granted && held.thread == wanted.thread)) {
        return NOTHING;
      }
      turns.add(wanted);
      boolean interrupted = false;
      while (!isFree(wanted)) {
        try {
          turns.wait();
        } catch (InterruptedException e) {
          interrupted = true;
        }
      }
      wanted.granted = true;
      if (interrupted) {
        wanted.thread.interrupt();
      }
      return wanted;
    }
  }

  /** A replacement that waits is before the looks that came later, or they could go on for ever. */
  private boolean isFree(Held wanted) {
    for (Held earlier : turns) {
      if (earlier == wanted) {
        return true;
      }
      if (wanted.excludes(earlier)) {
        return false;
      }
    }
    throw new IllegalStateException("the turn is not known");
  }

  /** How many threads have a turn or wait for one. For tests. */
  int size() {
    synchronized (turns) {
      return turns.size();
    }
  }

  /** How many threads wait for a turn. For tests. */
  int waiting() {
    synchronized (turns) {
      return (int) turns.stream().filter(held -> !held.granted).count();
    }
  }
}
