package orgami.engine.sync;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import orgami.engine.git.GitException;
import orgami.engine.git.GitProcess;
import orgami.engine.git.Repository;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Makes a repository of a folder that is in none, with one commit of the files of the workspace.
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>Nothing is made in a folder that is in a repository, whatever kind it has: that is asked
 *       just before, not taken from the caller.
 *   <li>Only files of the workspace are added and committed, each by its name; the others stay as
 *       they are, unknown to git. No file of the folder is changed.
 *   <li>No remote is added and no setting of git is made. What was made stays when the commit is
 *       refused: it changes nothing for the files.
 * </ul>
 */
public final class NewRepository {
  /** How it ended. */
  public sealed interface Outcome {
    /**
     * The repository is there.
     *
     * @param files how many files its commit has; 0 if the workspace has none, without a commit
     */
    record Made(int files) implements Outcome {}

    /** The folder is in a repository already. Nothing was done. */
    record InRepository() implements Outcome {}

    /** The preferences ask for a dry run. Nothing was done. */
    record DryRun() implements Outcome {}

    /**
     * It went wrong.
     *
     * @param made whether the repository is there all the same, without a commit
     */
    record Failed(boolean made, SyncFailure reason) implements Outcome {}
  }

  private static final Log LOG = Log.of(NewRepository.class);

  private final Function<Path, GitProcess> runner;
  private final Duration limit;

  /**
   * @param runner makes what runs git in a directory
   */
  public NewRepository(Function<Path, GitProcess> runner) {
    this.runner = Objects.requireNonNull(runner);
    this.limit = GitSync.Limits.DEFAULT.local();
  }

  /**
   * Makes the repository and returns when it is over, so never call it on the thread of the
   * interface. If the thread is interrupted, git is ended and the interruption is still set on
   * return.
   *
   * @param request says the folder, the files of the workspace and the message; what it says of the
   *     remote does not count
   * @param listener holds the writes meanwhile, as for a synchronisation
   */
  public Outcome make(SyncRequest request, SyncListener listener) {
    Outcome outcome;
    if (request.dryRun()) {
      outcome = new Outcome.DryRun();
    } else {
      listener.began(request.repository());
      try {
        outcome = made(request);
      } finally {
        listener.ended(request.repository());
      }
    }
    switch (outcome) {
      case Outcome.Made(int files) ->
          LOG.info("repository made, {0} files", LogValue.number(files));
      case Outcome.Failed(boolean made, SyncFailure reason) -> {
        LOG.info("repository made: {0}, then: {1}", LogValue.flag(made), LogValue.code(reason));
        if (reason == SyncFailure.INTERRUPTED) {
          Thread.currentThread().interrupt();
        }
      }
      case Outcome.InRepository _, Outcome.DryRun _ -> LOG.info("repository not made");
    }
    return outcome;
  }

  private Outcome made(SyncRequest request) {
    Path folder;
    try {
      folder = request.repository().toRealPath();
    } catch (IOException e) {
      return new Outcome.Failed(false, SyncFailure.NO_DIRECTORY);
    }
    if (!Files.isDirectory(folder)) {
      return new Outcome.Failed(false, SyncFailure.NO_DIRECTORY);
    }
    WorkspaceFiles files = new WorkspaceFiles(request.repository(), folder, request.workspace());
    if (files.isEmpty()) {
      return new Outcome.Failed(false, SyncFailure.OUTSIDE_WORKSPACE);
    }
    GitProcess git = runner.apply(folder);
    boolean made = false;
    try {
      if (isInRepository(git, folder)) {
        return new Outcome.InRepository();
      }
      expectSuccess(git.run(limit, List.of("init", "--quiet")));
      made = true;
      return committed(
          new SyncRun(
                  git,
                  GitSync.Limits.DEFAULT,
                  request,
                  folder,
                  SyncListener.NONE,
                  !ProcessHandle.current().supportsNormalTermination())
              .commit(Optional.empty()));
    } catch (GitException e) {
      return new Outcome.Failed(made, new GitFailure(e).reason());
    } catch (GitFailure e) {
      return new Outcome.Failed(made, e.reason());
    }
  }

  private static Outcome committed(SyncResult result) {
    Optional<StepResult.Failed> failure = result.failure();
    if (failure.isPresent()) {
      return new Outcome.Failed(true, failure.get().reason());
    }
    return new Outcome.Made(
        result.steps().stream()
            .mapToInt(step ->
                step instanceof StepResult.Done(SyncStep name, int count) && name == SyncStep.COMMIT
                    ? count
                    : 0)
            .sum());
  }

  private boolean isInRepository(GitProcess git, Path folder) throws GitException, GitFailure {
    return switch (Repository.find(runner, folder)) {
      case Repository.Search.Found(Repository found) -> {
        found.close();
        yield true;
      }
      case Repository.Search.None(Repository.Reason reason) ->
          switch (reason) {
            case BARE -> true;
            case NO_GIT -> throw new GitFailure(SyncFailure.GIT_NOT_FOUND);
            case UNREADABLE_ANSWER -> throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
            // The directory .git of a repository is no working tree either, and answers here.
            case NOT_A_REPOSITORY ->
                git.run(limit, List.of("--no-optional-locks", "rev-parse", "--absolute-git-dir"))
                        .exitCode()
                    == 0;
          };
    };
  }

  private static void expectSuccess(GitProcess.Answer answer) throws GitFailure {
    if (answer.exitCode() != 0) {
      throw GitMessages.failure(answer);
    }
  }
}
