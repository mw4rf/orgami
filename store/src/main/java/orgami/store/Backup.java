package orgami.store;

import java.nio.file.Path;
import java.time.Instant;

/**
 * One backup in the vault, described by its name.
 *
 * @param location the backup itself
 * @param sequence its rank among the backups of the same file; orders them whatever the clock did
 * @param time when it was made, to the millisecond
 * @param fingerprint of the content it holds
 */
record Backup(Path location, long sequence, Instant time, Fingerprint fingerprint)
    implements BackupVault.Stored {

  /** Tells whether this is a backup of that file. */
  boolean isOf(Path file) {
    return location.getParent().getFileName().toString().equals(BackupVault.key(file));
  }
}
