package orgami.store;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * An Org file or a folder in the trash of the application directory, whole and as it was.
 *
 * @param place where it is now
 * @param file the path that it had in the workspace, where {@link FileOperation.RestoreFile} puts
 *     it back
 * @param time when it was put there
 * @param folder what is in it, if it is a folder
 */
public record TrashedFile(Path place, Path file, Instant time, Optional<Contents> folder) {
  public TrashedFile {
    Objects.requireNonNull(place);
    Objects.requireNonNull(file);
    Objects.requireNonNull(time);
    Objects.requireNonNull(folder);
  }

  /** One that is a file. */
  public TrashedFile(Path place, Path file, Instant time) {
    this(place, file, time, Optional.empty());
  }

  public boolean isFolder() {
    return folder.isPresent();
  }

  /**
   * How much is in a folder, at any depth.
   *
   * @param files those that would be files of the workspace in their former place
   * @param others all others, links included and folders not
   */
  public record Contents(int files, int others) {}
}
