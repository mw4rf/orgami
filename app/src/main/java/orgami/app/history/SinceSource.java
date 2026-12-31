package orgami.app.history;

import java.nio.file.Path;
import java.text.Normalizer;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.app.session.HistoryAccess;
import orgami.engine.git.GitException;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.history.Version;
import orgami.engine.history.VersionId;
import orgami.engine.preferences.HistoryPreferences;

/**
 * Finds the text that a note had at some time. Looking writes nothing; not for the JavaFX thread.
 */
public final class SinceSource {
  private static final int AT_A_TIME = 50;

  /**
   * What a note was.
   *
   * @param version the version it is; empty for the text of the last exchange
   * @param oldest whether the note has no version from before the time that was asked for
   */
  public record Found(TextContent content, Optional<Version> version, boolean oldest) {}

  private SinceSource() {}

  /** What the note was just before an instant, or its oldest version; empty if it has none. */
  static Optional<Found> before(
      Path note, Instant instant, VersionSource.Finder finder, HistoryPreferences preferences)
      throws GitException {
    try (VersionSource source = finder.of(note, preferences)) {
      Optional<Version> oldest = Optional.empty();
      List<Version> more;
      do {
        more = source.next(AT_A_TIME);
        for (Version version : more) {
          if (version.id() instanceof VersionId.Now) {
            continue;
          }
          oldest = Optional.of(version);
          if (version.instant().isBefore(instant)) {
            return Optional.of(new Found(source.text(version.id()), oldest, false));
          }
        }
      } while (more.size() == AT_A_TIME);
      return oldest.isEmpty()
          ? Optional.empty()
          : Optional.of(new Found(source.text(oldest.get().id()), oldest, true));
    }
  }

  /**
   * What the note was in the last commit that this repository and the one it is exchanged with both
   * have; empty if there is no repository or if it was never exchanged.
   */
  public static Optional<Found> lastExchange(Path note, HistoryAccess access) throws GitException {
    Path file = access.vault().realPath(note);
    Path directory = Objects.requireNonNull(file.getParent());
    if (!(Repository.find(access.git(), directory)
        instanceof Repository.Search.Found(Repository found))) {
      return Optional.empty();
    }
    try (Repository repository = found) {
      Optional<String> head = repository.head();
      Optional<String> upstream = repository.upstream();
      if (head.isEmpty() || upstream.isEmpty() || !file.startsWith(repository.top())) {
        return Optional.empty();
      }
      Optional<String> common = repository.commonAncestor(head.get(), upstream.get());
      if (common.isEmpty()) {
        return Optional.empty();
      }
      String path = repository.top().relativize(file).toString().replace('\\', '/');
      TextContent content = repository.text(common.get(), path);
      String composed = Normalizer.normalize(path, Normalizer.Form.NFC);
      if (content instanceof TextContent.Absent && !composed.equals(path)) {
        // Git may name with one character what the files name with two.
        content = repository.text(common.get(), composed);
      }
      return Optional.of(new Found(content, Optional.empty(), false));
    }
  }
}
