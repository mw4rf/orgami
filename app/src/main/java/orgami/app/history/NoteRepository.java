package orgami.app.history;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Predicate;
import orgami.app.session.HistoryAccess;
import orgami.engine.git.GitException;
import orgami.engine.git.Repository;
import orgami.engine.history.Version;

/**
 * The repository that has a note, opened in the background to be read, and given up by the window
 * at any time: {@link #close} ends what reads it, or what is about to.
 */
final class NoteRepository implements AutoCloseable {
  /** What was opened. */
  sealed interface Search {}

  /**
   * @param isMine whether an author is who makes the commits here
   */
  record Found(Repository repository, Predicate<String> isMine) implements Search {
    Version.Origin origin(String author) {
      return isMine.test(author)
          ? new Version.Origin.ThisMachine()
          : new Version.Origin.OtherAuthor(author);
    }
  }

  record None(Repository.Reason reason) implements Search {}

  private Runnable ending = () -> {};
  private boolean closed;

  /**
   * Looks for the repository. Not for the JavaFX thread.
   *
   * @throws GitException if git gives no answer, or, as {@code INTERRUPTED}, if this was closed
   */
  Search open(Path note, HistoryAccess access) throws GitException {
    Path folder = folder(note, access);
    return switch (Repository.find(access.git(), folder)) {
      case Repository.Search.None(Repository.Reason reason) -> new None(reason);
      case Repository.Search.Found(Repository repository) -> {
        keep(repository::close);
        yield new Found(repository, TimelineSource.isMine(access.git().apply(folder)));
      }
    };
  }

  /** The folder of a note, or the nearest one above it that is there. */
  static Path folder(Path note, HistoryAccess access) {
    Path folder = Objects.requireNonNull(access.vault().realPath(note).getParent());
    while (!Files.isDirectory(folder) && folder.getParent() != null) {
      folder = folder.getParent();
    }
    return folder;
  }

  /** Has {@link #close} end something else too, before what was given earlier; or ends it now. */
  void keep(Runnable end) throws GitException {
    synchronized (this) {
      if (!closed) {
        Runnable earlier = ending;
        ending =
            () -> {
              end.run();
              earlier.run();
            };
        return;
      }
    }
    end.run();
    throw new GitException(GitException.Kind.INTERRUPTED);
  }

  /**
   * @throws GitException as {@code INTERRUPTED} if this was closed
   */
  void requireOpen() throws GitException {
    if (isClosed()) {
      throw new GitException(GitException.Kind.INTERRUPTED);
    }
  }

  synchronized boolean isClosed() {
    return closed;
  }

  @Override
  public void close() {
    Runnable end;
    synchronized (this) {
      closed = true;
      end = ending;
      ending = () -> {};
    }
    end.run();
  }
}
