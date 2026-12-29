package orgami.store;

import java.util.Optional;

/**
 * The content of a file that was not read.
 *
 * @param reason why
 */
public record UnreadContent(ReadOnlyReason reason) implements FileContent {
  @Override
  public Optional<Fingerprint> fingerprint() {
    return Optional.empty();
  }

  @Override
  public Optional<ReadOnlyReason> readOnlyReason() {
    return Optional.of(reason);
  }
}
