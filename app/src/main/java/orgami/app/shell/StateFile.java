package orgami.app.shell;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import orgami.app.controls.PaneLayout;
import orgami.app.model.CapturePlace;
import orgami.app.shell.WindowState.Position;
import orgami.app.shell.WindowState.Shown;
import orgami.app.shell.WindowState.ShownFile;
import orgami.app.shell.WindowState.ShownView;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.StateDocument;
import orgami.store.ApplicationFile;

/**
 * The file {@code state.toml} of the application directory, where the window is found again at the
 * next start (plan/ARCHITECTURE.md §9). Losing it loses nothing: a value that makes no sense is
 * replaced by the default one, a damaged file by a new one. Keys of other versions are kept.
 *
 * <p>Changes are written when they have stopped for a moment, on a thread of its own, and at the
 * latest by {@link #close}.
 */
final class StateFile implements AutoCloseable {
  private static final Logger LOG = System.getLogger(StateFile.class.getName());
  private static final Duration CALM = Duration.ofSeconds(1);

  private static final PreferencePath WIDTH = PreferencePath.of("window", "width");
  private static final PreferencePath HEIGHT = PreferencePath.of("window", "height");
  private static final PreferencePath X = PreferencePath.of("window", "x");
  private static final PreferencePath Y = PreferencePath.of("window", "y");
  private static final PreferencePath FULL_SCREEN = PreferencePath.of("window", "full_screen");
  private static final PreferencePath SIDEBAR = PreferencePath.of("sidebar", "shown");
  private static final PreferencePath SIDEBAR_WIDTH = PreferencePath.of("sidebar", "width");
  private static final PreferencePath GROUPS = PreferencePath.of("sidebar", "groups");
  private static final PreferencePath INSPECTOR = PreferencePath.of("inspector", "shown");
  private static final PreferencePath INSPECTOR_WIDTH = PreferencePath.of("inspector", "width");
  private static final PreferencePath VIEW = PreferencePath.of("last", "view");
  private static final PreferencePath FILE = PreferencePath.of("last", "file");
  private static final PreferencePath CAPTURED = PreferencePath.of("capture", "recent");

  private final ApplicationFile file;
  private final Duration calm;
  private final ScheduledExecutorService thread =
      Executors.newSingleThreadScheduledExecutor(
          work -> Thread.ofPlatform().daemon().name("orgami-state").unstarted(work));

  // Guarded by this.
  private WindowState wanted;
  private WindowState written;
  private long changes;

  StateFile(Path dataDirectory) {
    this(dataDirectory, CALM);
  }

  StateFile(Path dataDirectory, Duration calm) {
    this.file = new ApplicationFile(dataDirectory.resolve("state.toml"));
    this.calm = calm;
  }

  // --- Reading ---------------------------------------------------------------

  /** Returns what the file holds, and the default for whatever it does not. */
  WindowState read() {
    StateDocument document;
    try {
      document = document(file.read());
    } catch (IOException e) {
      LOG.log(Level.WARNING, "The state of the window was not read: {0}", e.getMessage());
      return WindowState.DEFAULT;
    }
    WindowState defaults = WindowState.DEFAULT;
    PaneLayout panes = defaults.panes();
    Optional<Double> x = number(document, X);
    Optional<Double> y = number(document, Y);
    Optional<Shown> shownFile = text(document, FILE).flatMap(StateFile::path).map(ShownFile::new);
    return new WindowState(
        number(document, WIDTH).orElse(defaults.width()),
        number(document, HEIGHT).orElse(defaults.height()),
        x.isPresent() && y.isPresent()
            ? Optional.of(new Position(x.get(), y.get()))
            : Optional.empty(),
        flag(document, FULL_SCREEN).orElse(defaults.fullScreen()),
        new PaneLayout(
            flag(document, SIDEBAR).orElse(panes.sidebarShown()),
            number(document, SIDEBAR_WIDTH).orElse(panes.sidebarWidth()),
            flag(document, INSPECTOR).orElse(panes.inspectorShown()),
            number(document, INSPECTOR_WIDTH).orElse(panes.inspectorWidth())),
        Set.copyOf(texts(document, GROUPS)),
        shownFile.or(() -> text(document, VIEW).map(ShownView::new)),
        texts(document, CAPTURED).stream().flatMap(text -> capturePlace(text).stream()).toList());
  }

