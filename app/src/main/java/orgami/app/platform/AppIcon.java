package orgami.app.platform;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import javafx.scene.image.Image;
import javafx.stage.Stage;

/**
 * The icon of the application, for what the package of a system does not give it to: the windows
 * and the tray of Windows and of Linux. On macOS the bundle has it, for the Finder and for the
 * Dock.
 */
public final class AppIcon {
  /** In pixels, each drawn for its size. Those of {@code app/packaging/icons/orgami.ico}. */
  static final List<Integer> SIZES = List.of(16, 24, 32, 48, 64, 128, 256);

  private AppIcon() {}

  /** Gives a window its icon, before it is shown. On macOS a window has none. */
  public static void install(Stage stage, OperatingSystem system) {
    if (system != OperatingSystem.MACOS) {
      stage.getIcons().setAll(SIZES.stream().map(AppIcon::image).toList());
    }
  }

  private static Image image(int size) {
    try (InputStream stream = open(size)) {
      return new Image(stream);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Returns the smallest size that needs no enlarging for so many pixels, else the largest. */
  static int sizeFor(int pixels) {
    return SIZES.stream().filter(size -> size >= pixels).findFirst().orElse(SIZES.getLast());
  }

  /**
   * Opens the image of a size as a PNG file.
   *
   * @param size one of {@link #SIZES}
   */
  static InputStream open(int size) {
    InputStream stream = AppIcon.class.getResourceAsStream("icon/orgami-" + size + ".png");
    if (stream == null) {
      throw new IllegalStateException("No icon of " + size + " pixels");
    }
    return stream;
  }
}
