package orgami.app.shell;

import java.net.URL;
import javafx.application.ColorScheme;

/** The two built-in stylesheets. */
enum Theme {
  LIGHT("/orgami/app/shell/light.css"),
  DARK("/orgami/app/shell/dark.css");

  private final String path;

  Theme(String path) {
    this.path = path;
  }

  static Theme of(ColorScheme scheme) {
    return switch (scheme) {
      case LIGHT -> LIGHT;
      case DARK -> DARK;
    };
  }

  /** Resource path, absolute within the module. */
  String path() {
    return path;
  }

  /** URL to give to JavaFX. */
  String url() {
    URL url = Theme.class.getResource(path);
    if (url == null) {
      throw new IllegalStateException("Missing stylesheet " + path);
    }
    return url.toExternalForm();
  }
}
