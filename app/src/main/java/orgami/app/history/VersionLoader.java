package orgami.app.history;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import orgami.app.work.Background;
import orgami.engine.git.GitException;
import orgami.engine.git.TextContent;
import orgami.engine.history.Version;
import orgami.engine.history.VersionId;
import orgami.engine.preferences.HistoryPreferences;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Reads the versions of a note in the background, some at a time, so that they can be used while
 * the list grows. At most one source is open, or two while a list is read again; {@link #close}
 * leaves none. Used on the JavaFX Application Thread.
 */
final class VersionLoader {
  private static final Log LOG = Log.of(VersionLoader.class);

  /** So few that the first ones are there at once. */
  private static final int AT_A_TIME = 50;

  /** What is known of the list. */
  enum State {
    /** No note. */
    NONE,
    LOADING,
    COMPLETE,
    /** Git gave no answer; what was read before stays. */
    FAILED
  }

  /** One reading of the list. */
  private static final class Reading {
    private final Path note;
    private final HistoryPreferences preferences;
    private final List<Version> versions = new ArrayList<>();
    private State state = State.LOADING;

    /** Null until the background has made it. */
    private VersionSource source;

    private boolean closed;

    Reading(Path note, HistoryPreferences preferences) {
      this.note = note;
      this.preferences = preferences;
    }

    /** Takes the source that was made, unless nobody wants it any more. */
    synchronized VersionSource take(VersionSource made) throws GitException {
      if (closed) {
        made.close();
        throw new GitException(GitException.Kind.INTERRUPTED);
      }
      source = made;
      return made;
    }

    synchronized Optional<VersionSource> source() {
      return Optional.ofNullable(source);
    }

    synchronized void close() {
      closed = true;
      if (source != null) {
        source.close();
      }
    }
  }

  private final VersionSource.Finder finder;
  private final Background.Slot listing;
  private final Runnable onChange;

  /** What is shown; null without a note. */
  private Reading shown;

  /** What takes its place once it is complete; null if nothing does. */
  private Reading next;

  /**
   * @param onChange is told whenever there are more versions, or another {@link #state}
   */
  VersionLoader(VersionSource.Finder finder, Background background, Runnable onChange) {
    this.finder = finder;
    this.listing = background.slot();
    this.onChange = onChange;
  }

  State state() {
    return shown == null ? State.NONE : shown.state;
  }

  /** Newest first, without the note as it is now. */
  List<Version> versions() {
    return shown == null ? List.of() : List.copyOf(shown.versions);
  }

  boolean isInRepository() {
    return source().map(VersionSource::isInRepository).orElse(false);
  }

  Optional<VersionSource.Limit> limit() {
    return source().flatMap(VersionSource::limit);
  }

  private Optional<VersionSource> source() {
    return shown == null ? Optional.empty() : shown.source();
  }

  /** Reads the versions of a note from the newest one on; what was read before goes at once. */
  void load(Path note, HistoryPreferences preferences) {
    close();
    shown = new Reading(note, preferences);
    readMore(shown);
    onChange.run();
  }

  /** Reads the list of the same note again. What there is stays until the new one is complete. */
  void again(HistoryPreferences preferences) {
    if (shown == null) {
      return;
    }
    if (shown.state != State.COMPLETE) {
      load(shown.note, preferences);
      return;
    }
    forgetNext();
    next = new Reading(shown.note, preferences);
    readMore(next);
  }

  /** Keeps the list as it is; one that is read again is given up. Returns whether one was. */
  boolean stay() {
    boolean reads = next != null;
    forgetNext();
    return reads;
  }

  private void forgetNext() {
    if (next != null) {
      listing.cancel();
      next.close();
      next = null;
    }
  }

  /** Ends the reading and closes every source. */
  void close() {
    listing.cancel();
    forgetNext();
    if (shown != null) {
      shown.close();
      shown = null;
    }
  }

  private void readMore(Reading reading) {
    listing.submit(
        () -> {
          VersionSource source = reading.source().orElse(null);
          if (source == null) {
            source = reading.take(finder.of(reading.note, reading.preferences));
          }
          return source.next(AT_A_TIME);
        },
        more -> {
          more.stream()
              .filter(version -> !(version.id() instanceof VersionId.Now))
              .forEach(reading.versions::add);
          if (more.size() < AT_A_TIME) {
            reading.state = State.COMPLETE;
            if (reading == next) {
              shown.close();
              shown = next;
              next = null;
            }
          } else {
            readMore(reading);
          }
          if (reading == shown) {
            onChange.run();
          }
        },
        failure -> {
          tell(failure);
          if (reading == next) {
            // The list that is there is an old one, but a good one.
            forgetNext();
            return;
          }
          reading.state = State.FAILED;
          onChange.run();
        });
  }

  private static void tell(Throwable failure) {
    // The message of another exception may hold a path.
    if (failure instanceof GitException git) {
      LOG.warning("The versions of a note could not be read: {0}", LogValue.code(git.kind()));
    } else {
      LOG.error("The versions of a note could not be read: {0}", LogValue.type(failure));
    }
  }

  /** What reads texts of the versions of the list, for the background; nothing without a list. */
  Optional<Texts> texts() {
    return source().map(source -> source::text);
  }

  /** Reads the text of a version. Not for the JavaFX thread. */
  @FunctionalInterface
  interface Texts {
    TextContent text(VersionId version) throws GitException;
  }

  /** Reads something in the background, and says in the log why it could not be. */
  static <T> void submit(
      Background.Slot slot, Callable<T> work, Consumer<T> done, Runnable failed) {
    slot.submit(
        work,
        done,
        failure -> {
          tell(failure);
          failed.run();
        });
  }
}
