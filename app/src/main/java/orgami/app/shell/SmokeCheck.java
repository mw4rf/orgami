package orgami.app.shell;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;

/** Unattended check: reports the first rendered frame of the window, then ends the process. */
final class SmokeCheck {
  private static final Duration TIMEOUT = Duration.ofSeconds(30);

  private SmokeCheck() {}

  /** Ends the process with status 1 if no frame was reported in time. */
  static void startWatchdog() {
    Thread.ofPlatform()
        .daemon()
        .name("smoke-watchdog")
        .start(() -> {
          try {
            Thread.sleep(TIMEOUT);
          } catch (InterruptedException e) {
            return;
          }
          System.err.println("smoke: no frame after " + TIMEOUT.toSeconds() + " s");
          System.exit(1);
        });
  }

  /** Call before showing the stage, on the JavaFX Application Thread. */
  static void reportFirstFrame(Stage stage) {
    Scene scene = stage.getScene();
    scene.addPostLayoutPulseListener(
        new Runnable() {
          @Override
          public void run() {
            scene.removePostLayoutPulseListener(this);
            // The pulse hands the frame to the render thread after this listener returns.
            Platform.runLater(() -> report(stage));
          }
        });
  }

  private static void report(Stage stage) {
    // JavaFX has no "frame rendered" event. Snapshots go through the same single render thread, in
    // order, so when this one returns the frame of the window has been rendered.
    new Group().snapshot(null, new WritableImage(1, 1));
    Instant firstFrame = Instant.now();
    Instant jvmStart = ProcessHandle.current().info().startInstant().orElseThrow();

    String javafxVersion =
        Objects.requireNonNull(System.getProperty("javafx.runtime.version"), "JavaFX version");
    System.out.printf(
        Locale.ROOT,
        "smoke: javafx=%s java=%s scheme=%s stage=%s first-frame-ms=%d%n",
        javafxVersion,
        Runtime.version(),
        Platform.getPreferences().getColorScheme(),
        stage.getStyle(),
        Duration.between(jvmStart, firstFrame).toMillis());
    System.exit(0);
  }
}
