package orgami.engine.sync;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import orgami.engine.git.Commit;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.git.ProcessStarter;
import orgami.engine.git.Questions;

/**
 * Synchronises a repository with its remote: status, add, commit, fetch, a rehearsed merge, push,
 * up to the first failure. {@link #run} does it all; the parts can be asked for one by one. It runs
 * when it is called, never by itself: {@link VersionRhythm} says when that is due.
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>No conflict mark ever comes into a file. The merge is made as objects of git first, without
 *       touching a file; only a finished commit without a conflict is moved to, by a fast-forward,
 *       which git does or refuses as a whole. When both sides changed the same file, nothing is
 *       touched and the result has the versions ({@link SyncResult#needsChoice}).
 *   <li>No push is forced, and no commit is rewritten, whatever the user's settings say of {@code
 *       git pull}, which is not used. No command discards or sets aside a change, and none changes
 *       the configuration of git.
 *   <li>Only files of the workspace are added and committed: those it would load from the
 *       repository, archives included. Every other change of the repository stays as it is, staged
 *       or not, and is counted in {@link SyncResult#leftAlone}. What git ignores stays ignored.
 *   <li>Nothing is added, committed or merged while a file is in conflict or a merge is not
 *       concluded. A file that a merge which was cut short may have left in part is not committed.
 *   <li>A run that is stopped at any point leaves a repository without an unfinished operation.
 *   <li>Two files of orgami's own are made in the directory of git, by git, and removed ({@link
 *       orgami.store.GitMergeIndex}). Nothing else is deleted there, with one exception (DEC-042):
 *       where a program can only be ended by force, which is Windows, the {@code index.lock} that a
 *       {@code git add} or a {@code git commit} of this run leaves when it is ended here. {@link
 *       SyncResult#lock} tells.
 *   <li>One run at a time for a repository, whichever part it is: a second one is refused, not
 *       queued. This holds for the runs of one instance and of those made {@link #with} it, so an
 *       application has one.
 * </ul>
 *
 * <p>A merge changes Org files beside the store, as another program does (plan/SAFETY.md §7). The
 * caller holds the writes of the store with a {@link SyncListener} and lets the store look again
 * before it lets them through, whatever the result.
 *
 * <p>Every method returns when the work is over, so never call one on the thread of the interface.
 * Failures are results, not exceptions. Interrupting the thread ends git and gives {@link
 * SyncFailure#INTERRUPTED}, but a merge that has begun to change files is let end first; the
 * interruption is still set on return.
 */
public final class GitSync {
  /**
   * How long one git command may take.
   *
   * @param local for a command that stays on this machine; hooks and signatures count
   * @param network for a fetch or a push
   */
  public record Limits(Duration local, Duration network) {
    public static final Limits DEFAULT = new Limits(Duration.ofMinutes(1), Duration.ofMinutes(3));

    public Limits {
      if (!local.isPositive() || !network.isPositive()) {
        throw new IllegalArgumentException("not a time limit");
      }
    }
  }

  private final ProcessStarter starter;
  private final GitEnvironment environment;
  private final Limits limits;
  private final boolean endsByForce;

  /** Real paths. */
  private final Set<Path> running;

  public GitSync() {
    this(ProcessStarter.SYSTEM, Limits.DEFAULT);
  }

  public GitSync(ProcessStarter starter, Limits limits) {
    this(starter, limits, GitEnvironment.inherited());
  }

  /**
   * @param environment where git and the agent of ssh are found; asked at the first run
   */
  public GitSync(ProcessStarter starter, Limits limits, GitEnvironment environment) {
    this(
        starter,
        limits,
        environment,
        !ProcessHandle.current().supportsNormalTermination(),
        ConcurrentHashMap.newKeySet());
  }

  /**
   * @param endsByForce whether a program cannot be asked to end, and so leaves its files
   */
  GitSync(ProcessStarter starter, Limits limits, boolean endsByForce) {
    this(starter, limits, GitEnvironment.inherited(), endsByForce, ConcurrentHashMap.newKeySet());
  }

  private GitSync(
      ProcessStarter starter,
      Limits limits,
      GitEnvironment environment,
      boolean endsByForce,
      Set<Path> running) {
    this.starter = Objects.requireNonNull(starter);
    this.environment = Objects.requireNonNull(environment);
    this.limits = Objects.requireNonNull(limits);
    this.endsByForce = endsByForce;
    this.running = running;
  }

  /**
   * The same with git and the agent of ssh found elsewhere, and with the questions of that
   * environment. The two never run at once in a repository.
   */
  public GitSync with(GitEnvironment environment) {
    return new GitSync(starter, limits, environment, endsByForce, running);
  }

