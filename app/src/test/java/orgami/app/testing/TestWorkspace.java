package orgami.app.testing;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.platform.WakeUps;
import orgami.app.session.Environment;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.theme.ColorPalette;
import orgami.app.work.Background;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.engine.sync.GitSync;
import orgami.store.ChangeDetector;
import orgami.store.FileSnapshot;
import orgami.store.OrderedFiles;
import orgami.store.OrgText;
import orgami.store.Workspace;
import orgami.store.WritePolicy;

/**
 * A home directory, a data directory and Org files in a temporary directory, with the sessions
 * opened on them. The test closes it. The content is written here as another program would.
 */
public final class TestWorkspace implements AutoCloseable {
  /** A session looks for changes when it is asked to, not by itself. */
  private static final ChangeDetector.Timing ON_REQUEST =
      new ChangeDetector.Timing(Duration.ofHours(1), Duration.ofMillis(1), Duration.ofHours(1));

  /** Those of all workspaces that are not closed, for {@link #describeSessions}. */
  private static final Set<Session> OPEN = ConcurrentHashMap.newKeySet();

  /** What a window is built with that has the three panes, as most tests of the window want it. */
  public static final InterfacePreferences PANES = InterfacePreferences.DEFAULTS.with(Layout.PANES);

  private final Path directory;
  private final List<Session> sessions = new ArrayList<>();

  /** Asked by the sessions; may be changed at any time. */
  public volatile LocalDate today = SampleAgenda.TODAY;

  /** Whether a shortcut can work in every application, as on macOS. */
  public boolean globalShortcut = true;

  public WakeUps wakeUps = WakeUps.NONE;

  /**
   * How the window is arranged, whatever the preferences of the test say. A test about the layouts
   * themselves empties it, and writes the layout in its preferences.
   */
  public Optional<Layout> layout = Optional.of(Layout.PANES);

  /** Used by the sessions opened next, as what follows. */
  public ChangeDetector.Timing timing = ON_REQUEST;

  /** The preferences for which {@link #timing} was asked for. */
  public final List<WorkspacePreferences> asked = new CopyOnWriteArrayList<>();

  /** The time that changes record. */
  public Clock clock = Clock.fixed(Instant.parse("2026-12-02T09:30:00Z"), ZoneOffset.UTC);

  public Function<Preferences, WritePolicy> policy = Environment.Writing.DEFAULT.policy();

  /** Opens the folder of the sessions, on the drive itself unless a test wants another. */
  public Environment.Writing.Opening opening = Workspace::open;

  /** Nothing is kept unless a test wants it. */
  public Environment.LastSeen lastSeen = Environment.LastSeen.NOT_KEPT;

  /** There is no git unless a test gives one. */
  public GitSync git =
      new GitSync(
          _ -> {
            throw new IOException("no git in this test");
          },
          GitSync.Limits.DEFAULT);

  /** What runs git to read versions; there is none unless a test gives one. */
  public Function<Path, GitProcess> history =
      directory ->
          new GitProcess(
              _ -> {
                throw new IOException("no git in this test");
              },
              directory,
              GitEnvironment.inherited());

  /** No shell is asked, whatever the preferences say, unless a test gives one of its own. */
  public Environment.GitPlaces gitPlaces =
      (_, executable) -> new GitEnvironment(GitEnvironment.Source.INHERIT, executable);

  /** Whether the session is that of a run that no user has asked for. */
  public boolean withoutGit;

  public Executor loader = loader();

  /** What a {@link orgami.app.shell.Workbench} that is made on these files works with. */
  public Executor work = loader();

  public TestWorkspace(Path directory) {
    this.directory = directory;
  }

  public Path home() {
    return directory.resolve("home");
  }

  public Path data() {
    return directory.resolve("data");
  }

  /** The folder of the Org files. */
  public Path root() {
    return directory.resolve("files");
  }

  public Path demo() {
    return root().resolve("agenda/demo.org");
  }

