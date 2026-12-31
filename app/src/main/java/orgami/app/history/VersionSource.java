package orgami.app.history;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import orgami.engine.git.GitException;
import orgami.engine.git.TextContent;
import orgami.engine.history.Version;
import orgami.engine.history.VersionId;
import orgami.engine.preferences.HistoryPreferences;

/**
 * The versions of one note, newest first, and their texts, which are kept nowhere. Every method but
 * {@link #close} may wait for git or the disk, and is not for the JavaFX thread; {@link #next} is
 * for one thread at a time.
 */
public interface VersionSource extends AutoCloseable {
  /** Why there may be more versions than the list has. */
  enum Limit {
    /** Git was not found: there are only the copies that orgami has kept. */
    NO_GIT,
    /** Git does not say what it knows of the folder. */
    GIT_UNREADABLE,
    /** The copies that orgami has kept cannot be read. */
    BACKUPS_UNREADABLE
  }

  /** Finds the versions of notes. */
  @FunctionalInterface
  interface Finder {
    /**
     * Makes the source of a note, which the caller closes. Not for the JavaFX thread.
     *
     * @param preferences how many versions of a kind are looked for
     * @throws GitException if git gives no answer in time
     */
    VersionSource of(Path note, HistoryPreferences preferences) throws GitException;
  }

  /** Whether the note is in the folder of a repository, though perhaps in none of its commits. */
  boolean isInRepository();

  /** Known after the first {@link #next}. */
  Optional<Limit> limit();

  /**
   * Gives the next versions, at most so many; fewer only at the end.
   *
   * @throws GitException if the list cannot go on; another source has to be made then
   */
  List<Version> next(int count) throws GitException;

  /** Reads the text of a version of this source, or says why there is none. */
  TextContent text(VersionId version) throws GitException;

  /** Ends what is running. Neither a version nor a text can be asked for afterwards. */
  @Override
  void close();
}
