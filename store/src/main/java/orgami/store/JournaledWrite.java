package orgami.store;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * That a write was made, and nothing of what it wrote: neither text nor the fingerprint of any.
 *
 * @param operation its name, as in {@link WriteRequest}, never text of the file
 * @param file the file or the folder itself, links resolved
 * @param movedTo the other place that the file or the folder has got, if it has got one
 * @param time when it began
 * @param pair what the two writes of a pair have in common; empty for a write on its own
 */
public record JournaledWrite(
    String operation, Path file, Optional<Path> movedTo, Instant time, Optional<UUID> pair) {
  public JournaledWrite {
    Objects.requireNonNull(operation);
    Objects.requireNonNull(file);
    Objects.requireNonNull(movedTo);
    Objects.requireNonNull(time);
    Objects.requireNonNull(pair);
  }
}
