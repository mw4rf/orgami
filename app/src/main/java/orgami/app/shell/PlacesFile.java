package orgami.app.shell;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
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

  /** Writes what is not written yet, before it returns. */
  @Override
  public synchronized void close() {
    thread.shutdown();
    write();
  }

  private synchronized void write() {
    if (wanted == null || wanted.equals(written)) {
      return;
    }
    try {
      Optional<byte[]> before = file.read();
      byte[] content = text(document(before)).getBytes(StandardCharsets.UTF_8);
      if (before.isEmpty() || !Arrays.equals(content, before.get())) {
        file.write(content, before);
      }
      written = wanted;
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
    return before.with(PINNED, texts(wanted.pinned())).with(RECENT, texts(wanted.recent()));
  }
}
