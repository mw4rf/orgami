package orgami.engine.sync;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;
import orgami.store.GitIndexLock;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Runs one git command at a time in a directory, for a limited time, and keeps what it answers.
 *
 * <p>The command is a list of arguments, never a line for a shell. Nothing can be asked: the
 * standard input holds what the caller gives and then ends, git does not turn to the terminal, ssh
 * asks through the user's own {@code SSH_ASKPASS} or not at all, and an editor leaves every text as
 * it is. For the rest, the user's environment, configuration and credential helpers apply.
 */
final class GitProcess {
  private static final Log LOG = Log.of(GitProcess.class);

  /** Enough for the names of a hundred thousand files. */
  private static final int MAX_OUTPUT = 16 * 1024 * 1024;

  private static final int MAX_ERRORS = 64 * 1024;

  /** How long git has to end once it is told to: it removes its lock files. */
  private static final Duration GRACE = Duration.ofSeconds(5);

  /**
   * On Windows the exit code of a process is there a moment before its files are closed, and of a
   * process that git has started there is nothing else to wait for. A lock that is still open can
   * have another size and time a little later.
   */
  private static final Duration CLOSING = Duration.ofMillis(100);

  /** The first of the pauses, each twice as long, after which a refused removal is tried again. */
  private static final Duration RETRY = Duration.ofMillis(50);

  /** The commands whose lock may be removed. No other one: a pull may leave more than a lock. */
  private static final Set<String> LOCKING = Set.of("add", "commit");

  /** A program that git leaves behind, the master of ssh for example, may keep the pipes open. */
  private static final Duration LAST_OUTPUT = Duration.ofSeconds(2);

  private static final Map<String, String> ENVIRONMENT =
      Map.of(
          "LC_ALL", "C",
          "GIT_TERMINAL_PROMPT", "0",
          "SSH_ASKPASS_REQUIRE", "force",
          "GIT_MERGE_AUTOEDIT", "no",
          "GIT_EDITOR", ":",
          "GIT_SEQUENCE_EDITOR", ":");

  /**
   * They name another repository than the one of the directory, or change the meaning of a path.
   * Git sets some of them for its hooks, from which orgami may have been started.
   */
  private static final List<String> REMOVED =
      List.of(
          "GIT_DIR",
          "GIT_WORK_TREE",
          "GIT_COMMON_DIR",
          "GIT_INDEX_FILE",
          "GIT_OBJECT_DIRECTORY",
          "GIT_ALTERNATE_OBJECT_DIRECTORIES",
          "GIT_PREFIX",
          "GIT_LITERAL_PATHSPECS",
          "GIT_GLOB_PATHSPECS",
          "GIT_NOGLOB_PATHSPECS",
          "GIT_ICASE_PATHSPECS");

  /**
   * How git ended by itself.
   *
   * @param errors the standard error, cut if it is very long; hooks write to it too
   */
  record Answer(int exitCode, String output, String errors) {
    /** The fields of an output of the form {@code -z}. */
    List<String> fields() {
      return output.isEmpty() ? List.of() : List.of(output.split("\0"));
    }

    @Override
    public String toString() {
      return "Answer[exitCode=" + exitCode + "]";
    }
  }

  private final ProcessStarter starter;
  private final Path directory;
  private Optional<GitIndexLock> lock = Optional.empty();
  private Optional<GitIndexLock.Removal> removal = Optional.empty();

  GitProcess(ProcessStarter starter, Path directory) {
    this.starter = starter;
    this.directory = directory;
  }

  /**
   * Has the lock of the index removed from now on when a {@code git add} or a {@code git commit}
   * that is ended here leaves it, and only then (DEC-042).
   */
  void removes(GitIndexLock left) {
    lock = Optional.of(left);
  }

  /** What became of a lock that an ended git left; empty if none did. */
  Optional<GitIndexLock.Removal> removal() {
    return removal;
  }

  /** Runs git and takes any exit code for an answer. */
  Answer run(Duration limit, List<String> arguments) throws GitFailure {
    return run(limit, arguments, List.of());
  }

  /**
   * Runs git and takes any exit code for an answer.
   *
   * @param input what git reads, each followed by a NUL character
   * @throws GitFailure if git cannot be started, has no end or answers too much
   */
  Answer run(Duration limit, List<String> arguments, List<String> input) throws GitFailure {
    List<String> command = new ArrayList<>(List.of("git", "--no-pager"));
    command.addAll(arguments);
    ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile());
    REMOVED.forEach(builder.environment()::remove);
    builder.environment().putAll(ENVIRONMENT);

