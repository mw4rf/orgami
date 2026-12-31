package orgami.app.theme;

import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.scene.Scene;
import orgami.app.platform.OperatingSystem;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Density;

/**
 * The appearance of a scene. The first stylesheet, {@code orgami.css}, holds the tokens of both
 * appearances and chooses with {@code @media (prefers-color-scheme: dark)}, which JavaFX answers
 * with the preference of the scene. So a change of the system, or of the preference, restyles a
 * scene without any code here.
 */
public final class Theme {
  /** Size of the text in pixels when the scale is 1. Every other size is relative to it. */
  static final double FONT_SIZE = 13;

  /** The first one has the tokens; the others use them. */
  static final List<String> PATHS =
      List.of(
          "/orgami/app/theme/orgami.css",
          "/orgami/app/theme/calendar.css",
          "/orgami/app/theme/months.css",
          "/orgami/app/theme/capture.css",
          "/orgami/app/theme/clock.css",
          "/orgami/app/theme/dates.css",
          "/orgami/app/theme/links.css",
          "/orgami/app/theme/reminders.css",
          "/orgami/app/theme/sync.css",
          "/orgami/app/theme/timeline.css",
          "/orgami/app/theme/safety.css",
          "/orgami/app/theme/properties.css",
          "/orgami/app/theme/events.css",
          "/orgami/app/theme/page.css",
          "/orgami/app/theme/weekline.css");

  /** Read after them on macOS only. */
  static final String MACOS_PATH = "/orgami/app/theme/macos.css";

  private Theme() {}

  /** Returns the stylesheets of the application on a system, in the order of their reading. */
  static List<String> paths(OperatingSystem system) {
    return system == OperatingSystem.MACOS
        ? Stream.concat(PATHS.stream(), Stream.of(MACOS_PATH)).toList()
        : PATHS;
  }

  /** Gives a scene the appearance that the preferences ask for. May be called again. */
  public static void apply(Scene scene, InterfacePreferences preferences) {
    Stream<String> own =
        preferences.userStylesheet().map(path -> Path.of(path).toUri().toString()).stream();
    Stream<String> all = paths(OperatingSystem.current()).stream().map(Theme::url);
    scene.getStylesheets().setAll(Stream.concat(all, own).toList());
    scene
        .getPreferences()
        .setColorScheme(
            switch (preferences.theme()) {
              case SYSTEM -> null;
              case LIGHT -> ColorScheme.LIGHT;
              case DARK -> ColorScheme.DARK;
            });
    scene
        .getRoot()
        .setStyle(
            String.format(
                Locale.ROOT, "-fx-font-size: %.2fpx", FONT_SIZE * preferences.fontScale()));
    List<String> classes = scene.getRoot().getStyleClass();
    classes.remove("compact");
    if (preferences.density() == Density.COMPACT) {
      classes.add("compact");
    }
  }

  private static String url(String path) {
    URL url = Theme.class.getResource(path);
    if (url == null) {
      throw new IllegalStateException("Missing stylesheet " + path);
    }
    return url.toExternalForm();
  }
}
