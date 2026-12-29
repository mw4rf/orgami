package orgami.app.theme;

import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.scene.Scene;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Density;

/**
 * The appearance of a scene. There is one stylesheet, {@code orgami.css}: it holds the tokens of
 * both appearances and chooses with {@code @media (prefers-color-scheme: dark)}, which JavaFX
 * answers with the preference of the scene. So a change of the system, or of the preference,
 * restyles a scene without any code here.
 */
public final class Theme {
  /** Size of the text in pixels when the scale is 1. Every other size is relative to it. */
  static final double FONT_SIZE = 13;

  private static final String PATH = "/orgami/app/theme/orgami.css";

  private Theme() {}

  /** Gives a scene the appearance that the preferences ask for. May be called again. */
  public static void apply(Scene scene, InterfacePreferences preferences) {
    Stream<String> own =
        preferences.userStylesheet().map(path -> Path.of(path).toUri().toString()).stream();
    scene.getStylesheets().setAll(Stream.concat(Stream.of(url()), own).toList());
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

  private static String url() {
    URL url = Theme.class.getResource(PATH);
    if (url == null) {
      throw new IllegalStateException("Missing stylesheet " + PATH);
    }
    return url.toExternalForm();
  }
}
