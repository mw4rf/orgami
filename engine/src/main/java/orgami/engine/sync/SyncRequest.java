package orgami.engine.sync;

import java.nio.file.Path;
import java.util.Objects;
import orgami.store.WorkspaceSettings;

/**
 * What to synchronise.
 *
 * @param repository the top directory of the working tree, absolute
 * @param pull whether it begins with a pull; without one nothing of the remote is asked for
 * @param push whether it ends with a push; without one the commits stay here
 * @param commitMessage the message of the commit
 * @param workspace says which files may be committed: those that the workspace would load, archives
 *     included
 * @param dryRun whether the preferences ask for a dry run. As a synchronisation commits and pushes,
 *     none should be started then; whoever starts one all the same, orgami itself deletes nothing
 */
public record SyncRequest(
    Path repository,
    boolean pull,
    boolean push,
    CommitMessage commitMessage,
    WorkspaceSettings workspace,
    boolean dryRun) {
  /**
   * @throws IllegalArgumentException if the repository is not absolute
   */
  public SyncRequest {
    Objects.requireNonNull(commitMessage);
    Objects.requireNonNull(workspace);
    if (!repository.isAbsolute()) {
      throw new IllegalArgumentException("not an absolute path: " + repository);
    }
  }
}
