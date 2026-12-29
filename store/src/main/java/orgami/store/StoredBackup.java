package orgami.store;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * What a file held just before a write, as the application keeps it.
 *
 * @param location the backup itself, a copy of the file
 * @param time when it was made
 * @param fingerprint of the content it holds
 * @param operation the name of the write that it was made for, as in {@link WriteRequest}; empty if
 *     the journal has it no longer
 */
public record StoredBackup(
    Path location, Instant time, Fingerprint fingerprint, Optional<String> operation) {
  public StoredBackup {
    Objects.requireNonNull(location);
    Objects.requireNonNull(time);
    Objects.requireNonNull(fingerprint);
    Objects.requireNonNull(operation);
  }
}
