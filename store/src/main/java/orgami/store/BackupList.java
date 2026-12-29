package orgami.store;

import java.util.List;

/** The answer to a question about the backups of a file. */
public sealed interface BackupList {
  /**
   * @param backups the newest first
   */
  record Found(List<StoredBackup> backups) implements BackupList {
    public Found {
      backups = List.copyOf(backups);
    }
  }

  /** The backups cannot be looked at. */
  record Unavailable(Refusal reason) implements BackupList {}
}
