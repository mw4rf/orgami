package orgami.app.session;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import orgami.app.platform.SystemPresence;
import orgami.app.platform.WakeUps;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.git.ProcessStarter;
import orgami.engine.git.Questions;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.engine.sync.GitSync;
import orgami.store.ChangeDetector;
import orgami.store.EmacsPolicy;
import orgami.store.SyntaxResolver;
import orgami.store.WhenLocked;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WritePolicy;

/**
 * What a {@link Session} takes from the machine. Everything that a test must be able to replace is
 * here, first of all the places that it reads and writes.
 *
 * @param dataDirectory where {@code preferences.toml} is; made when something is written there
 * @param home what a leading {@code ~} stands for in the preferences
 * @param workspace a directory to open in place of those of the preferences, which are then never
 *     written
 * @param today asked again every minute, as the day may change while the application runs
 * @param loader runs the reading and the parsing; it must not use the JavaFX thread
 * @param timing makes, from the preferences, how often to look for changes of other programs
 * @param writing what writes need
 * @param git runs the synchronisations; one for each session, as it lets no two of them meet
 * @param history makes what runs git in a directory to read the versions of a note, with where git
 *     is found
 * @param gitPlaces makes, from the preferences, where git and the agent of ssh are found
 * @param lastSeen the instant up to which reminders were shown
 * @param globalShortcut whether a shortcut can work in every application on this system
 * @param hostName gives the name of this machine, for the message of a commit that wants it; it may
 *     take its time
 * @param wakeUps notice changes of other programs sooner than {@code timing} says
 * @param layout how the window is arranged, whatever the preferences say; nothing to follow them
 */
