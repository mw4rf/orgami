package orgami.app.shell;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import orgami.app.model.KeptPlaces;
import orgami.app.model.KeptPlaces.Opening;
import orgami.app.model.KeptPlaces.Place;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.StateDocument;
import orgami.store.ApplicationFile;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The file {@code places.toml} of the application directory, with the files that the user has
 * pinned and those opened last. What makes no sense in it is left out; keys of other versions are
 * kept, and a damaged file is replaced. It is not {@code state.toml}, which may be deleted without
 * losing anything: a pin is the work of the user.
 *
 * <p>A change is written at once on a thread of its own, and at the latest by {@link #close}.
 */
final class PlacesFile implements AutoCloseable {
  private static final Log LOG = Log.of(PlacesFile.class);
  private static final PreferencePath PINNED = PreferencePath.of("sidebar", "pinned");
  private static final PreferencePath RECENT = PreferencePath.of("sidebar", "recent");

  private final ApplicationFile file;
  private final ExecutorService thread =
      Executors.newSingleThreadExecutor(
          work -> Thread.ofPlatform().daemon().name("orgami-places").unstarted(work));

  // Guarded by this. Null as long as nothing was said.
  private KeptPlaces wanted;
  private KeptPlaces written;

  /** The pins that an import has set, which go before those of the window; null if none has. */
  private List<Place> kept;

  private List<Place> writtenKept;

  PlacesFile(Path dataDirectory) {
    this.file = new ApplicationFile(dataDirectory.resolve("places.toml"));
  }

  /** Returns what the file holds; nothing if there is none. */
  KeptPlaces read() {
    try {
      StateDocument document = document(file.read());
      return new KeptPlaces(places(document, PINNED), places(document, RECENT));
    } catch (IOException e) {
      LOG.warning("The pinned and the recent files were not read: {0}", LogValue.type(e));
      return KeptPlaces.NONE;
    }
  }

  /**
   * Returns the pinned files that the file holds, in their order. What waits to be written is not
   * seen.
   */
  List<Place> pinned() {
    return read().pinned();
  }

  private static StateDocument document(Optional<byte[]> content) {
    return content
        .flatMap(bytes -> StateDocument.parse(new String(bytes, StandardCharsets.UTF_8)))
        .orElse(StateDocument.EMPTY);
  }

  private static List<Place> places(StateDocument document, PreferencePath path) {
    return document.value(path).filter(List.class::isInstance).stream()
        .flatMap(value -> ((List<?>) value).stream())
        .filter(String.class::isInstance)
        .flatMap(text -> place((String) text).stream())
        .toList();
  }

  /** A place is one text: how it is opened, a space and the path. */
  private static Optional<Place> place(String text) {
    int space = text.indexOf(' ');
    if (space < 0) {
      return Optional.empty();
    }
    try {
      Path path = Path.of(text.substring(space + 1));
      return Opening.of(text.substring(0, space))
          .filter(_ -> path.isAbsolute())
          .map(opening -> new Place(path, opening));
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  private static List<String> texts(List<Place> places) {
    return places.stream().map(place -> place.opening().word() + " " + place.file()).toList();
  }

  /** Keeps other places. */
  synchronized void save(KeptPlaces places) {
    if (thread.isShutdown() || places.equals(wanted)) {
      return;
    }
    wanted = places;
    thread.execute(this::write);
  }

  /**
   * Gives the pinned files of an import, for the next start: from now on each write of the file
   * holds these, whatever the window pins or unpins. The recent files are written as before. The
   * file is written at once. A second call takes the place of the first.
   */
  synchronized void keepPinned(List<Place> pinned) {
    kept = new KeptPlaces(pinned, List.of()).pinned();
    if (thread.isShutdown()) {
      write();
    } else {
      thread.execute(this::write);
    }
  }

  /**
   * As {@link #keepPinned}, with the places as the file writes them: how each is opened, a space
   * and its path. A text that makes no place is left out, as it is when the file is read.
   */
  void keepPinnedTexts(List<String> places) {
    keepPinned(places.stream().flatMap(text -> place(text).stream()).toList());
  }

  /**
   * Writes what waits now, before it returns.
   *
   * @return whether the file has it; if not, the next write tries again
   */
  synchronized boolean flush() {
    write();
    return isWritten();
  }

  /** Writes what is not written yet, before it returns. */
  @Override
  public synchronized void close() {
    thread.shutdown();
    write();
  }

  private boolean isWritten() {
    return Objects.equals(wanted, written) && Objects.equals(kept, writtenKept);
  }

  private synchronized void write() {
    if (isWritten()) {
      return;
    }
    try {
      Optional<byte[]> before = file.read();
      byte[] content = text(document(before)).getBytes(StandardCharsets.UTF_8);
      if (before.isEmpty() || !Arrays.equals(content, before.get())) {
        file.write(content, before);
      }
      written = wanted;
      writtenKept = kept;
    } catch (IOException e) {
      LOG.warning("The pinned and the recent files were not written: {0}", LogValue.type(e));
    }
  }

  private String text(StateDocument before) {
    try {
      return changed(before).text();
    } catch (IllegalArgumentException e) {
      // A key has the place of a table.
      return changed(StateDocument.EMPTY).text();
    }
  }

  private StateDocument changed(StateDocument before) {
    StateDocument after = before.with(PINNED, texts(kept == null ? wanted.pinned() : kept));
    // As long as no window has said anything, the recent files are those of the file.
    return wanted == null ? after : after.with(RECENT, texts(wanted.recent()));
  }
}
