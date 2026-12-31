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
   * @param received whether it is what this machine had before the last exchange, and not only what
   *     both sides have
   */
  public record Found(
      TextContent content, Optional<Version> version, boolean oldest, boolean received) {}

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
            return Optional.of(new Found(source.text(version.id()), oldest, false, false));
          }
        }
      } while (more.size() == AT_A_TIME);
      return oldest.isEmpty()
          ? Optional.empty()
          : Optional.of(new Found(source.text(oldest.get().id()), oldest, true, false));
    }
  }

  /**
   * What the note was before the last exchange. This is the commit that the page of the changes
   * starts from too, as long as the repository has it. Else it is the last commit that this
   * repository and the one it is exchanged with both have; empty if there is no repository or if it
   * was never exchanged.
   *
   * @param last what the last exchange brought, as {@link ExchangeNews#last} knows it
   */
  public static Optional<Found> lastExchange(
      Path note, HistoryAccess access, Optional<Received.Range> last) throws GitException {
    Path file = access.vault().realPath(note);
    Path directory = Objects.requireNonNull(file.getParent());
    if (!(Repository.find(access.git(), directory)
        instanceof Repository.Search.Found(Repository found))) {
      return Optional.empty();
    }
    try (Repository repository = found) {
      Optional<String> head = repository.head();
      if (head.isEmpty() || !file.startsWith(repository.top())) {
        return Optional.empty();
      }
      Optional<String> received =
          last.isPresent() && has(repository, last.get().before(), head.get())
              ? Optional.of(last.get().before())
              : Optional.empty();
      Optional<String> start = received;
      if (start.isEmpty()) {
        Optional<String> upstream = repository.upstream();
        if (upstream.isEmpty()) {
          return Optional.empty();
        }
        start = repository.commonAncestor(head.get(), upstream.get());
      }
      if (start.isEmpty()) {
        return Optional.empty();
      }
      String path = repository.top().relativize(file).toString().replace('\\', '/');
      TextContent content = repository.text(start.get(), path);
      String composed = Normalizer.normalize(path, Normalizer.Form.NFC);
      if (content instanceof TextContent.Absent && !composed.equals(path)) {
        // Git may name with one character what the files name with two.
        content = repository.text(start.get(), composed);
      }
      return Optional.of(new Found(content, Optional.empty(), false, received.isPresent()));
    }
  }

  /** Whether a commit is one of this repository: the exchange may have been that of another. */
  private static boolean has(Repository repository, String commit, String head)
      throws GitException {
    try {
      return repository.commonAncestor(commit, head).isPresent();
    } catch (GitException e) {
      if (e.kind() != GitException.Kind.UNREADABLE_ANSWER) {
        throw e;
      }
      return false;
    }
  }
}
