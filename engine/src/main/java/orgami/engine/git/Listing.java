package orgami.engine.git;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

/**
 * What a git that still runs has found, given one by one as it comes. It must be closed, which ends
 * that git. For one thread at a time, except {@link #close()}, which any thread may call.
 */
public final class Listing<T> implements AutoCloseable {
  /** Why a listing ended before all was looked at. */
  public enum Stop {
    /** As many were given as were asked for. There may be more. */
    COUNT,
    /** The time that was allowed is over. There may be more. */
    TIME
  }

  /** What a commit gives to the list: nothing, one or several. */
  @FunctionalInterface
  interface Finder<T> {
    List<T> in(LogReader.CommitFiles commit);
  }

  /** Whether a git that failed without a word had nothing to look at. */
  @FunctionalInterface
  interface Emptiness {
    boolean holds() throws GitException;
  }

  /**
   * Where a listing goes on after a commit that git misread.
   *
   * @param commit in place of the one that was read
   * @param git the one to read from now on; none if there is nothing more
   */
  record Turn(LogReader.CommitFiles commit, Optional<GitProcess.Running> git) {}

  /** Corrects a commit with a file that git takes for the copy of another one. */
  @FunctionalInterface
  interface Correction {
    Turn of(LogReader.CommitFiles commit) throws GitException;
  }

  private volatile Optional<GitProcess.Running> git;
  private Optional<LogReader> reader;
  private final boolean eager;
  private Optional<Correction> correction = Optional.empty();
  private final Finder<T> finder;
  private final Emptiness emptiness;
  private final Duration patience;
  private final Deque<T> found = new ArrayDeque<>();
  private int left = Integer.MAX_VALUE;
  private Optional<Alarm> end = Optional.empty();
  private Optional<Stop> stopped = Optional.empty();
  private boolean started;
  private boolean done;
  private volatile boolean closed;

  /**
   * @param eager as {@link LogReader} takes it
   * @param emptiness asked if git fails before the first commit
   * @param patience how long to wait for the next commit that git finds
   */
  Listing(
      GitProcess.Running git,
      boolean eager,
      Finder<T> finder,
      Emptiness emptiness,
      Duration patience) {
    this.git = Optional.of(git);
    this.reader = Optional.of(new LogReader(git.output(), eager));
    this.eager = eager;
    this.finder = finder;
    this.emptiness = emptiness;
    this.patience = patience;
  }

  private Listing() {
    git = Optional.empty();
    reader = Optional.empty();
    eager = false;
    finder = _ -> List.of();
    emptiness = () -> true;
    patience = Duration.ZERO;
    done = true;
  }

  static <T> Listing<T> empty() {
    return new Listing<>();
  }

  Listing<T> correctedBy(Correction one) {
    correction = Optional.of(one);
    return this;
  }

  /** Has it stop after so many, or after so long from now. */
  Listing<T> within(int count, Duration limit) {
    left = count;
    end = git.map(running -> new Alarm(limit, running::close));
    return this;
  }

  /**
   * Waits for the next one; empty at the end, and from then on.
   *
   * @throws GitException if git fails or answers what cannot be read, if it finds nothing for too
   *     long, or, as {@code INTERRUPTED}, if the listing was closed; there is nothing more then
   */
  public Optional<T> next() throws GitException {
    if (closed) {
      throw new GitException(GitException.Kind.INTERRUPTED);
    }
    if (!done && left == 0) {
      finish(Optional.of(Stop.COUNT));
    }
    while (!done && found.isEmpty()) {
      Optional<LogReader.CommitFiles> commit;
      try {
        commit = read();
      } catch (GitException e) {
        finish(Optional.empty());
        throw e;
      }
      if (commit.isEmpty()) {
        finish(end.filter(Alarm::rang).map(_ -> Stop.TIME));
      } else {
        started = true;
        found.addAll(finder.in(commit.get()));
      }
    }
    if (done) {
      return Optional.empty();
    }
    left--;
    return Optional.of(found.removeFirst());
  }

  /** The next ones, at most so many; fewer only at the end. */
  public List<T> next(int count) throws GitException {
    List<T> some = new ArrayList<>();
    while (some.size() < count) {
      Optional<T> one = next();
      if (one.isEmpty()) {
        break;
      }
      some.add(one.get());
    }
    return some;
  }

  /** All that is left. */
  public List<T> rest() throws GitException {
    return next(Integer.MAX_VALUE);
  }

  /** Why it ended early; empty while it goes on and if git had nothing more. */
  public Optional<Stop> stopped() {
    return stopped;
  }

  private Optional<LogReader.CommitFiles> read() throws GitException {
    if (git.isEmpty()) {
      return Optional.empty();
    }
    Optional<LogReader.CommitFiles> commit = readFrom(git.get());
    if (commit.isEmpty() || correction.isEmpty() || !reader.orElseThrow().sawCopy()) {
      return commit;
    }
    git.get().close();
    Turn turn = correction.get().of(commit.get());
    git = turn.git();
    if (closed) {
      git.ifPresent(GitProcess.Running::close);
      throw new GitException(GitException.Kind.INTERRUPTED);
    }
    reader = git.map(running -> new LogReader(running.output(), eager));
    return Optional.of(turn.commit());
  }

  private Optional<LogReader.CommitFiles> readFrom(GitProcess.Running running) throws GitException {
    try (Alarm late = new Alarm(patience, running::close)) {
      Optional<LogReader.CommitFiles> commit;
      boolean whole = true;
      try {
        commit = reader.orElseThrow().next();
      } catch (IOException e) {
        commit = Optional.empty();
        whole = false;
      }
      if (commit.isPresent()) {
        return commit;
      }
      if (closed) {
        throw new GitException(GitException.Kind.INTERRUPTED);
      }
      if (end.filter(Alarm::rang).isPresent()) {
        return commit;
      }
      if (late.rang()) {
        throw new GitException(GitException.Kind.TIMEOUT);
      }
      if (running.end(patience) == 0 ? whole : !started && emptiness.holds()) {
        return commit;
      }
      throw new GitException(GitException.Kind.UNREADABLE_ANSWER);
    }
  }

  private void finish(Optional<Stop> reason) {
    done = true;
    stopped = reason;
    found.clear();
    end.ifPresent(Alarm::close);
    git.ifPresent(GitProcess.Running::close);
  }

  /** Ends git if it still runs. Does nothing the second time. */
  @Override
  public void close() {
    closed = true;
    end.ifPresent(Alarm::close);
    git.ifPresent(GitProcess.Running::close);
  }
}
