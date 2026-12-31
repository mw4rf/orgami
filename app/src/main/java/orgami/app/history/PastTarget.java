package orgami.app.history;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.history.VersionId;

/** Where a version that was looked for is opened. No {@code toString} shows a name or a text. */
public sealed interface PastTarget {
  /**
   * Among the versions of a note that is there, for {@link PastView#open}.
   *
   * @param file as the workspace names it now
   * @param version one of those that the bar of time has
   * @param sight the first line that has the words
   */
  record InNote(Path file, VersionId version, Sight sight) implements PastTarget {
    public InNote {
      Objects.requireNonNull(file);
      Objects.requireNonNull(version);
      Objects.requireNonNull(sight);
    }

    @Override
    public String toString() {
      return "InNote[" + version + "]";
    }
  }

  /** The note is no longer there: {@link DeletedNotesSheet} shows it. */
  final class Gone implements PastTarget {
    private final Path file;
    private final Optional<FolderPast.Hit> hit;

    Gone(FolderPast.Hit hit) {
      this.file = hit.found().file();
      this.hit = Optional.of(hit);
    }

    /** One that no search has found, to be shown as it last was. */
    public Gone(Path file) {
      this.file = Objects.requireNonNull(file);
      this.hit = Optional.empty();
    }

    Path file() {
      return file;
    }

    /** The version that was found; empty for the last one. */
    Optional<FolderPast.Hit> hit() {
      return hit;
    }
  }
}
