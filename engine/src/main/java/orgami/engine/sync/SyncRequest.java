package orgami.engine.sync;

import java.nio.file.Path;
import java.util.Objects;
import orgami.store.WorkspaceSettings;

/**
 * What to synchronise.
 *
 * @param repository the top directory of the working tree, absolute
 * @param commitMessage the whole message of the commit; nothing is added to it
 * @param workspace says which files may be committed: those that the workspace would load, archives
 *     included
 */
public record SyncRequest(Path repository, String commitMessage, WorkspaceSettings workspace) {
  /**
   * @throws IllegalArgumentException if the repository is not absolute, or the message is blank or
   *     has a NUL character
   */
  public SyncRequest {
    Objects.requireNonNull(workspace);
    if (!repository.isAbsolute()) {
      throw new IllegalArgumentException("not an absolute path: " + repository);
    }
    if (commitMessage.isBlank() || commitMessage.indexOf('\0') >= 0) {
      throw new IllegalArgumentException("not a commit message");
    }
  }
}
