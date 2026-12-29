package orgami.cli.apply;

import java.nio.file.Path;
import java.util.Optional;
import orgami.engine.settings.OrgFile;

/**
 * What a reference designates: an entry, a file, or a file to create.
 *
 * @param path as in the workspace
 * @param file as displayed; empty if it is to be created
 * @param entry its place in {@code Document.allEntries}; -1 for the file
 */
record Place(Path path, Optional<OrgFile> file, int entry) {
  boolean isEntry() {
    return entry >= 0;
  }

  boolean isNew() {
    return file.isEmpty();
  }

  /** Returns the file, which must be there. */
  OrgFile existing() {
    return file.orElseThrow(() -> Stopped.wrong("the file does not exist"));
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "Place[entry=" + entry + "]";
  }
}
