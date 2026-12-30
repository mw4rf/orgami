package orgami.store;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;

/**
 * An Org file in the trash of the application directory, whole and as it was.
 *
 * @param place where it is now
 * @param file the path that it had in the workspace, where {@link FileOperation.RestoreFile} puts
 *     it back
 * @param time when it was put there
 */
public record TrashedFile(Path place, Path file, Instant time) {
  public TrashedFile {
    Objects.requireNonNull(place);
    Objects.requireNonNull(file);
    Objects.requireNonNull(time);
  }
}
