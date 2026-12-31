package orgami.app.session;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Function;
import orgami.engine.git.GitProcess;
import orgami.store.BackupReader;

/**
 * What the versions of a note are read with. Reading only: nothing here writes.
 *
 * @param git makes what runs git in a directory, as the synchronisation does
 * @param vault reads the files of the folder that is open, and their backups
 */
public record HistoryAccess(Function<Path, GitProcess> git, BackupReader vault) {
  public HistoryAccess {
    Objects.requireNonNull(git);
    Objects.requireNonNull(vault);
  }
}
