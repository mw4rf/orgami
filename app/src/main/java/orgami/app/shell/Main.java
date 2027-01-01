package orgami.app.shell;

import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.stage.Screen;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.links.AttachedFile;
import orgami.app.model.KeptPlaces;
import orgami.app.platform.AddressCalendar;
import orgami.app.platform.DataDirectory;
import orgami.app.platform.FileOpener;
import orgami.app.platform.FileRevealer;
import orgami.app.platform.FileSaver;
import orgami.app.platform.FolderChooser;
import orgami.app.platform.LinkOpener;
import orgami.app.platform.NativeTrials;
import orgami.app.platform.SystemCalendar;
import orgami.app.platform.SystemLocale;
import orgami.app.platform.SystemMenu;
import orgami.app.platform.SystemNotifications;
import orgami.app.platform.SystemPresence;
import orgami.app.platform.SystemReminders;
import orgami.app.platform.SystemVersions;
import orgami.app.platform.SystemWakeUps;
import orgami.app.session.Environment;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.preferences.Preferences;
import orgami.store.Log;
import orgami.store.LogFile;
import orgami.store.LogValue;

/**
 * Application entry point.
 *
 * <p>Starts the toolkit with {@link Platform#startup} rather than {@code Application.launch}, which
 * instantiates the application class by reflection (DEC-002). The toolkit still exits when the last
 * window closes.
 */
public final class Main {
  private static final Log LOG = Log.of(Main.class);

  /** The longest time of {@code git.quit_seconds}, and what may come before and after the send. */
  private static final Duration LONGEST_END = Duration.ofSeconds(75);

  private Main() {}

  /** Runs the application. Exit status: 0 success, 1 failure, 2 wrong arguments. */
  public static void main(String[] args) {
    LaunchOptions options;
    try {
      options = LaunchOptions.parse(List.of(args));
    } catch (IllegalArgumentException e) {
      System.err.println(e.getMessage());
      System.err.println(LaunchOptions.USAGE);
      System.exit(2);
      return;
    }
    // Neither run has a place outside its area.
    Optional<AotTraining.Area> area;
    try {
      area = options.training().or(options::area).map(AotTraining.Area::of);
    } catch (IllegalArgumentException e) {
      System.err.println(e.getMessage());
      System.exit(2);
      return;
    }
    boolean checkSession = options.smoke() && area.isEmpty() && path("orgami.data").isPresent();
    if (checkSession && !SmokeCheck.isHeadless(System.getProperty("glass.platform"))) {
      // This check opens files and would take the screen of whoever runs the build.
      System.err.println("smoke: with orgami.data, -Dglass.platform=headless is required");
      System.exit(1);
      return;
    }
    if (options.smoke() || area.isPresent()) {
      SmokeCheck.startWatchdog(checkSession || area.isPresent());
    }
    // For the threads of the session, which start before JavaFX does.
    UncaughtExceptions.install(System.err);
    try {
      // The preferences are read while JavaFX starts.
      CompletableFuture<Void> toolkit = new CompletableFuture<>();
      Optional<Opening> opening =
          area.isPresent()
              ? Optional.of(
                  open(area.get().environment().arrangedAs(options.layout()), Optional.empty()))
              : opening(options);
      opening.ifPresent(opened -> opened.session().start(toolkit));
      Platform.startup(() -> {
        start(options, opening);
        toolkit.complete(null);
      });
    } catch (RuntimeException | Error e) {
      fail(e);
    }
  }

  /**
   * What a window with a session starts from.
   *
   * @param nativeParts nothing for the checks and the training, which put nothing on the screen and
   *     ask the system for nothing
   */
  private record Opening(
      Session session,
      StateFile stateFile,
      WindowState window,
      PlacesFile placesFile,
      KeptPlaces places,
      Optional<NativeParts> nativeParts) {}

  /**
   * What calls the system by native code.
   *
   * @param shown completes when the window is there
   */
  private record NativeParts(NativeTrials trials, CompletableFuture<Void> shown) {}

