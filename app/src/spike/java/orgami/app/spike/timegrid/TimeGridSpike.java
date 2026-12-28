package orgami.app.spike.timegrid;

import java.net.URL;
import java.util.List;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import orgami.app.spike.timegrid.layout.SampleWeek;

/** Prototype of the week time grid (M0-T05): a window to try by hand, or a measurement. */
public final class TimeGridSpike {
  private TimeGridSpike() {}

  /** Exit status: 0 success, 1 failure, 2 wrong arguments. */
  public static void main(String[] args) {
    if (List.of(args).contains("--help")) {
      System.out.print(SpikeOptions.USAGE);
      return;
    }
    SpikeOptions options;
    try {
      options = SpikeOptions.parse(List.of(args));
    } catch (IllegalArgumentException e) {
      System.err.println(e.getMessage());
      System.err.print(SpikeOptions.USAGE);
      System.exit(2);
      return;
    }
    // Settings that JavaFX reads once, when it starts.
    if (options.headless()) {
      System.setProperty("glass.platform", "headless");
      System.setProperty("prism.order", "sw");
    }
    if (options.uncapped()) {
      System.setProperty("javafx.animation.fullspeed", "true");
      System.setProperty("prism.vsync", "false");
    }
    if (options.measure()) {
      Platform.startup(() -> Platform.setImplicitExit(false));
      try {
        new Measurement(options).run();
        System.exit(0);
      } catch (RuntimeException | Error e) {
        e.printStackTrace();
        System.exit(1);
      }
    } else {
      Platform.startup(() -> open(options));
    }
  }

  private static void open(SpikeOptions options) {
    Approach approach = options.approaches().getFirst();
    int count = options.entries().getFirst();
    WeekGrid grid =
        new WeekGrid(approach, SampleWeek.entries(count, WeekGrid.DAYS), options.look());
    grid.scrollTo(grid.state().geometry.yOf(8 * 60));
    Stage stage = new Stage();
    stage.setTitle(approach.label() + ", " + count + " entries");
    stage.setScene(scene(grid, options));
    stage.show();
  }

  /** A scene with the stylesheet of the application that matches the system appearance. */
  static Scene scene(Parent root, SpikeOptions options) {
    Scene scene = new Scene(root, options.width(), options.height());
    scene
        .getPreferences()
        .colorSchemeProperty()
        .subscribe(scheme -> scene.getStylesheets().setAll(stylesheet(scheme)));
    return scene;
  }

  static String stylesheet(ColorScheme scheme) {
    String name = scheme == ColorScheme.DARK ? "dark" : "light";
    URL url = TimeGridSpike.class.getResource("/orgami/app/shell/" + name + ".css");
    if (url == null) {
      throw new IllegalStateException("Missing stylesheet " + name);
    }
    return url.toExternalForm();
  }
}
