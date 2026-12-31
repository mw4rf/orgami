package orgami.app.testing;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Supplier;
import javafx.application.ColorScheme;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import orgami.app.theme.Theme;

/**
 * Renders the interface to PNG files, in light and in dark appearance, without showing it. The
 * files are for a person or an agent to look at; no test compares them with a reference.
 *
 * <p>In a test class that uses {@link HeadlessFx}, for a window of the application:
 *
 * <pre>{@code
 * HeadlessFx.show(stage, 960, 700);
 * Snapshots.save("main-window", HeadlessFx.call(stage::getScene));
 * }</pre>
 *
 * <p>For a component on its own, which gets the stylesheet of the application:
 *
 * <pre>{@code
 * Scene scene = Snapshots.show(HeadlessFx.call(() -> new MonthView(model)), 800, 600);
 * Snapshots.save("month-view", scene);
 * }</pre>
 *
 * <p>Then {@code ./og test :app} writes {@code app/build/snapshots/month-view-light.png} and {@code
 * month-view-dark.png}, replacing the previous ones. Bring the interface to the state to look at
 * (select, scroll, type) before the call.
 *
 * <p>Limits:
 *
 * <ul>
 *   <li>One pixel per unit, and at most 1000 by 1000, the size of the headless screen.
 *   <li>Only the scene: no title bar, and no menu, tooltip or dialog, which are windows of their
 *       own. The scene of such a window can be saved in the same way.
 *   <li>Not the frame of the macOS application: the headless platform draws the menu bar inside the
 *       window and has no extended window, hence no header bar.
 *   <li>Rendered in software; not compared with what the application shows on a screen.
 *   <li>The file of a snapshot that no test writes any more stays until {@code ./gradlew clean}.
 * </ul>
 */
public final class Snapshots {
  // Gradle runs the tests in the directory of their module.
  private static final Path DIRECTORY = Path.of("build", "snapshots").toAbsolutePath();

  private Snapshots() {}

  /** The two files written for one interface. */
  public record Images(Path light, Path dark) {}

  /**
   * Shows a component on the headless screen, in a scene that takes the stylesheet of the
   * application and follows the colour scheme as its main window does.
   */
  public static Scene show(Parent component, double width, double height) {
    Stage stage =
        HeadlessFx.call(() -> {
          Scene scene = new Scene(component, width, height);
          Theme.apply(scene, TestWorkspace.PANES);
          Stage window = new Stage();
          window.setScene(scene);
          return window;
        });
    HeadlessFx.show(stage, width, height);
    return HeadlessFx.call(stage::getScene);
  }

  /**
   * Saves a scene in both appearances, then lets it follow the platform again.
   *
   * @param name start of the file names: lower-case letters, digits and hyphens
   * @param scene a scene whose window is showing and which follows its colour scheme preference
   */
  public static Images save(String name, Scene scene) {
    return save(name, scene, () -> new Rectangle2D(0, 0, scene.getWidth(), scene.getHeight()));
  }

  /** Saves the part of a scene that a node covers, with what lies behind and above it. */
  public static Images save(String name, Node node) {
    return save(name, HeadlessFx.call(node::getScene), () -> visibleArea(node));
  }

  /**
   * Saves a menu over a window in both appearances. A menu that is open takes new colours too late
   * for its image: it is opened once in each.
   *
   * @param window the scene that the menu belongs to
   * @param open closes the menu if it is open, opens it, and returns its scene
   */
  public static Images saveMenu(String name, Scene window, Supplier<Scene> open) {
    try {
      Path[] files = new Path[2];
      for (ColorScheme scheme : new ColorScheme[] {ColorScheme.LIGHT, ColorScheme.DARK}) {
        HeadlessFx.run(() -> window.getPreferences().setColorScheme(scheme));
        HeadlessFx.awaitLayout(window);
        Scene menu = open.get();
        HeadlessFx.run(() -> menu.getPreferences().setColorScheme(scheme));
        for (int i = 0; i < 2; i++) {
          HeadlessFx.run(() -> menu.getRoot().applyCss());
          HeadlessFx.awaitLayout(menu);
        }
        files[scheme == ColorScheme.LIGHT ? 0 : 1] =
            render(
                name, menu, () -> new Rectangle2D(0, 0, menu.getWidth(), menu.getHeight()), scheme);
      }
      return new Images(files[0], files[1]);
    } finally {
      HeadlessFx.run(() -> window.getPreferences().setColorScheme(null));
    }
  }

  private static Images save(String name, Scene scene, Supplier<Rectangle2D> area) {
    if (!name.matches("[a-z0-9]+(-[a-z0-9]+)*")) {
      throw new IllegalArgumentException("Not a snapshot name: " + name);
    }
    if (scene == null
        || !HeadlessFx.call(() -> scene.getWindow() != null && scene.getWindow().isShowing())) {
      throw new IllegalArgumentException("Not in a showing window: " + name);
    }
    try {
      Path light = render(name, scene, area, ColorScheme.LIGHT);
      Path dark = render(name, scene, area, ColorScheme.DARK);
      return new Images(light, dark);
    } finally {
      HeadlessFx.run(() -> scene.getPreferences().setColorScheme(null));
    }
  }

  private static Path render(
      String name, Scene scene, Supplier<Rectangle2D> area, ColorScheme scheme) {
    HeadlessFx.run(() -> scene.getPreferences().setColorScheme(scheme));
    HeadlessFx.awaitLayout(scene);
    byte[] png =
        HeadlessFx.call(() -> {
          WritableImage image = scene.snapshot(null);
          Rectangle2D part = area.get();
          int width = (int) part.getWidth();
          int height = (int) part.getHeight();
          int[] argb = new int[width * height];
          image
              .getPixelReader()
              .getPixels(
                  (int) part.getMinX(),
                  (int) part.getMinY(),
                  width,
                  height,
                  PixelFormat.getIntArgbInstance(),
                  argb,
                  0,
                  width);
          return PngEncoder.encode(width, height, argb);
        });
    Path file = DIRECTORY.resolve(name + "-" + suffix(scheme) + ".png");
    try {
      Files.createDirectories(DIRECTORY);
      return Files.write(file, png);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The whole pixels of the scene that a node touches. */
  private static Rectangle2D visibleArea(Node node) {
    Bounds bounds = node.localToScene(node.getLayoutBounds());
    double left = Math.max(0, Math.floor(bounds.getMinX()));
    double top = Math.max(0, Math.floor(bounds.getMinY()));
    double right = Math.min(node.getScene().getWidth(), Math.ceil(bounds.getMaxX()));
    double bottom = Math.min(node.getScene().getHeight(), Math.ceil(bounds.getMaxY()));
    if (right <= left || bottom <= top) {
      throw new IllegalArgumentException("Empty or outside the scene: " + node);
    }
    return new Rectangle2D(left, top, right - left, bottom - top);
  }

  private static String suffix(ColorScheme scheme) {
    return scheme.name().toLowerCase(Locale.ROOT);
  }
}