  /** Writes a file under {@link #root}. */
  public Path write(String name, String text) {
    return write(root().resolve(name), text.getBytes(StandardCharsets.UTF_8));
  }

  public Path write(Path file, byte[] content) {
    try {
      Files.createDirectories(file.getParent());
      return Files.write(file, content);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Reads a file. It never keeps the application from replacing it: see {@link OrderedFiles}. */
  public String read(Path file) {
    return new String(OrderedFiles.read(file), StandardCharsets.UTF_8);
  }

  /**
   * The Org files directly in {@link #root}. While the application writes, the folder also has a
   * file of the write, which may be gone when it is read.
   */
  public List<Path> orgFiles() {
    try (Stream<Path> all = Files.list(root())) {
      return all.filter(file -> file.toString().endsWith(".org")).sorted().toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Replaces a text that must be in a file once, as an editor does. */
  public void edit(Path file, String before, String after) {
    String text = read(file);
    if (text.indexOf(before) < 0 || text.indexOf(before) != text.lastIndexOf(before)) {
      throw new IllegalArgumentException("not there once");
    }
    write(file, text.replace(before, after).getBytes(StandardCharsets.UTF_8));
  }

  /** Every file and folder of the user and of the application, with its content and its time. */
  public Map<Path, String> disk() {
    Map<Path, String> found = new TreeMap<>();
    try (Stream<Path> paths = Files.walk(directory)) {
      for (Path path : paths.toList()) {
        found.put(
            path,
            Files.getLastModifiedTime(path)
                + (Files.isRegularFile(path)
                    ? " " + Arrays.hashCode(Files.readAllBytes(path))
                    : ""));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return found;
  }

  public Path preferencesFile() {
    return data().resolve("preferences.toml");
  }

  public void preferences(String text) {
    write(preferencesFile(), text.getBytes(StandardCharsets.UTF_8));
  }

  /** Returns a path written with slashes as the windows show it on this system. */
  public static String shown(String path) {
    return path.replace("/", FileSystems.getDefault().getSeparator());
  }

  /**
   * Returns a path as a string of the preferences: the backslashes of Windows are escapes there.
   */
  public static String quoted(Object path) {
    return "\"" + escaped(path) + "\"";
  }

  /** Returns a path as a part of such a string. */
  public static String escaped(Object path) {
    return path.toString().replace("\\", "\\\\");
  }

  /** Returns what a window is built with, in other colours. */
  public static InterfacePreferences inPalette(String palette, InterfacePreferences other) {
    return other.withPalette(palette);
  }

  /** Returns the file of a palette that gives every token the same colour. */
  public static String palette(String color) {
    String rule =
        ColorPalette.tokens().stream()
            .map(token -> token + ": " + color + ";")
            .collect(Collectors.joining("\n", ".root {", "}"));
    return rule + "@media (prefers-color-scheme: dark) {" + rule + "}";
  }

  /**
   * Copies the demonstration file, and its preferences with the folder of this workspace. Git is on
   * demand there: by itself, it would always say here that it is not ready.
   */
  public TestWorkspace withDemo() {
    write("agenda/demo.org", resource("/demo/demo.org"));
    preferences(
        resource("/demo/preferences.toml")
            .replace("[\"~/org\"]", "[" + quoted(root()) + "]")
            .replace("[git]\n", "[git]\ncommit = \"manual\"\nsync = \"manual\"\n"));
    return this;
  }

  /** Takes out the span of the calendar, by which the window would start with it. */
  public TestWorkspace withoutSpan() {
    preferences(read(preferencesFile()).replaceFirst("(?m)^default_span = .*$", ""));
    return this;
  }

  public static String resource(String name) {
    try (InputStream stream = TestWorkspace.class.getResourceAsStream(name)) {
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * Makes a session that is not started. Those made before are closed: one at a time has the data
   * directory.
   */
  public Session session(Optional<Path> override) {
    close();
    Environment environment =
        new Environment(
            data(),
            home(),
            override,
            () -> today,
            loader,
            wanted -> {
              asked.add(wanted);
              return timing;
            },
            new Environment.Writing(clock, policy, opening),
            git,
            (directory, _) -> history.apply(directory),
            gitPlaces,
            lastSeen,
            globalShortcut,
            () -> "herons",
            wakeUps,
            layout);
    Session session = new Session(withoutGit ? environment.withoutGit() : environment);
    sessions.add(session);
    OPEN.add(session);
    return session;
  }

  /**
   * Says how far the open sessions are, what is wrong with their preferences and files, and which
   * changes were refused. On the JavaFX Application Thread.
   */
  static void describeSessions(StringBuilder text) {
    for (Session session : OPEN) {
      SessionState state = session.stateProperty().get();
      text.append("\n  session: ").append(state.phase());
      state.preferenceProblems().forEach(one -> text.append("\n  preferences: ").append(one));
      state.problems().forEach(one -> text.append("\n  problem: ").append(one.kind()));
      // With identifiers for a whole file, the text that is waited for may have been there briefly.
      session
          .writer()
          .undoableProperty()
          .get()
          .ifPresent(name -> text.append("\n  written last: ").append(name));
      session
          .writer()
          .incidents()
          .forEach(one ->
              text.append("\n  not written: ")
                  .append(one.operation())
                  .append(' ')
                  .append(one.code()));
    }
  }

  /** Starts a session and waits until its files are read. */
  public Session open() {
    Session session = session(Optional.empty());
    session.start();
    await(session, state -> state.phase() instanceof Ready);
    return session;
  }

  /**
   * Has a session look for changes, and waits until it has some files as they are now, deleted ones
   * included. That it has another state than before would say nothing: a reading that was asked for
   * earlier may end later than a write, or have seen a part of it.
   *
   * <p>After a change of something else, such as the preferences, the day or the permissions of a
   * file, call {@link Session#refresh} and {@link #await} the state that has just that.
   */
  public SessionState refresh(Session session, Path... written) {
    if (written.length == 0) {
      throw new IllegalArgumentException("no file to wait for");
    }
    Map<Path, Optional<String>> texts = new HashMap<>();
    for (Path file : written) {
      texts.put(file, Files.exists(file) ? Optional.of(read(file)) : Optional.empty());
    }
    session.refresh();
    return await(
        session,
        state ->
            texts.entrySet().stream()
                .allMatch(text -> text(state, text.getKey()).equals(text.getValue())));
  }

  private static Optional<String> text(SessionState state, Path file) {
    return Optional.ofNullable(state.content().files().get(file))
        .map(FileSnapshot::content)
        .map(content -> content instanceof OrgText org ? org.document().text() : "not Org text");
  }

  public static SessionState await(Session session, Predicate<SessionState> condition) {
    HeadlessFx.waitUntil(
        "state", Duration.ofMinutes(1), () -> condition.test(session.stateProperty().get()));
    return HeadlessFx.call(() -> session.stateProperty().get());
  }

  /** Returns once nothing more is written. */
  @Override
  public void close() {
    sessions.forEach(Session::close);
    sessions.forEach(
        session -> session.closed().toCompletableFuture().orTimeout(1, TimeUnit.MINUTES).join());
    sessions.forEach(OPEN::remove);
    sessions.clear();
  }

  /** Returns the background of a window; see {@link #loader()}. */
  public static Background background() {
    return new Background(loader());
  }

  /** The threads end when they have nothing to do: those of all tests of a run are too many. */
  private static Executor loader() {
    ThreadPoolExecutor pool =
        new ThreadPoolExecutor(
            4,
            4,
            2,
            TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(),
            work -> Thread.ofPlatform().daemon().unstarted(work));
    pool.allowCoreThreadTimeOut(true);
    return pool;
  }
}
