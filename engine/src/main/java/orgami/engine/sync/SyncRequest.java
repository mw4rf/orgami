package orgami.engine.sync;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import orgami.store.WorkspaceSettings;

/**
 * What to synchronise.
 *
 * @param repository the top directory of the working tree, absolute
 * @param pull whether {@link GitSync#run} receives and merges; without it nothing of the remote is
 *     asked for
 * @param push whether {@link GitSync#run} ends with a push; without one the commits stay here
 * @param commitMessage the message of the commit
 * @param workspace says which files may be committed: those that the workspace would load, archives
 *     included
 * @param dryRun whether the preferences ask for a dry run. As a synchronisation commits and pushes,
 *     none should be started then; whoever starts one all the same, orgami itself deletes nothing
 *     and no merge changes a file
 * @param holds asked before a merge changes files
 */
public record SyncRequest(
    Path repository,
    boolean pull,
    boolean push,
    CommitMessage commitMessage,
    WorkspaceSettings workspace,
    boolean dryRun,
    Holds holds) {
  /** Knows which files another program holds with changes that it has not saved. */
  @FunctionalInterface
  public interface Holds {
    /** Nobody looks. */
    Holds NONE = _ -> Set.of();

    /**
     * Returns those that may not change now; the merge waits for another run if there is one.
     *
     * @param files the files that the merge would change, create or remove, sorted
     */
    Set<Path> among(List<Path> files);
  }

  /**
   * @throws IllegalArgumentException if the repository is not absolute
   */
  public SyncRequest {
    Objects.requireNonNull(commitMessage);
    Objects.requireNonNull(workspace);
    Objects.requireNonNull(holds);
    if (!repository.isAbsolute()) {
      throw new IllegalArgumentException("not an absolute path: " + repository);
    }
  }

  /** A request for which nobody looks at what other programs hold. */
  public SyncRequest(
      Path repository,
      boolean pull,
      boolean push,
      CommitMessage commitMessage,
      WorkspaceSettings workspace,
      boolean dryRun) {
    this(repository, pull, push, commitMessage, workspace, dryRun, Holds.NONE);
  }
}
