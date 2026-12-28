package presence;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/** The window common to all variants, its log and its life cycle. */
final class Shell {
  static final String TITLE = "orgami presence";

  private final Options options;
  private final Presence presence;
  private Stage main;
  private Stage capture;

  /** Closes the window as a click on its close button does. Replaced by the native variant. */
  Consumer<Stage> closer = Stage::close;

  /** Quits as the Quit menu does. Replaced by the native variant. */
  Runnable quitter = Platform::exit;

  private Shell(Options options, Presence presence) {
    this.options = options;
    this.presence = presence;
  }

  static void run(Options options, Presence presence) {
    // Nothing may outlive an unattended run, whatever goes wrong.
    daemon("limit", () -> {
      Thread.sleep(Duration.ofSeconds(options.limit()));
      log("limit reached, process halted");
      Runtime.getRuntime().halt(3);
    });
    log("pid " + ProcessHandle.current().pid() + ", java.home " + System.getProperty("java.home"));
    presence.prepare();
    Shell shell = new Shell(options, presence);
    Platform.startup(shell::start);
  }

  Options options() {
    return options;
  }

  private void start() {
    Thread.currentThread().setUncaughtExceptionHandler((thread, e) -> {
      e.printStackTrace();
      Runtime.getRuntime().halt(1);
    });
    main = new Stage();
    main.setTitle(TITLE);
    main.setScene(new Scene(new VBox(new Label("System presence prototype")), 420, 160));
    main.setOnHidden(event -> {
      log("main window closed");
      if (capture != null) {
        capture.close();
      }
      if (options.cleanUp()) {
        presence.uninstall();
        log("uninstalled");
      }
    });
    main.show();
    Platform.runLater(() -> {
      // Returns once the render thread has handled the frame of the window (see SmokeCheck).
      new Group().snapshot(null, new WritableImage(1, 1));
      Instant started = ProcessHandle.current().info().startInstant().orElseThrow();
      log("first-frame-ms=" + Duration.between(started, Instant.now()).toMillis());
      long before = System.nanoTime();
      presence.install(this);
      log("install-ms=" + (System.nanoTime() - before) / 1_000_000);
      after(options.closeAfter(), () -> closer.accept(main));
      after(options.quitAfter(), quitter);
    });
  }

  /** Opens the small capture window, in front of the other applications if the system agrees. */
  void openCapture(String origin) {
    log("quick capture asked by " + origin);
    if (capture == null) {
      capture = new Stage();
      capture.setTitle("Quick capture");
      capture.setScene(new Scene(new VBox(new TextField()), 320, 60));
    }
    capture.show();
    capture.toFront();
    capture.requestFocus();
  }

  void showMain(String origin) {
    log("main window asked by " + origin);
    main.toFront();
    main.requestFocus();
  }

  static void after(double seconds, Runnable action) {
    if (seconds > 0) {
      PauseTransition pause = new PauseTransition(javafx.util.Duration.seconds(seconds));
      pause.setOnFinished(event -> action.run());
      pause.play();
    }
  }

  interface Body {
    void run() throws InterruptedException;
  }

  static void daemon(String name, Body body) {
    Thread.ofPlatform().daemon().name(name).start(() -> {
      try {
        body.run();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    });
  }

  static void log(String text) {
    System.out.println("presence: " + text);
  }
}
