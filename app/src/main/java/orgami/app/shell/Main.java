package orgami.app.shell;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.platform.DataDirectory;
import orgami.app.platform.FolderChooser;
import orgami.app.platform.SystemLocale;
import orgami.app.platform.SystemMenu;
import orgami.app.session.Environment;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.preferences.Preferences;

/**
 * Application entry point.
 *
 * <p>Starts the toolkit with {@link Platform#startup} rather than {@code Application.launch}, which
 * instantiates the application class by reflection (DEC-002). The toolkit still exits when the last
 * window closes.
 */
public final class Main {
  private static final Logger LOG = System.getLogger(Main.class.getName());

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
    if (options.smoke()) {
      SmokeCheck.startWatchdog();
    }
    try {
      // The preferences are read while JavaFX starts.
      CompletableFuture<Void> toolkit = new CompletableFuture<>();
      Optional<Session> session = session(options);
      session.ifPresent(opened -> opened.start(toolkit));
      Platform.startup(() -> {
        start(options, session);
        toolkit.complete(null);
      });
    } catch (RuntimeException | Error e) {
      fail(e);
    }
  }

  /**
   * Makes the session of the application. {@code -Dorgami.data} replaces its directory, {@code
   * -Dorgami.workspace} the folders of the preferences. The check of the first frame reads nothing
   * of the user: it has a session only on a directory that it is given.
   */
  private static Optional<Session> session(LaunchOptions options) {
    Optional<Path> data = path("orgami.data");
    if (options.smoke() && data.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        new Session(
            Environment.of(
                data.orElseGet(DataDirectory::current),
                DataDirectory.home(),
                path("orgami.workspace"))));
  }

  private static Optional<Path> path(String property) {
    return Optional.ofNullable(System.getProperty(property))
        .filter(text -> !text.isBlank())
        .map(text -> Path.of(text).toAbsolutePath().normalize());
  }

  private static void start(LaunchOptions options, Optional<Session> session) {
    try {
      if (options.smoke()) {
        Thread.currentThread().setUncaughtExceptionHandler((thread, e) -> fail(e));
      }
      if (session.isEmpty()) {
        show(options, Preferences.DEFAULTS, session);
        return;
      }
      // The language and the shortcuts of the window are those of the preferences.
      ReadOnlyObjectProperty<SessionState> state = session.get().stateProperty();
      state.addListener(
          new ChangeListener<>() {
            @Override
            public void changed(
                ObservableValue<? extends SessionState> value,
                SessionState before,
                SessionState after) {
              state.removeListener(this);
              show(options, after.preferences(), session);
            }
          });
    } catch (RuntimeException | Error e) {
      fail(e);
    }
  }

  private static void show(
      LaunchOptions options, Preferences preferences, Optional<Session> session) {
    try {
      Messages messages =
          Messages.load(Messages.Language.of(preferences.ui().language(), SystemLocale.current()));
      MainWindow window =
          new MainWindow(
              options.stageStyle(),
              SystemMenu.current(),
              preferences.ui(),
              messages,
              new Commands(messages, preferences.shortcuts()),
              WindowState.DEFAULT);
      session.ifPresent(opened ->
          new Workbench(
              window,
              opened,
              Background.standard(),
              messages,
              FolderChooser.SYSTEM,
              // What concerns one entry comes with the inspector.
              intent -> {}));
      if (options.smoke()) {
        SmokeCheck.reportFirstFrame(window.stage());
      }
      window.stage().show();
    } catch (RuntimeException | Error e) {
      fail(e);
    }
  }

  /** The toolkit keeps the JVM alive, so a failed start has to end it explicitly. */
  private static void fail(Throwable cause) {
    LOG.log(Level.ERROR, "Application start failed", cause);
    System.exit(1);
  }
}