  private static StateDocument document(Optional<byte[]> content) {
    return content
        .flatMap(bytes -> StateDocument.parse(new String(bytes, StandardCharsets.UTF_8)))
        .orElse(StateDocument.EMPTY);
  }

  private static Optional<Double> number(StateDocument document, PreferencePath path) {
    return document
        .value(path)
        .filter(Number.class::isInstance)
        .map(value -> ((Number) value).doubleValue())
        .filter(Double::isFinite);
  }

  private static Optional<Boolean> flag(StateDocument document, PreferencePath path) {
    return document.value(path).filter(Boolean.class::isInstance).map(Boolean.class::cast);
  }

  private static Optional<String> text(StateDocument document, PreferencePath path) {
    return document
        .value(path)
        .filter(String.class::isInstance)
        .map(String.class::cast)
        .filter(text -> !text.isEmpty());
  }

  private static List<String> texts(StateDocument document, PreferencePath path) {
    return document.value(path).filter(List.class::isInstance).stream()
        .flatMap(value -> ((List<?>) value).stream())
        .filter(String.class::isInstance)
        .map(String.class::cast)
        .distinct()
        .toList();
  }

  /** A place is one text, the path and the titles on a line each: none of them has several. */
  private static Optional<CapturePlace> capturePlace(String text) {
    List<String> lines = List.of(text.split("\n", -1));
    return path(lines.getFirst())
        .map(file -> new CapturePlace(file, lines.subList(1, lines.size())));
  }

  private static String text(CapturePlace place) {
    return String.join(
        "\n", Stream.concat(Stream.of(place.file().toString()), place.titles().stream()).toList());
  }

  private static Optional<Path> path(String text) {
    try {
      return Optional.of(Path.of(text)).filter(Path::isAbsolute);
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  // --- Writing ---------------------------------------------------------------

  /** Takes note of a state, to be written soon. */
  synchronized void save(WindowState state) {
    if (thread.isShutdown() || state.equals(wanted)) {
      return;
    }
    wanted = state;
    long change = ++changes;
    thread.schedule(
        () -> {
          synchronized (this) {
            if (change == changes) {
              write();
            }
          }
        },
        calm.toMillis(),
        TimeUnit.MILLISECONDS);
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
      String text = text(document(before), wanted);
      byte[] content = text.getBytes(StandardCharsets.UTF_8);
      if (before.isEmpty() || !Arrays.equals(content, before.get())) {
        file.write(content, before);
      }
      written = wanted;
    } catch (IOException e) {
      LOG.log(Level.WARNING, "The state of the window was not written: {0}", e.getMessage());
    }
  }

  private static String text(StateDocument before, WindowState state) {
    try {
      return with(before, state).text();
    } catch (IllegalArgumentException e) {
      // A key has the place of a table.
      return with(StateDocument.EMPTY, state).text();
    }
  }

  private static StateDocument with(StateDocument before, WindowState state) {
    PaneLayout panes = state.panes();
    StateDocument after = set(before, WIDTH, state.width());
    after = set(after, HEIGHT, state.height());
    if (state.position().isPresent()) {
      after = set(after, X, state.position().get().x());
      after = set(after, Y, state.position().get().y());
    }
    after = set(after, FULL_SCREEN, state.fullScreen());
    after = set(after, SIDEBAR, panes.sidebarShown());
    after = set(after, SIDEBAR_WIDTH, panes.sidebarWidth());
    after = set(after, GROUPS, state.sidebarGroups().stream().sorted().toList());
    after = set(after, INSPECTOR, panes.inspectorShown());
    after = set(after, INSPECTOR_WIDTH, panes.inspectorWidth());
    if (state.shown().isPresent()) {
      Shown shown = state.shown().get();
      after = set(after, VIEW, shown instanceof ShownView(String name) ? name : "");
      after = set(after, FILE, shown instanceof ShownFile(Path path) ? path.toString() : "");
    }
    if (!state.captured().isEmpty() || after.value(CAPTURED).isPresent()) {
      after = set(after, CAPTURED, state.captured().stream().map(StateFile::text).toList());
    }
    return after;
  }

  private static StateDocument set(StateDocument document, PreferencePath path, Object value) {
    return document.value(path).filter(value::equals).isPresent()
        ? document
        : document.with(path, value);
  }
}
