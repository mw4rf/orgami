package orgami.app.shell;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.NoWorkspace;

/** Unattended check: reports the first rendered frame of the window, then ends the process. */
final class SmokeCheck {
  private static final Duration TIMEOUT = Duration.ofSeconds(30);

  /** It reads files too, on a machine that may be building something else. */
  private static final Duration SESSION_TIMEOUT = Duration.ofMinutes(3);

  private static final javafx.util.Duration LOOK = javafx.util.Duration.millis(50);

  private SmokeCheck() {}

  /** Ends the process with status 1 if no frame was reported in time. */
  static void startWatchdog(boolean withSession) {
    Duration timeout = withSession ? SESSION_TIMEOUT : TIMEOUT;
    Thread.ofPlatform()
        .daemon()
        .name("smoke-watchdog")
        .start(() -> {
          try {
            Thread.sleep(timeout);
          } catch (InterruptedException e) {
            return;
          }
          System.err.println("smoke: nothing to report after " + timeout.toSeconds() + " s");
          System.exit(1);
        });
  }

  /**
   * Whether this value of {@code glass.platform} keeps every window off the screen. JavaFX knows
   * the name in this case only, and for any other text takes the platform of the machine.
   */
  static boolean isHeadless(String glassPlatform) {
    return "headless".equals(glassPlatform);
  }

  /**
   * Reports the first page that says something about the workspace: the first list, or the one that
   * asks for a folder. Anything else ends the process with status 1. On the JavaFX Application
   * Thread, before the stage is shown.
   *
   * @param workspace whether a folder must be open
   */
  static void reportFirstPage(
      Stage stage, Session session, Workbench workbench, boolean workspace) {
    PauseTransition look = new PauseTransition(LOOK);
    look.setOnFinished(_ -> {
      SessionState state = session.stateProperty().get();
      boolean wrong =
          hasProblem(state, workbench)
              || (workspace
                  ? state.phase() instanceof NoWorkspace
                  : !(state.phase() instanceof NoWorkspace));
      if (wrong) {
        System.err.println("smoke: wrong first page, " + state);
        System.exit(1);
      } else if (!workspace || workbench.isComplete()) {
        onNextFrame(stage, () -> report(state, workbench));
      } else {
        look.playFromStart();
      }
    });
    look.play();
  }

  private static boolean hasProblem(SessionState state, Workbench workbench) {
    return workbench.hasFailed()
        || state.hasInvalidPreferences()
        || !state.problems().isEmpty()
        || !state.content().problems().isEmpty();
  }

  /**
   * Prints a line when the first frame has been rendered, and another when the workspace has been
   * read and its first list rendered: what ./og package measure reads. The second time is exact to
   * a frame or two. On the JavaFX Application Thread, before the stage is shown.
   *
   * @param workspace the only folder that may be open
   * @param onLoaded runs after the second line
   * @param onProblem receives what went wrong, without any text of the files
   */
  static void reportLoading(
      Stage stage,
      Session session,
      Workbench workbench,
      Path workspace,
      PrintStream out,
      Runnable onLoaded,
      Consumer<String> onProblem) {
    // It ends with the pulse that follows, so this looks once in each frame.
    PauseTransition look = new PauseTransition(javafx.util.Duration.millis(1));
    look.setOnFinished(_ -> {
      SessionState state = session.stateProperty().get();
      if (hasProblem(state, workbench) || state.phase() instanceof NoWorkspace) {
        onProblem.accept("the workspace was not loaded, " + state);
      } else if (!workbench.isComplete()) {
        look.playFromStart();
      } else if (!state.content().roots().equals(List.of(workspace))) {
        onProblem.accept("another folder is open than that of the area");
      } else {
        onNextFrame(
            stage,
            () -> {
              long millis = millisSinceStart();
              out.printf(
                  Locale.ROOT,
                  "smoke: loaded files=%d entries=%d rows=%d loaded-ms=%d%n",
                  state.content().files().size(),
                  state.content().entryCount(),
                  workbench.list().list().listProperty().get().rows(),
                  millis);
              onLoaded.run();
            });
      }
    });
    onNextFrame(
        stage,
        () -> {
          printFirstFrame(stage, out);
          look.play();
        });
  }

  /**
   * Leaves the application as it is until its standard input ends, then ends the process with
   * status 0. Whoever measures it holds the input open; if they are killed, no window stays.
   */
  static void exitAtEndOfInput() {
    Thread.ofPlatform()
        .daemon()
        .name("smoke-input")
        .start(() -> {
          try (InputStream input = System.in) {
            input.transferTo(OutputStream.nullOutputStream());
          } catch (IOException e) {
            // There is nothing to wait for then.
          }
          System.exit(0);
        });
  }

  private static void report(SessionState state, Workbench workbench) {
    System.out.printf(
        Locale.ROOT,
        "smoke: phase=%s files=%d entries=%d rows=%d problems=%d%n",
        state.phase().getClass().getSimpleName(),
        state.content().files().size(),
        state.content().entryCount(),
        workbench.list().list().listProperty().get().rows(),
        state.preferenceProblems().size() + state.content().diagnostics().size());
    System.exit(0);
  }

  /** Call before showing the stage, on the JavaFX Application Thread. */
  static void reportFirstFrame(Stage stage) {
    onNextFrame(
        stage,
        () -> {
          printFirstFrame(stage, System.out);
          System.exit(0);
        });
  }

  /** Runs something once the next frame of a window that is shown has been rendered. */
  static void onNextFrame(Stage stage, Runnable report) {
    Scene scene = stage.getScene();
    scene.addPostLayoutPulseListener(
        new Runnable() {
          @Override
          public void run() {
            scene.removePostLayoutPulseListener(this);
            // The pulse hands the frame to the render thread after this listener returns.
            Platform.runLater(() -> {
              awaitRendering();
              report.run();
            });
          }
        });
    Platform.requestNextPulse();
  }

  private static void awaitRendering() {
    // JavaFX has no "frame rendered" event. Snapshots go through the same single render thread, in
    // order, so when this one returns the frame of the window has been rendered.
    new Group().snapshot(null, new WritableImage(1, 1));
  }

  private static long millisSinceStart() {
    Instant now = Instant.now();
    Instant start = ProcessHandle.current().info().startInstant().orElseThrow();
    return Duration.between(start, now).toMillis();
  }

  private static void printFirstFrame(Stage stage, PrintStream out) {
    long millis = millisSinceStart();
    String javafxVersion =
        Objects.requireNonNull(System.getProperty("javafx.runtime.version"), "JavaFX version");
    out.printf(
        Locale.ROOT,
        "smoke: javafx=%s java=%s scheme=%s stage=%s first-frame-ms=%d%n",
        javafxVersion,
        Runtime.version(),
        Platform.getPreferences().getColorScheme(),
        stage.getStyle(),
        millis);
  }
}
