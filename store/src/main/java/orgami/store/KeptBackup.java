package orgami.store;

import java.util.Objects;
import java.util.Optional;

/**
 * A content that a file had, kept as a backup, and where the file got it from.
 *
 * @param backup the content, and the write that replaced it
 * @param madeBy the write that gave the file this content; empty if no write on record did: another
 *     program changed the file, or the journal does not go back that far
 */
public record KeptBackup(StoredBackup backup, Optional<JournaledWrite> madeBy) {
  public KeptBackup {
    Objects.requireNonNull(backup);
    Objects.requireNonNull(madeBy);
  }
}
