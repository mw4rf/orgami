package orgami.store;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.edit.LineDiff;

/**
 * What the journal and the backups still say of a write.
 *
 * @param operation its name, as in {@link WriteRequest}
 * @param file the file itself, links resolved
 * @param before what the file held
 * @param after what it held then
 * @param creation whether there was no file before
 * @param diff what changed, for display only; empty if neither the file nor a backup has the
 *     content of after the write any more
 */
public record WriteDetails(
    String operation,
    Path file,
    Instant time,
    Fingerprint before,
    Fingerprint after,
    boolean creation,
    Optional<LineDiff> diff) {
  public WriteDetails {
    Objects.requireNonNull(operation);
    Objects.requireNonNull(file);
    Objects.requireNonNull(time);
    Objects.requireNonNull(before);
    Objects.requireNonNull(after);
    Objects.requireNonNull(diff);
  }
}