  /**
   * Makes the session of the application. {@code -Dorgami.data} replaces its directory, {@code
   * -Dorgami.workspace} the folders of the preferences. The check of the first frame reads nothing
   * of the user: it has a session only on a directory that it is given.
   */
  private static Optional<Opening> opening(LaunchOptions options) {
    Optional<Path> data = path("orgami.data");
    if (options.smoke() && data.isEmpty()) {
      return Optional.empty();
    }
    Environment environment =
        Environment.of(
                data.orElseGet(DataDirectory::current),
                DataDirectory.home(),
                path("orgami.workspace"))
            .arrangedAs(options.layout());
    if (options.smoke()) {
      return Optional.of(open(environment, Optional.empty()));
    }
    NativeParts parts =
        new NativeParts(trials(environment.dataDirectory()), new CompletableFuture<>());
    return Optional.of(
        open(
            environment.with(SystemWakeUps.current(parts.trials(), parts.shown())),
            Optional.of(parts)));
  }

  private static Opening open(Environment environment, Optional<NativeParts> nativeParts) {
    LogFile log = new LogFile(environment.logDirectory());
    Log.sendTo(Optional.of(log));
    StateFile stateFile = new StateFile(environment.dataDirectory());
    // However the application ends: its last window, its menu, or the end of the user's session.
    Runtime.getRuntime()
        .addShutdownHook(Thread.ofPlatform().name("orgami-state-end").unstarted(stateFile::close));
    PlacesFile placesFile = new PlacesFile(environment.dataDirectory());
    Runtime.getRuntime()
        .addShutdownHook(
            Thread.ofPlatform().name("orgami-places-end").unstarted(placesFile::close));
    // The checks and the training open preferences with git, and nobody is there to want a version.
    Environment wanted = nativeParts.isPresent() ? environment : environment.withoutGit();
    Session session = new Session(wanted.keeping(stateFile.lastSeen()));
    Runtime.getRuntime()
        .addShutdownHook(
            Thread.ofPlatform()
                .name("orgami-session-end")
                .unstarted(() -> {
                  finish(session, stateFile);
                  // The last one to have something to say.
                  log.close();
                }));
    return new Opening(
        session, stateFile, stateFile.read(), placesFile, placesFile.read(), nativeParts);
  }

  /** Returns the trials of native code, which end with the process if it ends in order. */
  private static NativeTrials trials(Path directory) {
    NativeTrials trials = new NativeTrials(directory, SystemVersions.current().application());
    Runtime.getRuntime()
        .addShutdownHook(Thread.ofPlatform().name("orgami-trials-end").unstarted(trials::close));
    return trials;
  }

