package orgami.store;

import java.nio.file.Path;
import java.util.Objects;
import java.util.UUID;

/**
 * Designates a write that is on record, to undo it. Still valid after a restart, as long as the
 * journal keeps the write.
 *
 * @param transaction its identifier in the journal
 * @param file the file, as the request named it
 */
public record UndoToken(UUID transaction, Path file) {
  public UndoToken {
    Objects.requireNonNull(transaction);
    Objects.requireNonNull(file);
  }
}
