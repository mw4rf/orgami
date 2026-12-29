package orgami.store;

import java.util.Objects;
import java.util.Optional;

/**
 * What a backup would change in its file.
 *
 * @param preview the change that leads from the file as it is to the backup
 * @param restore makes that change, on the file as it was compared and on no other: it is refused
 *     with {@link WriteCoordinator.RestoreRefusals#CHANGED_SINCE} if the file has changed since.
 *     Empty if there is nothing to restore, or the gate refuses it. It is to be submitted like any
 *     other request, and is undone like any other write.
 */
public record BackupComparison(Preview preview, Optional<WriteRequest> restore) {
  public BackupComparison {
    Objects.requireNonNull(preview);
    Objects.requireNonNull(restore);
  }
}
