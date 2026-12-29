package orgami.store;

import java.util.Optional;

/**
 * What could be made of the bytes of a file. Only an {@link OrgText} can ever be the base of a
 * write; the two others always have a reason not to be.
 */
public sealed interface FileContent permits OrgText, DisplayText, UnreadContent {
  /** Identifies the bytes this was made from; empty if they were not read. */
  Optional<Fingerprint> fingerprint();

  /** Why a file with this content is read-only, whatever its name and place. */
  Optional<ReadOnlyReason> readOnlyReason();
}
