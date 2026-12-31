package orgami.app.session;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Function;
import orgami.engine.git.GitProcess;
import orgami.engine.preferences.GitPreferences;
import orgami.engine.sync.VersionNames;
import orgami.store.BackupReader;

/**
 * What the versions of a note are read with. Reading only: nothing here writes.
 *
 * @param git makes what runs git in a directory, as the synchronisation does
 * @param vault reads the files of the folder that is open, and their backups
 * @param names tells the versions that somebody named, by the preferences of now
 */
public record HistoryAccess(
    Function<Path, GitProcess> git, BackupReader vault, VersionNames names) {
  public HistoryAccess {
    Objects.requireNonNull(names);
    Objects.requireNonNull(git);
    Objects.requireNonNull(vault);
  }

  /** With the message that commits have when the preferences do not say it. */
  public HistoryAccess(Function<Path, GitProcess> git, BackupReader vault) {
    this(git, vault, new VersionNames(GitPreferences.DEFAULTS.commitMessage()));
  }
}
