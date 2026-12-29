package orgami.app.shell;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.List;
import javafx.application.Platform;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.platform.SystemLocale;
import orgami.app.platform.SystemMenu;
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
      Platform.startup(() -> start(options));
    } catch (RuntimeException | Error e) {
      fail(e);
    }
  }

  private static void start(LaunchOptions options) {
    try {
      if (options.smoke()) {
        Thread.currentThread().setUncaughtExceptionHandler((thread, e) -> fail(e));
      }
      // The preferences file is read with the workspace, after the first frame (M5-T02).
      Preferences preferences = Preferences.DEFAULTS;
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