  /** What asks the user for ssh while git runs, if something does. */
  public Optional<Questions> questions() {
    return environment.questions();
  }

  /**
   * Commits, then receives, merges and sends as the request wants. If the remote moves in between,
   * it receives, merges and sends again, three times in all.
   */
  public SyncResult run(SyncRequest request, SyncListener listener) {
    return start(request, listener, SyncRun::all);
  }

  /**
   * Commits the changed files of the workspace, if there are any. The remote is not asked and may
   * not even be set. No working file changes, so writes need not be held: git reads each file as
   * one whole.
   */
  public SyncResult commit(SyncRequest request) {
    return commit(request, SyncListener.NONE);
  }

  /**
   * As {@link #commit(SyncRequest)}.
   *
   * @param listener told of the steps only
   */
  public SyncResult commit(SyncRequest request, SyncListener listener) {
    return start(request, listener, run -> run.commit(Optional.empty()));
  }

  /**
   * Commits as {@link #commit} does, with these words instead of the message of the request, and
   * also if no file has changed. The words are the subject; {@link Commit#MARK} follows them, by
   * which every clone knows a version that was marked in orgami.
   *
   * @throws IllegalArgumentException if the words are blank or have a NUL character
   */
  public SyncResult mark(SyncRequest request, String words) {
    if (words.isBlank() || words.indexOf('\0') >= 0) {
      throw new IllegalArgumentException("not a subject");
    }
    return start(request, SyncListener.NONE, run -> run.commit(Optional.of(words)));
  }

  /**
   * Receives the commits of the remote and merges them. Commits nothing before: a file that is
   * changed and that the merge would change too stops it.
   */
  public SyncResult receive(SyncRequest request, SyncListener listener) {
    return start(request, listener, SyncRun::receive);
  }

  /** Sends the commits that the remote does not have. Never merges: a rejection is a failure. */
  public SyncResult send(SyncRequest request) {
    return send(request, SyncListener.NONE);
  }

  /**
   * As {@link #send(SyncRequest)}.
   *
   * @param listener told of the steps only
   */
  public SyncResult send(SyncRequest request, SyncListener listener) {
    return start(request, listener, SyncRun::send);
  }

  /**
   * Finds what waits to be committed, sent and received, and what keeps it from being so. Changes
   * no file, no commit and no reference, and does not ask the remote.
   */
  public SyncLook look(SyncRequest request) {
    return start(request, SyncListener.NONE, SyncRun::look, SyncLook::failed);
  }

  /**
   * Makes the merge that needed a choice, as one commit with both sides as its parents, and moves
   * to it. Sends nothing.
   *
   * @param sides those of the {@link NeedsChoice}; if one has moved since, the result is {@link
   *     SyncFailure#STALE} and nothing was touched
   * @param resolutions one for each file in conflict, by its {@link ConflictedFile#path}
   */
  public SyncResult resolve(
      SyncRequest request,
      NeedsChoice.Sides sides,
      Map<String, FileResolution> resolutions,
      SyncListener listener) {
    Map<String, FileResolution> all = Map.copyOf(resolutions);
    return start(request, listener, run -> run.resolve(sides, all));
  }

  private SyncResult start(
      SyncRequest request, SyncListener listener, Function<SyncRun, SyncResult> part) {
    return start(request, listener, part, GitSync::refused);
  }

  private <T> T start(
      SyncRequest request,
      SyncListener listener,
      Function<SyncRun, T> part,
      Function<SyncFailure, T> refused) {
    Path real;
    try {
      real = request.repository().toRealPath();
    } catch (IOException e) {
      return refused.apply(SyncFailure.NO_DIRECTORY);
    }
    if (!Files.isDirectory(real)) {
      return refused.apply(SyncFailure.NO_DIRECTORY);
    }
    if (!running.add(real)) {
      return refused.apply(SyncFailure.ALREADY_RUNNING);
    }
    try {
      return part.apply(
          new SyncRun(
              new GitProcess(starter, real, environment),
              limits,
              request,
              real,
              listener,
              endsByForce));
    } finally {
      running.remove(real);
    }
  }

  /**
   * What runs the same git in a directory, for what is no synchronisation: the check of the
   * connection and a new repository.
   *
   * @param environment where git and the agent of ssh are found
   */
  public Function<Path, GitProcess> runner(GitEnvironment environment) {
    return directory -> new GitProcess(starter, directory, environment);
  }

  /** The result of a run that was refused before git was started. */
  public static SyncResult refused(SyncFailure reason) {
    return new SyncResult(
        List.of(new StepResult.Failed(SyncStep.STATUS, reason, OptionalInt.empty(), List.of())),
        List.of(),
        0,
        List.of(),
        0,
        Optional.empty());
  }
}