public record Environment(
    Path dataDirectory,
    Path home,
    Optional<Path> workspace,
    Supplier<LocalDate> today,
    Executor loader,
    Function<WorkspacePreferences, ChangeDetector.Timing> timing,
    Writing writing,
    GitSync git,
    BiFunction<Path, GitEnvironment, GitProcess> history,
    GitPlaces gitPlaces,
    LastSeen lastSeen,
    boolean globalShortcut,
    Supplier<String> hostName,
    WakeUps wakeUps,
    Optional<Layout> layout) {
  /**
   * What writes need.
   *
   * @param clock gives the time that changes record, in the time zone of the user
   * @param policy makes, from the preferences, what may object to a write, such as an Emacs that
   *     has the file open; asked again each time that a folder is opened
   * @param opening opens the folder, on whose drive the store then writes too
   */
  public record Writing(Clock clock, Function<Preferences, WritePolicy> policy, Opening opening) {
    /** Opens a folder, as {@link Workspace#open} does. A test has another drive in its place. */
    @FunctionalInterface
    public interface Opening {
      Workspace open(WorkspaceSettings settings, SyntaxResolver resolver, Executor executor);
    }

    /** That of the application. */
    public static final Writing DEFAULT =
        new Writing(
            Clock.systemDefaultZone(),
            preferences ->
                EmacsPolicy.of(
                    switch (preferences.emacs().lockFiles()) {
                      case WARN -> WhenLocked.WARN;
                      case REFUSE -> WhenLocked.REFUSE;
                      case IGNORE -> WhenLocked.IGNORE;
                    }),
            Workspace::open);

    public Writing {
      Objects.requireNonNull(clock);
      Objects.requireNonNull(policy);
      Objects.requireNonNull(opening);
    }
  }

  /** Makes where git is found. A test has another shell in the place of that of the user. */
  @FunctionalInterface
  public interface GitPlaces {
    /**
     * @param executable the git to run; empty for the first one of the search path
     */
    GitEnvironment of(GitEnvironment.Source source, Optional<Path> executable);
  }

  /**
   * A reminder that waits, or that nobody was told of yet.
   *
   * @param reminder a digest of what makes it the same one: nothing of its entry can be read there
   * @param due when it fell due first
   * @param until when it comes, or came, back; {@code due} if it was never put off
   */
  public record Waiting(String reminder, Instant due, Instant until) {}

  /**
   * The instant up to which reminders were shown, and those that wait, kept between two starts.
   * Used on the thread of the session.
   */
  public interface LastSeen {
    /**
     * Returns the one that was saved last, even if it is not on disk yet; nothing if there is none,
     * or none that makes sense.
     */
    Optional<Instant> read();

    /** Keeps another one, which may take a moment; nothing once there are no reminders. */
    void save(Optional<Instant> seen);

    /** Returns the reminders that were saved last as {@link #save(Optional)} does the instant. */
    List<Waiting> waiting();

    /** Keeps others in their place. */
    void saveWaiting(List<Waiting> waiting);

    /** Keeps nothing: what falls due while orgami is closed is never listed. */
    LastSeen NOT_KEPT =
        new LastSeen() {
          @Override
          public Optional<Instant> read() {
            return Optional.empty();
          }

          @Override
          public void save(Optional<Instant> seen) {}

          @Override
          public List<Waiting> waiting() {
            return List.of();
          }

          @Override
          public void saveWaiting(List<Waiting> waiting) {}
        };
  }

  public Environment {
    dataDirectory = dataDirectory.toAbsolutePath().normalize();
    home = home.toAbsolutePath().normalize();
    workspace = workspace.map(path -> path.toAbsolutePath().normalize());
    Objects.requireNonNull(today);
    Objects.requireNonNull(loader);
    Objects.requireNonNull(timing);
    Objects.requireNonNull(writing);
    Objects.requireNonNull(git);
    Objects.requireNonNull(history);
    Objects.requireNonNull(gitPlaces);
    Objects.requireNonNull(lastSeen);
    Objects.requireNonNull(hostName);
    Objects.requireNonNull(wakeUps);
    Objects.requireNonNull(layout);
  }

  /** Returns this environment with a place for the instant up to which reminders were shown. */
  public Environment keeping(LastSeen lastSeen) {
    return new Environment(
        dataDirectory,
        home,
        workspace,
        today,
        loader,
        timing,
        writing,
        git,
        history,
        gitPlaces,
        lastSeen,
        globalShortcut,
        hostName,
        wakeUps,
        layout);
  }

  /** Returns this environment with what notices changes of other programs sooner. */
  public Environment with(WakeUps wakeUps) {
    return new Environment(
        dataDirectory,
        home,
        workspace,
        today,
        loader,
        timing,
        writing,
        git,
        history,
        gitPlaces,
        lastSeen,
        globalShortcut,
        hostName,
        wakeUps,
        layout);
  }

  /** The git of a run that has none: it starts nothing. */
  private static final GitSync NO_GIT =
      new GitSync(
          _ -> {
            throw new IOException("no git in this run");
          },
          GitSync.Limits.DEFAULT);

  /**
   * Whether git may be asked for anything by itself or by the command Sync: not in a run that no
   * user has asked for ({@link #withoutGit}), where git is as if it were turned off.
   */
  public boolean hasGit() {
    return git != NO_GIT;
  }

  /**
   * Returns this environment without any git, nor the shell that would tell where it is: for a run
   * that no user has asked for, whose preferences may let versions be made by themselves. Nothing
   * is started and nothing is said of it: the window is as with {@code git.enabled = false}.
   */
  public Environment withoutGit() {
    return new Environment(
        dataDirectory,
        home,
        workspace,
        today,
        loader,
        timing,
        writing,
        NO_GIT,
        (directory, _) ->
            new GitProcess(
                _ -> {
                  throw new IOException("no git in this run");
                },
                directory,
                GitEnvironment.inherited()),
        (_, _) -> GitEnvironment.inherited(),
        lastSeen,
        globalShortcut,
        hostName,
        wakeUps,
        layout);
  }

  /**
   * Returns this environment with a layout in place of that of the preferences, if one is given.
   */
  public Environment arrangedAs(Optional<Layout> layout) {
    return new Environment(
        dataDirectory,
        home,
        workspace,
        today,
        loader,
        timing,
        writing,
        git,
        history,
        gitPlaces,
        lastSeen,
        globalShortcut,
        hostName,
        wakeUps,
        layout);
  }

  /** Returns preferences with the layout that was given in place of theirs, if one was. */
  Preferences arranged(Preferences preferences) {
    return layout.map(given -> preferences.with(preferences.ui().with(given))).orElse(preferences);
  }

  /** Returns a path of the preferences, where a leading {@code ~} stands for the home directory. */
  Path expanded(String written) {
    Path path =
        written.equals("~")
            ? home
            : written.startsWith("~/") ? home.resolve(written.substring(2)) : Path.of(written);
    return path.normalize();
  }

  /**
   * Returns the stylesheet or a calendar file of the preferences, whose folder is that of the
   * preferences file unless the path says another one; nothing for what cannot be a path.
   */
  Optional<Path> besidePreferences(String written) {
    try {
      return Optional.of(dataDirectory.resolve(expanded(written)).normalize());
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  /** Where the log of the application is, which never holds a text of a file. */
  public Path logDirectory() {
    return dataDirectory.resolve("logs");
  }

  /** Returns the environment of the application, which nothing wakes up. */
  public static Environment of(Path dataDirectory, Path home, Optional<Path> workspace) {
    return new Environment(
        dataDirectory,
        home,
        workspace,
        LocalDate::now,
        Executors.newFixedThreadPool(
            Math.max(2, Runtime.getRuntime().availableProcessors() / 2),
            work -> Thread.ofPlatform().daemon().name("orgami-load").unstarted(work)),
        Environment::timingOf,
        Writing.DEFAULT,
        new GitSync(
            ProcessStarter.SYSTEM,
            GitSync.Limits.DEFAULT,
            GitEnvironment.inherited().with(new Questions(dataDirectory.toAbsolutePath()))),
        (directory, of) -> new GitProcess(ProcessStarter.SYSTEM, directory, of),
        GitEnvironment::new,
        LastSeen.NOT_KEPT,
        SystemPresence.placeOf(System::getProperty).hasShortcut(),
        Environment::nameOfHost,
        WakeUps.NONE,
        Optional.empty());
  }

  /** Only how often is a preference: what is looked at, and how, never is (plan/SAFETY.md §1). */
  private static ChangeDetector.Timing timingOf(WorkspacePreferences preferences) {
    return new ChangeDetector.Timing(
        Duration.ofSeconds(preferences.pollSeconds()),
        ChangeDetector.Timing.DEFAULT.wakeUp(),
        Duration.ofMinutes(preferences.verifyMinutes()));
  }

  private static String nameOfHost() {
    try {
      return InetAddress.getLocalHost().getHostName();
    } catch (UnknownHostException e) {
      return "localhost";
    }
  }
}