    // A lock that is there already is another git's.
    Optional<GitIndexLock> own =
        lock.filter(one -> LOCKING.contains(arguments.getFirst()) && one.look().isEmpty());
    long start = System.nanoTime();
    Process process;
    try {
      process = starter.start(builder);
    } catch (IOException e) {
      LOG.warning("git cannot be started");
      throw new GitFailure(SyncFailure.GIT_NOT_FOUND);
    }
    Collector output = new Collector(process.getInputStream(), MAX_OUTPUT);
    Collector errors = new Collector(process.getErrorStream(), MAX_ERRORS);
    Thread.ofPlatform().daemon().name("git-input").start(() -> feed(process, input));
    try {
      if (!process.waitFor(limit.toNanos(), TimeUnit.NANOSECONDS)) {
        stop(process, own);
        LOG.warning(
            "git {0}: ended after {1}",
            LogValue.key(arguments.getFirst()), LogValue.duration(limit));
        throw new GitFailure(SyncFailure.TIMEOUT);
      }
      long end = System.nanoTime() + LAST_OUTPUT.toNanos();
      output.awaitEnd(end);
      errors.awaitEnd(end);
    } catch (InterruptedException e) {
      // The caller sets the interruption again when the run is over: it still has to look at
      // what the pull did.
      stop(process, own);
      throw new GitFailure(SyncFailure.INTERRUPTED);
    }
    int exitCode = process.exitValue();
    LOG.debug(
        "git {0}: exit code {1}, {2}",
        LogValue.key(arguments.getFirst()),
        LogValue.number(exitCode),
        LogValue.duration(Duration.ofNanos(System.nanoTime() - start)));
    if (output.isCut()) {
      throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
    }
    return new Answer(exitCode, output.text(), errors.text());
  }

  private static void feed(Process process, List<String> input) {
    try (OutputStream stream = process.getOutputStream()) {
      for (String field : input) {
        stream.write((field + '\0').getBytes(StandardCharsets.UTF_8));
      }
    } catch (IOException e) {
      // Git ended without reading it all; its exit code says why.
    }
  }

  /**
   * Ends the process and those it started. They are asked first, so that git cleans up; where they
   * cannot be asked, the lock is removed that git leaves. That takes no longer than twice {@link
   * #GRACE}, or as good as: once to end when asked, once to be gone and to have the lock removed.
   */
  private void stop(Process process, Optional<GitIndexLock> own) {
    List<ProcessHandle> all =
        Stream.concat(process.descendants(), Stream.of(process.toHandle())).toList();
    all.forEach(ProcessHandle::destroy);
    awaitExit(all, GRACE);
    all.forEach(ProcessHandle::destroyForcibly);
    long end = System.nanoTime() + GRACE.toNanos();
    awaitExit(all, GRACE);
    if (own.isPresent()) {
      removal = removeLock(process, all, own.get(), end);
    }
  }

  /**
   * Removes the lock once nothing of this git lives.
   *
   * @param end when to give up
   */
  private static Optional<GitIndexLock.Removal> removeLock(
      Process process, List<ProcessHandle> all, GitIndexLock lock, long end) {
    try {
      // A handle has its exit code earlier than the process has its end, by which isAlive goes.
      process.waitFor(Math.max(0, end - System.nanoTime()), TimeUnit.NANOSECONDS);
      Thread.sleep(CLOSING);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    Optional<GitIndexLock.Seen> seen = lock.look();
    if (seen.isEmpty()) {
      return Optional.empty();
    }
    boolean alive = process.isAlive();
    long others = all.stream().filter(ProcessHandle::isAlive).count();
    if (alive || others > 0) {
      LOG.warning(
          "index.lock of git: {0}, git itself: {1}, processes: {2} of {3}",
          LogValue.code(GitIndexLock.Removal.PROCESS_ALIVE),
          LogValue.flag(alive),
          LogValue.number(others),
          LogValue.number(all.size()));
      return Optional.of(GitIndexLock.Removal.PROCESS_ALIVE);
    }
    Optional<GitIndexLock.Removal> removal = lock.remove(seen.get());
    Duration pause = RETRY;
    while (removal.equals(Optional.of(GitIndexLock.Removal.REFUSED))
        && System.nanoTime() + pause.toNanos() < end) {
      try {
        Thread.sleep(pause);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        break;
      }
      pause = pause.multipliedBy(2);
      removal = lock.remove(seen.get());
    }
    return removal;
  }

  private static void awaitExit(List<ProcessHandle> handles, Duration limit) {
    long end = System.nanoTime() + limit.toNanos();
    for (ProcessHandle handle : handles) {
      try {
        handle.onExit().get(Math.max(0, end - System.nanoTime()), TimeUnit.NANOSECONDS);
      } catch (TimeoutException | ExecutionException e) {
        // The next, harder attempt follows; after it there is none.
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
  }

  /** Reads a stream to its end, so that the process never waits, and keeps its beginning. */
  private static final class Collector {
    private final ByteArrayOutputStream kept = new ByteArrayOutputStream();
    private final int limit;
    private final Thread thread;
    private boolean cut;

    Collector(InputStream stream, int limit) {
      this.limit = limit;
      this.thread = Thread.ofPlatform().daemon().name("git-output").start(() -> read(stream));
    }

    private void read(InputStream stream) {
      byte[] buffer = new byte[8192];
      try (stream) {
        for (int count = stream.read(buffer); count >= 0; count = stream.read(buffer)) {
          keep(buffer, count);
        }
      } catch (IOException e) {
        // The process was ended.
      }
    }

    private synchronized void keep(byte[] buffer, int count) {
      int taken = Math.min(count, limit - kept.size());
      kept.write(buffer, 0, taken);
      cut |= taken < count;
    }

    void awaitEnd(long end) throws InterruptedException {
      thread.join(Duration.ofNanos(Math.max(0, end - System.nanoTime())));
    }

    synchronized boolean isCut() {
      return cut;
    }

    synchronized String text() {
      return kept.toString(StandardCharsets.UTF_8);
    }
  }
}