  /** Waits for the changes that the user has asked for just before the end. */
  private static void finish(Session session, StateFile stateFile) {
    session.close();
    try {
      session.closed().toCompletableFuture().get(LONGEST_END.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException | ExecutionException | TimeoutException e) {
      // The next start finds in the journal what was cut short.
      LOG.warning("The session did not end: {0}", LogValue.type(e));
    }
    // The next window marks these notes: this one is gone.
    session
        .untoldArrivals()
        .forEach(arrival -> stateFile.saveReceived(arrival.before(), arrival.after()));
  }

  private static Optional<Path> path(String property) {
    return Optional.ofNullable(System.getProperty(property))
        .filter(text -> !text.isBlank())
        .map(text -> Path.of(text).toAbsolutePath().normalize());
  }

  private static void start(LaunchOptions options, Optional<Opening> opening) {
    try {
      if (options.smoke() || options.training().isPresent()) {
        Thread.currentThread().setUncaughtExceptionHandler((_, e) -> fail(e));
        Thread.setDefaultUncaughtExceptionHandler((_, e) -> fail(e));
      } else {
        UncaughtExceptions.install(System.err);
      }
      if (opening.isEmpty()) {
        Preferences none = Preferences.DEFAULTS;
        show(
            options,
            options.layout().map(layout -> none.with(none.ui().with(layout))).orElse(none),
            opening);
        return;
      }
      // The language and the shortcuts of the window are those of the preferences.
      ReadOnlyObjectProperty<SessionState> state = opening.get().session().stateProperty();
      state.addListener(
          new ChangeListener<>() {
            @Override
            public void changed(
                ObservableValue<? extends SessionState> value,
                SessionState before,
                SessionState after) {
              state.removeListener(this);
              show(options, after.preferences(), opening);
            }
          });
    } catch (RuntimeException | Error e) {
      fail(e);
    }
  }

  private static void show(
      LaunchOptions options, Preferences preferences, Optional<Opening> opening) {
    try {
      Messages messages =
          Messages.load(Messages.Language.of(preferences.ui().language(), SystemLocale.current()));
      MainWindow window =
          new MainWindow(
              options.stageStyle(),
              SystemMenu.current(),
              opening
                  .map(opened -> opened.session().appearance(preferences))
                  .orElse(preferences.ui()),
              messages,
              new Commands(messages, preferences.shortcuts()),
              opening
                  .map(Opening::window)
                  .orElse(WindowState.DEFAULT)
                  .on(Screen.getScreens().stream().map(Screen::getVisualBounds).toList()));
      opening.ifPresent(opened -> {
        window.placesProperty().set(opened.places());
        window.placesProperty().addListener((_, _, places) -> opened.placesFile().save(places));
      });
      Background background = Background.standard();
      Optional<NativeParts> nativeParts = opening.flatMap(Opening::nativeParts);
      Optional<NativeTrials> trials = nativeParts.map(NativeParts::trials);
      Optional<Workbench> workbench =
          opening.map(opened ->
              new Workbench(
                  window,
                  opened.session(),
                  background,
                  messages,
                  FolderChooser.SYSTEM,
                  trials.isPresent() ? SystemCalendar.current() : SystemCalendar.NONE,
                  trials.isPresent() ? SystemReminders.current() : SystemReminders.NONE,
                  // The checks and the training reach no network.
                  trials.isPresent()
                      ? AddressCalendar.of(opened.session().dataDirectory(), ZoneId::systemDefault)
                      : AddressCalendar.withoutNetwork(
                          opened.session().dataDirectory(), ZoneId::systemDefault),
                  trials));
      workbench.ifPresent(made -> {
        made.setFileSaver(FileSaver.SYSTEM);
        made.setFileOpener(FileOpener.SYSTEM);
        made.setKeeper(new WindowKeeper(opening.get().stateFile(), opening.get().placesFile()));
        made.setLinkOpener(
            LinkOpener.SYSTEM.apply(
                () -> AttachedFile.of(opening.get().session().stateProperty().get())));
        made.setFileRevealer(FileRevealer.SYSTEM);
        trials.ifPresent(all ->
            SystemPresence.current()
                .ifPresent(presence -> {
                  made.setPresence(presence, all);
                  SystemNotifications.of(presence)
                      .ifPresent(system -> made.setNotifications(system, all));
                }));
      });
      opening.ifPresent(opened -> window.onStateChange(opened.stateFile()::save));
      if (options.smoke()) {
        if (options.area().isPresent()) {
          SmokeCheck.reportLoading(
              window.stage(),
              opening.orElseThrow().session(),
              workbench.orElseThrow(),
              AotTraining.Area.of(options.area().get()).workspace(),
              System.out,
              SmokeCheck::exitAtEndOfInput,
              problem -> {
                System.err.println("smoke: " + problem);
                System.exit(1);
              });
        } else if (workbench.isPresent()) {
          SmokeCheck.reportFirstPage(
              window.stage(),
              opening.get().session(),
              workbench.get(),
              path("orgami.workspace").isPresent());
        } else {
          SmokeCheck.reportFirstFrame(window.stage());
        }
      }
      if (options.training().isPresent()) {
        new AotTraining(
                AotTraining.Area.of(options.training().get()).workspace(),
                window,
                opening.orElseThrow().session(),
                workbench.orElseThrow(),
                background,
                messages)
            .start(
                report -> {
                  System.out.println("training: " + report);
                  System.exit(0);
                },
                problem -> {
                  System.err.println("training: " + problem);
                  System.exit(1);
                });
      }
      window.stage().show();
      // Not before, as it would delay the window.
      nativeParts.ifPresent(parts -> Platform.runLater(() -> parts.shown().complete(null)));
    } catch (RuntimeException | Error e) {
      fail(e);
    }
  }

  /** The toolkit keeps the JVM alive, so a failed start has to end it explicitly. */
  private static void fail(Throwable cause) {
    LOG.error("Application start failed: {0}", LogValue.trace(cause));
    System.exit(1);
  }
}
