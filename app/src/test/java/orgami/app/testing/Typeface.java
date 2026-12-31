package orgami.app.testing;

import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.Optional;
import javafx.scene.Scene;
import orgami.engine.preferences.InterfacePreferences;

/**
 * The font of the window in a test of its layout. The font of macOS is narrower than those of the
 * other systems: what has its place with it may have none there.
 *
 * <p>The other font comes by the style sheet of the user, as anybody can have it: in the
 * preferences of a workspace, or in those that a window is made with.
 */
public enum Typeface {
  /** That of the system where the test runs. */
  SYSTEM,

  /**
   * Verdana, whose texts are as wide as those of DejaVu Sans, which Linux has. macOS and Windows
   * have it; Linux takes its own font, which is no narrower.
   */
  WIDE;

  private static final String STYLESHEET = "/orgami/app/testing/wide-font.css";

  /** Returns the text of a file of preferences, which has a section {@code [ui]}, with the font. */
  public String in(String preferences) {
    Optional<Path> font = stylesheet();
    if (font.isEmpty()) {
      return preferences;
    }
    if (!preferences.contains("[ui]\n")) {
      throw new IllegalArgumentException("There is no section of the interface");
    }
    return preferences
        .replaceAll("(?m)^user_stylesheet = .*\n", "")
        .replace("[ui]\n", "[ui]\nuser_stylesheet = " + TestWorkspace.quoted(font.get()) + "\n");
  }

  /** Returns preferences that are the same but for the font. */
  public InterfacePreferences in(InterfacePreferences before) {
    return new InterfacePreferences(
        before.theme(),
        stylesheet().map(Path::toString),
        before.language(),
        before.density(),
        before.palette(),
        before.layout(),
        before.fontScale(),
        before.menuBarItem(),
        before.notifications(),
        before.globalCaptureShortcut(),
        before.sidebar(),
        before.strip());
  }

  /** Gives the font to a scene of the test, over what the application gives it. */
  public void applyTo(Scene scene) {
    stylesheet().map(Path::toUri).map(Object::toString).ifPresent(scene.getStylesheets()::add);
  }

  private Optional<Path> stylesheet() {
    if (this == SYSTEM) {
      return Optional.empty();
    }
    URL url = Typeface.class.getResource(STYLESHEET);
    if (url == null) {
      throw new IllegalStateException("Missing stylesheet " + STYLESHEET);
    }
    try {
      return Optional.of(Path.of(url.toURI()));
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }
}
