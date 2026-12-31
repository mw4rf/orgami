package orgami.engine.sync;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.git.ProcessStarter;
import orgami.engine.git.Questions;

/**
 * Synchronises a repository with its remote: status, pull, add, commit, push, up to the first
 * failure. The {@link SyncRequest} may leave the pull or the push out. It runs when it is called,
 * never by itself (DEC-036).
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>No conflict is resolved, no push is forced, no history is rewritten unless the user's own
 *       configuration makes {@code git pull} rebase commits that were not pushed. No command
 *       discards or sets aside a change, and none changes the configuration of git.
 *   <li>Only files of the workspace are added and committed: those it would load from the
 *       repository, archives included. Every other change of the repository stays as it is, staged
 *       or not, and is counted in {@link SyncResult#leftAlone}. What git ignores stays ignored.
 *   <li>Nothing is added or committed while a file is in conflict or a merge is not concluded.
 *   <li>Nothing is deleted in the directory of git, with one exception (DEC-042): where a program
 *       can only be ended by force, which is Windows, the {@code index.lock} that a {@code git add}
 *       or a {@code git commit} of this run leaves when it is ended here. {@link SyncResult#lock}
 *       tells.
 *   <li>One run at a time for a repository: a second one is refused, not queued. This holds for the
 *       runs of one instance, so an application has one.
 * </ul>
 *
 * <p>A run changes Org files beside the store, as another program does (plan/SAFETY.md §7). The
 * caller holds the writes of the store with a {@link SyncListener} and lets the store look again
 * after the run, whatever its result.
 */
public final class GitSync {
  /**
   * How long one git command may take.
   *
   * @param local for a command that stays on this machine; hooks and signatures count
   * @param network for a pull or a push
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
  private final Set<Path> running = ConcurrentHashMap.newKeySet();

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
    this(starter, limits, environment, !ProcessHandle.current().supportsNormalTermination());
  }

  /**
   * @param endsByForce whether a program cannot be asked to end, and so leaves its files
   */
  GitSync(ProcessStarter starter, Limits limits, boolean endsByForce) {
    this(starter, limits, GitEnvironment.inherited(), endsByForce);
  }

  private GitSync(
      ProcessStarter starter, Limits limits, GitEnvironment environment, boolean endsByForce) {
    this.starter = Objects.requireNonNull(starter);
    this.environment = Objects.requireNonNull(environment);
    this.limits = Objects.requireNonNull(limits);
    this.endsByForce = endsByForce;
  }

  /** What asks the user for ssh while git runs, if something does. */
  public Optional<Questions> questions() {
    return environment.questions();
  }

  /**
   * Runs the whole sequence and returns when it is over, so never call it on the thread of the
   * interface. Failures are results, not exceptions. Interrupting the thread ends git and gives
   * {@link SyncFailure#INTERRUPTED}; the interruption is still set on return.
   */
  public SyncResult run(SyncRequest request, SyncListener listener) {
    Path real;
    try {
      real = request.repository().toRealPath();
    } catch (IOException e) {
      return refused(SyncFailure.NO_DIRECTORY);
    }
    if (!Files.isDirectory(real)) {
      return refused(SyncFailure.NO_DIRECTORY);
    }
    if (!running.add(real)) {
      return refused(SyncFailure.ALREADY_RUNNING);
    }
    try {
      listener.began(request.repository());
      try {
        return new SyncRun(
                new GitProcess(starter, real, environment),
                limits,
                request,
                real,
                listener,
                endsByForce)
            .run();
      } finally {
        listener.ended(request.repository());
      }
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

  private static SyncResult refused(SyncFailure reason) {
    return new SyncResult(
        List.of(new StepResult.Failed(SyncStep.STATUS, reason, OptionalInt.empty(), List.of())),
        List.of(),
        0,
        List.of(),
        0,
        Optional.empty());
  }
}
