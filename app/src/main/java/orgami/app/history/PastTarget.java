package orgami.app.history;

import java.nio.file.Path;
import java.util.Objects;
import orgami.engine.history.VersionId;

/** Where a version that the search found is opened. No {@code toString} shows a name or a text. */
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
    private final FolderPast.Hit hit;

    Gone(FolderPast.Hit hit) {
      this.hit = Objects.requireNonNull(hit);
    }

    FolderPast.Hit hit() {
      return hit;
    }
  }
}
