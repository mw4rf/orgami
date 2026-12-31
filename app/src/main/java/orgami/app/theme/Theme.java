package orgami.app.theme;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.text.Font;
import orgami.app.platform.OperatingSystem;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Density;
import orgami.engine.preferences.InterfacePreferences.Layout;

/**
 * The appearance of a scene. The first stylesheet, {@code orgami.css}, holds the tokens of both
 * appearances and chooses with {@code @media (prefers-color-scheme: dark)}, which JavaFX answers
 * with the preference of the scene. So a change of the system, or of the preference, restyles a
 * scene without any code here. A palette is a stylesheet that gives the same tokens other colours;
 * it is read after those of the application and before that of the user.
 */
public final class Theme {
  /** Size of the text in pixels when the scale is 1. Every other size is relative to it. */
  static final double FONT_SIZE = 13;

  /** The same for a serif face, whose letters are smaller. */
  static final double SERIF_SIZE = 15;

  /** The serif faces of the systems, the best first. */
  static final List<String> SERIFS =
      List.of(
          "Charter",
          "Iowan Old Style",
          "PT Serif",
          "Georgia",
          "Cambria",
          "Noto Serif",
          "DejaVu Serif",
          "Liberation Serif");

  /** The colours that orgami.css has, for which there is no file. */
  private static final String SLATE = "slate";

  /** The palettes that have a file, by the names that the preferences use. */
  static final Map<String, String> PALETTES =
      Map.of(
          "garnet", "/orgami/app/theme/palettes/garnet.css",
          "azure", "/orgami/app/theme/palettes/azure.css",
          "lime", "/orgami/app/theme/palettes/lime.css",
          "violet", "/orgami/app/theme/palettes/violet.css");

  /** All that are built in, in the order in which they are offered. */
  private static final List<String> BUILT_IN = List.of("garnet", SLATE, "azure", "lime", "violet");

  /** How the address of a stylesheet begins that is no file. */
  private static final String SHEET = "data:text/css;base64,";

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
          "/orgami/app/theme/weekline.css",
          "/orgami/app/theme/journal.css",
          "/orgami/app/theme/journal-page.css",
          "/orgami/app/theme/search-page.css",
          "/orgami/app/theme/wiki-page.css",
          "/orgami/app/theme/agenda-page.css",
          "/orgami/app/theme/preferences.css");

  /** Read after them on macOS only. */
  static final String MACOS_PATH = "/orgami/app/theme/macos.css";

  private Theme() {}

  /** Returns the stylesheets of the application on a system, in the order of their reading. */
  static List<String> paths(OperatingSystem system) {
    return system == OperatingSystem.MACOS
        ? Stream.concat(PATHS.stream(), Stream.of(MACOS_PATH)).toList()
        : PATHS;
  }

  /**
   * What a layout looks like unless the preferences say otherwise.
   *
   * @param palette the name of its colours
   * @param serif whether its text has a serif face
   */
  private record Look(String palette, boolean serif) {
    static Look of(Layout layout) {
      return switch (layout) {
        case JOURNAL -> new Look("garnet", true);
        case PANES, FOCUS, PLANNER, STRIP -> new Look(SLATE, false);
      };
    }
  }

  /** The search for the face takes a moment, and most layouts need none. */
  private static final class Serif {
    /** Empty if there is none that can be used: the text keeps the face of the system. */
    static final Optional<String> FACE = installed();

    private static Optional<String> installed() {
      Set<String> families = Set.copyOf(Font.getFamilies());
      return SERIFS.stream().filter(families::contains).filter(Serif::isUsable).findFirst();
    }

    /**
     * JavaFX gives some faces of a collection the metrics of something else: the line of a label in
     * Charter is eleven times as high as its letters (JavaFX 27, macOS 27).
     */
    private static boolean isUsable(String family) {
      Label line = new Label("Ag");
      line.setFont(Font.font(family, FONT_SIZE));
      new Scene(new Group(line)).getRoot().applyCss();
      return line.prefHeight(-1) < 2 * FONT_SIZE;
    }
  }

  /** Returns the names of the palettes that are built in, in the order in which to offer them. */
  public static List<String> palettes() {
    return BUILT_IN;
  }

  /**
   * Returns the file of the palette, or the address of one that is the user's; none for the colours
   * that orgami.css has.
   */
  static Optional<String> palette(InterfacePreferences preferences) {
    String wanted = preferences.palette();
    if (wanted.startsWith(SHEET)) {
      return Optional.of(wanted);
    }
    String standard = Look.of(preferences.layout()).palette();
    // A name that there is no palette of is the same as none.
    boolean known = wanted.equals(SLATE) || PALETTES.containsKey(wanted);
    return Optional.ofNullable(PALETTES.get(known ? wanted : standard));
  }

  /**
   * A stylesheet and not a style of the root, which would stand above the stylesheet of the user.
   */
  private static String sheetOf(String face) {
    String css = ".root { -fx-font-family: \"" + face + "\"; }";
    return address(css.getBytes(StandardCharsets.UTF_8));
  }

  /** Returns the address of a stylesheet that is no file. */
  static String address(byte[] css) {
    return SHEET + Base64.getEncoder().encodeToString(css);
  }

  /** Returns the text of the stylesheet that has the tokens. */
  static String tokens() {
    try (InputStream stream = Theme.class.getResourceAsStream(PATHS.getFirst())) {
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * Gives a scene the appearance that the preferences ask for. May be called again.
   *
   * @param preferences whose palette is the name of one that is built in, or the address that a
   *     {@link ColorPalette} gives. The stylesheet of the user is left out while it is not there:
   *     JavaFX would not look at it again once it is back.
   */
  public static void apply(Scene scene, InterfacePreferences preferences) {
    boolean serif = Look.of(preferences.layout()).serif();
    List<String> sheets = new ArrayList<>();
    paths(OperatingSystem.current()).forEach(path -> sheets.add(url(path)));
    palette(preferences).ifPresent(path -> sheets.add(url(path)));
    if (serif) {
      Serif.FACE.ifPresent(face -> sheets.add(sheetOf(face)));
    }
    preferences
        .userStylesheet()
        .map(Path::of)
        .filter(path -> Files.isRegularFile(path) && Files.isReadable(path))
        .ifPresent(path -> sheets.add(path.toUri().toString()));
    scene.getStylesheets().setAll(sheets);
    scene
        .getPreferences()
        .setColorScheme(
            switch (preferences.theme()) {
              case SYSTEM -> null;
              case LIGHT -> ColorScheme.LIGHT;
              case DARK -> ColorScheme.DARK;
            });
    double size = (serif ? SERIF_SIZE : FONT_SIZE) * preferences.fontScale();
    scene.getRoot().setStyle(String.format(Locale.ROOT, "-fx-font-size: %.2fpx", size));
    List<String> classes = scene.getRoot().getStyleClass();
    classes.remove("compact");
    if (preferences.density() == Density.COMPACT) {
      classes.add("compact");
    }
  }

  private static String url(String path) {
    if (path.startsWith(SHEET)) {
      return path;
    }
    URL url = Theme.class.getResource(path);
    if (url == null) {
      throw new IllegalStateException("Missing stylesheet " + path);
    }
    return url.toExternalForm();
  }
}
