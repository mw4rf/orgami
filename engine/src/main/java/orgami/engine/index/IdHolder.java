package orgami.engine.index;

import java.nio.file.Path;
import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * What has an identifier: an entry, or a whole file by the drawer before its first headline.
 *
 * @param entry nothing for the file
 * @param id as written; letter case is part of it
 * @param span the value of the property
 */
public record IdHolder(Path file, Optional<EntryInfo> entry, String id, Span span) {
  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "IdHolder[span=" + span + "]";
  }
}
